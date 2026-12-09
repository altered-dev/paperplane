#import <UIKit/UIKit.h>
#import <GoogleCast/GoogleCast.h>

static NSString *const ReceiverApplicationID = @"07A4434E";
static const NSUInteger ProbeLogMaxBytes = 512 * 1024;
static const NSUInteger ProbeLogMaxFiles = 8;

// One private file per launch, including discovery before the first selection.
@interface ProbeLog : NSObject <GCKLoggerDelegate>
@property(nonatomic, strong) NSURL *url;
@property(nonatomic, strong) NSFileHandle *file;
@property(nonatomic, strong) NSISO8601DateFormatter *clock;
@property(nonatomic) NSUInteger bytesWritten;
- (void)record:(NSString *)message;
@end

@implementation ProbeLog
- (instancetype)init {
    self = [super init];
    if (self) {
        _clock = [NSISO8601DateFormatter new];
        _clock.formatOptions |= NSISO8601DateFormatWithFractionalSeconds;
        NSURL *documents = [NSFileManager.defaultManager URLsForDirectory:NSDocumentDirectory
                                                               inDomains:NSUserDomainMask].firstObject;
        NSFileManager *manager = NSFileManager.defaultManager;
        NSArray<NSURL *> *files = [manager contentsOfDirectoryAtURL:documents
                                        includingPropertiesForKeys:@[NSURLContentModificationDateKey, NSURLIsRegularFileKey]
                                                           options:NSDirectoryEnumerationSkipsHiddenFiles error:nil];
        NSPredicate *logs = [NSPredicate predicateWithBlock:^BOOL(NSURL *file, NSDictionary *bindings) {
            NSNumber *regular = nil;
            [file getResourceValue:&regular forKey:NSURLIsRegularFileKey error:nil];
            NSString *name = file.lastPathComponent;
            if (!regular.boolValue || ![name hasPrefix:@"cast-"] || ![name hasSuffix:@".log"] || name.length != 45) return NO;
            return [[NSUUID alloc] initWithUUIDString:[name substringWithRange:NSMakeRange(5, 36)]] != nil;
        }];
        NSArray<NSURL *> *oldLogs = [[files filteredArrayUsingPredicate:logs] sortedArrayUsingComparator:^NSComparisonResult(NSURL *a, NSURL *b) {
            NSDate *first = nil;
            NSDate *second = nil;
            [a getResourceValue:&first forKey:NSURLContentModificationDateKey error:nil];
            [b getResourceValue:&second forKey:NSURLContentModificationDateKey error:nil];
            return [(first ?: NSDate.distantPast) compare:(second ?: NSDate.distantPast)];
        }];
        NSUInteger toRemove = oldLogs.count >= ProbeLogMaxFiles ? oldLogs.count - ProbeLogMaxFiles + 1 : 0;
        for (NSUInteger index = 0; index < toRemove; index++) {
            if (![manager removeItemAtURL:oldLogs[index] error:nil]) return self;
        }
        NSString *filename = [NSString stringWithFormat:@"cast-%@.log", NSUUID.UUID.UUIDString];
        _url = [documents URLByAppendingPathComponent:filename];
        [NSFileManager.defaultManager createFileAtPath:_url.path contents:nil attributes:nil];
        _file = [NSFileHandle fileHandleForWritingAtPath:_url.path];
    }
    return self;
}

- (void)record:(NSString *)message {
    @synchronized (self) {
        if (!_file || _bytesWritten >= ProbeLogMaxBytes) return;
        NSString *line = [NSString stringWithFormat:@"%@ %@\n", [_clock stringFromDate:NSDate.date], message];
        NSData *encoded = [line dataUsingEncoding:NSUTF8StringEncoding];
        if (encoded.length > ProbeLogMaxBytes - _bytesWritten) {
            _bytesWritten = ProbeLogMaxBytes;
            return;
        }
        [_file writeData:encoded];
        _bytesWritten += encoded.length;
    }
}

- (void)logMessage:(NSString *)message atLevel:(GCKLoggerLevel)level
      fromFunction:(NSString *)function location:(NSString *)location {
    [self record:[NSString stringWithFormat:@"SDK[%ld] %@ %@ | %@", (long)level, function, location, message]];
}
@end

