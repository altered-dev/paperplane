package tv.airplay.receiver

import tv.airplay.domain.*

/** Application-scoped entry point. All calls except ReceiverDispatch run on the receiver's main thread. */
class ReceiverComponent(
    store: SettingsStore,
    private val now: () -> Long,
    newSessionId: () -> Long,
    private val startService: () -> Unit,
    private val canOpenOverOtherApps: () -> Boolean,
    private val metadataDecision: ((String, () -> String) -> Unit)? = null,
) : ReceiverSessionStatus {
    private val controller = ReceiverController(store)
    private val route = ReceptionLifecycle(newSessionId)
    private val visibility = ReceiverVisibility()
    private var listening: ListeningSession? = null

    override val state get() = controller.state
    override val sessionId get() = route.sessionId
    override val itemId get() = route.itemId
    override val visible get() = visibility.visible
    internal val videoWindowActive get() = !visibility.background
    val settings get() = controller.settings
    override val running get() = listening?.running == true
    override val advertisedNames get() = listening?.advertisedNames

    override fun subscribe(observer: (ReceiverState) -> Unit) = controller.subscribe(observer)
    fun configure(settings: Settings) {
        if (settings == controller.settings) return
        controller.configure(settings)
        route.settingsChanged(now())
    }
    fun deviceNameChanged() = controller.deviceNameChanged()
    interface Binding : ReceiverBinding, AutoCloseable {
        fun ensureStarted()
    }

    fun bind(
        backend: ReceiverBackend<ReceiverInput>,
        media: ReceiverMedia,
        playback: ReceiverPlayback,
        display: ReceiverDisplay,
        schedule: (Long, () -> Unit) -> Unit,
    ): Binding {
        val previous = listening
        val session = ListeningSession(controller, route, visibility, backend, media, playback,
            display, now, schedule, metadataDecision)
        val binding = object : Binding {
            private val current get() = listening === session && session.running
            override val state get() = if (current) controller.state else ReceiverState.Disabled
            override val sessionId get() = if (current) route.sessionId else 0L
            override val itemId get() = if (current) route.itemId else 0L
            override val metadata: ReceiverMetadataInput? get() = session.metadata.takeIf { current }
            override fun nextItem(): Long = if (current) route.nextItem() else 0L
            override fun musicControls(available: Boolean) {
                if (current) controller.musicControls(available)
            }
            override fun ended(mode: Mode) { if (current) session.ended(mode) }
            override fun ensureStarted() {
                if (listening === session && !session.running) session.restart()
            }
            override fun close() {
                if (listening !== session) return
                listening = null
                session.close()
            }
        }
        media.open(binding)
        listening = session
        previous?.close()
        return binding
    }

    fun start() = listening?.restart() ?: startService()
    override fun disconnect() { listening?.takeIf { it.running }?.restart() }
    fun keepMusicInBackground(sessionId: Long): Boolean = listening?.keepMusicInBackground(sessionId) == true
    fun screenStarted() = visibility.started()
    fun screenStopped(changingConfigurations: Boolean) = visibility.stopped(changingConfigurations)

    internal fun shouldStopWhenIdle(hasConnectedServer: () -> Boolean): Boolean =
        visibility.background && !canOpenOverOtherApps() && !controller.hasActiveConnection && !hasConnectedServer()
}