@interface ProbeScreen : UITableViewController <GCKDiscoveryManagerListener, GCKSessionManagerListener>
@property(nonatomic, strong) ProbeLog *log;
@property(nonatomic, strong) GCKDiscoveryManager *discovery;
@property(nonatomic, strong) GCKSessionManager *sessions;
@property(nonatomic, copy) NSArray<GCKDevice *> *devices;
@property(nonatomic, copy) NSString *attempt;
@property(nonatomic, copy) NSString *requestedName;
@property(nonatomic, strong) UILabel *status;
@end

@implementation ProbeScreen
- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = @"Проверка Cast";
    self.status = [[UILabel alloc] initWithFrame:CGRectMake(0, 0, self.view.bounds.size.width, 96)];
    self.status.textAlignment = NSTextAlignmentCenter;
    self.status.numberOfLines = 0;
    self.status.adjustsFontSizeToFitWidth = YES;
    self.status.text = self.log.file ? @"Выберите приёмник" : @"Не удалось открыть журнал";
    self.tableView.tableHeaderView = self.status;
    self.navigationItem.rightBarButtonItem = [[UIBarButtonItem alloc] initWithTitle:@"Журнал"
        style:UIBarButtonItemStylePlain target:self action:@selector(shareLog:)];
    GCKCastContext *context = GCKCastContext.sharedInstance;
    self.sessions = context.sessionManager;
    self.discovery = context.discoveryManager;
    [self.sessions addListener:self];
    [self.discovery addListener:self];
    self.requestedName = [NSUserDefaults.standardUserDefaults stringForKey:@"probeReceiver"];
    [self.discovery startDiscovery];
    [self didUpdateDeviceList];
}

- (void)shareLog:(UIBarButtonItem *)button {
    if (!self.log.file) return;
    UIActivityViewController *sheet = [[UIActivityViewController alloc]
        initWithActivityItems:@[self.log.url] applicationActivities:nil];
    sheet.popoverPresentationController.barButtonItem = button;
    [self presentViewController:sheet animated:YES completion:nil];
}

- (void)didUpdateDeviceList {
    NSMutableArray *devices = [NSMutableArray array];
    for (NSUInteger i = 0; i < self.discovery.deviceCount; ++i) {
        GCKDevice *device = [self.discovery deviceAtIndex:i];
        if (device) [devices addObject:device];
    }
    self.devices = devices;
    [self.tableView reloadData];
    for (GCKDevice *device in devices) {
        if ([device.friendlyName isEqualToString:self.requestedName]) {
            self.requestedName = nil;
            [self connect:device];
            break;
        }
    }
}

- (NSInteger)tableView:(UITableView *)tableView numberOfRowsInSection:(NSInteger)section {
    return self.devices.count;
}

- (UITableViewCell *)tableView:(UITableView *)tableView cellForRowAtIndexPath:(NSIndexPath *)path {
    UITableViewCell *cell = [tableView dequeueReusableCellWithIdentifier:@"receiver"];
    if (!cell) cell = [[UITableViewCell alloc] initWithStyle:UITableViewCellStyleDefault reuseIdentifier:@"receiver"];
    cell.textLabel.text = self.devices[path.row].friendlyName;
    return cell;
}

- (void)tableView:(UITableView *)tableView didSelectRowAtIndexPath:(NSIndexPath *)path {
    [tableView deselectRowAtIndexPath:path animated:YES];
    [self connect:self.devices[path.row]];
}

- (void)connect:(GCKDevice *)device {
    if (self.attempt || self.sessions.currentSession) return;
    self.attempt = NSUUID.UUID.UUIDString;
    [self.log record:[NSString stringWithFormat:@"BEGIN %@ receiver=%@ app=%@", self.attempt,
                      device.friendlyName, ReceiverApplicationID]];
    self.status.text = [NSString stringWithFormat:@"Подключаемся к %@…", device.friendlyName];
    if (![self.sessions startSessionWithDevice:device]) {
        [self finish:@"SDK не принял запрос на подключение" error:nil session:nil];
        self.attempt = nil;
    }
}

- (void)finish:(NSString *)event error:(NSError *)error session:(GCKSession *)session {
    [self.log record:[NSString stringWithFormat:@"SESSION %@ receiver=%@ event=%@",
                      self.attempt ?: @"outside-attempt", session.device.friendlyName ?: @"—", event]];
    NSError *cause = error;
    for (NSUInteger depth = 0; cause && depth < 8; ++depth) {
        [self.log record:[NSString stringWithFormat:@"ERROR[%lu] %@ %ld %@ | reason=%@",
                          (unsigned long)depth, cause.domain, (long)cause.code, cause.localizedDescription,
                          cause.localizedFailureReason ?: @"—"]];
        id underlying = cause.userInfo[NSUnderlyingErrorKey];
        cause = [underlying isKindOfClass:NSError.class] ? underlying : nil;
    }
    self.status.text = error ? [NSString stringWithFormat:@"%@\n%@ · %ld\n%@", event, error.domain,
                                (long)error.code, error.localizedDescription] : event;
}

- (void)sessionManager:(GCKSessionManager *)manager didFailToStartSession:(GCKSession *)session
             withError:(NSError *)error {
    [self finish:@"Не удалось подключиться" error:error session:session];
    self.attempt = nil;
}

- (void)sessionManager:(GCKSessionManager *)manager didStartSession:(GCKSession *)session {
    [self finish:@"Сеанс открыт" error:nil session:session];
    self.navigationItem.leftBarButtonItem = [[UIBarButtonItem alloc] initWithTitle:@"Отключиться"
        style:UIBarButtonItemStylePlain target:self action:@selector(disconnect)];
}

- (void)disconnect {
    [self.sessions endSessionAndStopCasting:YES];
}

- (void)sessionManager:(GCKSessionManager *)manager didEndSession:(GCKSession *)session
             withError:(NSError *)error {
    [self finish:@"Сеанс завершён" error:error session:session];
    self.attempt = nil;
    self.navigationItem.leftBarButtonItem = nil;
}
@end

@interface AppDelegate : UIResponder <UIApplicationDelegate>
@property(nonatomic, strong) UIWindow *window;
@end

@implementation AppDelegate
- (BOOL)application:(UIApplication *)application didFinishLaunchingWithOptions:(NSDictionary *)options {
    ProbeLog *log = [ProbeLog new];
    [log record:[NSString stringWithFormat:@"Cast SDK %d.%d.%d / app %@ / iOS %@",
                 GCK_VERSION_MAJOR, GCK_VERSION_MINOR, GCK_VERSION_FIX,
                 ReceiverApplicationID, UIDevice.currentDevice.systemVersion]];
    GCKLogger *logger = GCKLogger.sharedInstance;
    logger.delegate = log;
    GCKLoggerFilter *filter = [GCKLoggerFilter new];
    filter.minimumLevel = GCKLoggerLevelVerbose;
    [filter setLoggingLevel:GCKLoggerLevelVerbose forClasses:@[@"*"]];
    [filter setLoggingLevel:GCKLoggerLevelVerbose forFunctions:@[@"*"]];
    logger.filter = filter;
    logger.loggingEnabled = YES;
    GCKDiscoveryCriteria *criteria = [[GCKDiscoveryCriteria alloc] initWithApplicationID:ReceiverApplicationID];
    GCKCastOptions *cast = [[GCKCastOptions alloc] initWithDiscoveryCriteria:criteria];
    cast.disableAnalyticsLogging = YES;
    [GCKCastContext setSharedInstanceWithOptions:cast];
    ProbeScreen *screen = [[ProbeScreen alloc] initWithStyle:UITableViewStyleInsetGrouped];
    screen.log = log;
    self.window = [[UIWindow alloc] initWithFrame:UIScreen.mainScreen.bounds];
    self.window.rootViewController = [[UINavigationController alloc] initWithRootViewController:screen];
    [self.window makeKeyAndVisible];
    return YES;
}
@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass(AppDelegate.class));
    }
}
