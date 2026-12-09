// Run with Playwright on NODE_PATH. BROWSER_BIN can select a local Chromium browser.
const {chromium} = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');
const assets = path.resolve(__dirname, '../../../app/assets/file-transfer');
const origin = 'http://paperplane.test';
const payload = Buffer.from([0, 8, 255, 43, 99]);
const picked = {name:'Первый <файл>.bin', mimeType:'application/octet-stream', buffer:payload};
const types = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.svg':'image/svg+xml','.ttf':'font/ttf'};
const csp = "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' blob:; media-src blob:; frame-ancestors 'none'";

async function serveAsset(route,pathname) {
  const asset = pathname === '/' ? 'index.html' : pathname.slice(1);
  return route.fulfill({contentType:types[path.extname(asset)],body:await fs.readFile(path.join(assets,asset)),
    headers:{'Content-Security-Policy':csp}});
}

async function checkThumbnails(browser) {
  const page = await browser.newPage();
  let files = [], approved = false, revision = 0, bulk, lastPreview;
  const previews = new Map();
  const errors = [];
  page.on('pageerror',e => errors.push(e.message));
  try {
    await page.route(origin + '/**',async route => {
      const req = route.request(), pathname = new URL(req.url()).pathname;
      if (!pathname.startsWith('/api/')) return serveAsset(route,pathname);
      if (pathname.endsWith('/clients')) return route.fulfill({status:201,json:{token:'clientA'}});
      assert.equal(req.headers().authorization,'Bearer clientA');
      if (pathname.endsWith('/offers')) {
        files = req.postDataJSON().files.map((f,i) => ({...f,fileId:String(i),offerId:'offer',
          state:'offered',attempt:1,written:0}));
        assert.equal(files[2].mime,'application/octet-stream');
        revision++;
        return route.fulfill({json:{offerId:'offer',state:'pending',files}});
      }
      if (pathname.endsWith('/state')) return route.fulfill({json:{revision,receiverName:'ТВ',
        offers:files.length ? [{offerId:'offer',state:approved?'accepted':'pending'}] : [],files,
        summary:{active:approved,savedCount:0,totalCount:files.length,writtenBytes:0,totalBytes:files.reduce((n,f)=>n+f.size,0)}}});
      if (pathname.endsWith('/content')) {
        assert.deepEqual([...previews.keys()],['0','1','2']);
        assert.equal(lastPreview,null);
        bulk = route; return;
      }
      if (pathname.endsWith('/thumbnail')) {
        assert.equal(approved,true);
        const id = pathname.split('/').at(-2);
        assert.ok(!previews.has(id));
        assert.equal(req.headers()['content-type'],'image/jpeg');
        const bytes = req.postDataBuffer();
        assert.ok(bytes.length > 0 && bytes.length <= 32768);
        previews.set(id,bytes);
        if (id === '2') { lastPreview = route; return; }
        return route.fulfill({json:{fileId:id}});
      }
      throw Error(pathname);
    });
    await page.goto(origin);
    await page.getByRole('button',{name:'Выбрать файлы',exact:true}).waitFor();
    const png = await page.evaluate(() => {
      const c = document.createElement('canvas'); c.width=480; c.height=640;
      const ctx = c.getContext('2d'); ctx.fillStyle='red'; ctx.fillRect(0,0,c.width,c.height);
      return c.toDataURL('image/png').split(',')[1];
    });
    const mp4 = await fs.readFile(path.join(__dirname,'../../../design/home-v2/frames/coast.mp4'));
    // Playwright infers MIME from the filename. Emulate a picker that returned
    // a real File with no type for the MP4.
    await page.locator('#picker').evaluate(input=>input.addEventListener('change',()=>{
      const replacement=new DataTransfer();
      for(const file of input.files) replacement.items.add(file.name==='coast.mp4'?new File([file],file.name):file);
      input.files=replacement.files;
    },{capture:true,once:true}));
    await page.locator('#picker').setInputFiles([
      {name:'video.webm', mimeType:'video/webm', buffer:await fs.readFile(path.join(__dirname,'fixtures/teal.webm'))},
      {name:'image.png', mimeType:'image/png', buffer:Buffer.from(png,'base64')},
      {name:'coast.mp4', mimeType:'application/octet-stream', buffer:mp4},
      {name:'broken.jpg', mimeType:'image/jpeg', buffer:Buffer.from('not an image')},
      picked
    ]);
    await page.getByRole('button',{name:'Отменить',exact:true}).waitFor();
    assert.equal(previews.size,0);
    approved = true;
    files.forEach((f,i) => {f.state=i===0?'ready':'queued';});
    revision++;
    await page.evaluate(() => window.dispatchEvent(new Event('online')));
    await page.waitForFunction(() => document.querySelectorAll('.preview[src^="blob:"]').length === 3);
    await new Promise((resolve,reject) => {
      const deadline = Date.now() + 5000;
      function check() {
        if (lastPreview && previews.size === 3) resolve();
        else if (Date.now() >= deadline) reject(Error('Preview missing before content upload'));
        else setTimeout(check,25);
      }
      check();
    });
    assert.equal(bulk,undefined);
    for (const [id,expected] of [['0',[192,108]],['1',[144,192]],['2',[192,108]]]) {
      const {dimensions,range} = await page.evaluate(async bytes => {
        const jpeg = new Blob([Uint8Array.from(atob(bytes),c=>c.charCodeAt(0))],{type:'image/jpeg'});
        const bitmap = await createImageBitmap(jpeg);
        const dimensions = [bitmap.width,bitmap.height];
        const canvas = document.createElement('canvas');canvas.width=32;canvas.height=18;
        const ctx = canvas.getContext('2d');ctx.drawImage(bitmap,0,0,32,18);bitmap.close();
        const pixels=ctx.getImageData(0,0,32,18).data;
        const luma=Array.from({length:32*18},(_,i)=>(pixels[4*i]+pixels[4*i+1]+pixels[4*i+2])/3);
        return {dimensions,range:Math.max(...luma)-Math.min(...luma)};
      },previews.get(id).toString('base64'));
      assert.deepEqual(dimensions,expected);
      if(id==='2')assert.ok(range>30,'H.264 thumbnail contains a nonblank video frame');
    }
    const ack=lastPreview;lastPreview=null;
    await ack.fulfill({json:{fileId:'2'}});
    for (let i=0;i<100&&!bulk;i++) await new Promise(resolve=>setTimeout(resolve,30));
    assert.ok(bulk,'First original begins after the last preview acknowledgement');
    files[0].state='saved'; files[0].written=files[0].size; revision++;
    await bulk.fulfill({json:{state:'saved'}});
    assert.deepEqual(errors,[]);
    console.log('Thumbnails: image, WebM and nonblank H.264 MP4 with empty File.type; every JPEG acknowledged before first original, invalid media skips, bounds and consent preserved');
  } finally { await page.close(); }
}

async function checkPairing(browser) {
  const page = await browser.newPage();
  const calls = [], pins = [], errors = [];
  let busy = true, expired = false, tokenExpired = false;
  page.on('pageerror',e => errors.push(e.message));
  try {
    await page.route(origin + '/**',async route => {
      const req = route.request(), pathname = new URL(req.url()).pathname;
      if (!pathname.startsWith('/api/')) return serveAsset(route,pathname);
      const send = (status,json) => route.fulfill({status,json});
      if (pathname.endsWith('/clients')) {
        const dto = req.postDataJSON();
        assert.match(dto.pairingId,/^[a-f0-9]{32}$/);
        assert.ok(!('invite' in dto));
        if (dto.pin === undefined) {
          calls.push(dto.pairingId);
          if (busy) { busy = false; return send(429,{code:'pairing_busy'}); }
          return send(202,{pairingId:dto.pairingId});
        }
        assert.equal(dto.pairingId,calls.at(-1));
        pins.push(dto.pin);
        if (dto.pin === '1000') return send(403,{code:'invalid_pin'});
        if (dto.pin === '1001') return send(429,{code:'pin_rate_limit'});
        assert.equal(dto.pin,'0042');
        return send(201,{token:'paired'});
      }
      if (pathname.startsWith('/api/v1/pairings/')) {
        assert.equal(pathname.split('/').at(-1),calls.at(-1));
        return expired ? send(410,{code:expired}) : send(200,{state:'pending'});
      }
      if (pathname.endsWith('/state')) {
        assert.equal(req.headers().authorization,'Bearer paired');
        if (tokenExpired) return send(401,{code:'expired'});
        return send(200,{revision:1,receiverName:'Гостиная',files:[],offers:[],summary:{active:false}});
      }
      throw Error('Unexpected request ' + pathname);
    });
    await page.goto(origin + '/#legacy-invite');
    await page.getByText('На ТВ уже запрашивают код.',{exact:false}).waitFor();
    assert.equal(page.url(),origin + '/');
    await page.getByRole('button',{name:'Повторить',exact:true}).click();
    const pin = page.locator('#pin');
    const cells = page.locator('#digits input');
    await page.getByRole('heading',{name:'Введите код с устройства'}).waitFor();
    assert.equal(await page.locator('#detail').textContent(),'чтобы передать на него файлы');
    assert.equal(await cells.count(),4);
    await pin.pressSequentially('123');
    assert.equal(await cells.nth(3).evaluate(el=>el === document.activeElement),true);
    await page.keyboard.press('Backspace');
    assert.equal(await cells.nth(2).evaluate(el=>el === document.activeElement),true);
    assert.deepEqual(await cells.evaluateAll(nodes => nodes.map(n=>n.value)),['1','2','','']);
    await cells.nth(2).press('ArrowLeft');
    await page.keyboard.type('0');
    await page.keyboard.type('00');
    assert.deepEqual(await cells.evaluateAll(nodes => nodes.map(n=>n.value)),['1','0','0','0']);
    await page.locator('#join button').click();
    await page.getByText('Неправильный код',{exact:true}).waitFor();
    const layout = await page.evaluate(() => {
      const error = document.getElementById('pin-error');
      return {color:getComputedStyle(error).color,below:error.getBoundingClientRect().top >= document.getElementById('digits').getBoundingClientRect().bottom};
    });
    assert.deepEqual(layout,{color:'rgb(255, 180, 171)',below:true});
    assert.equal(await pin.getAttribute('aria-invalid'),'true');
    assert.equal(await page.locator('#join button').isDisabled(),true);
    await cells.nth(2).evaluate(el => {
      const clipboardData=new DataTransfer();
      clipboardData.setData('text/plain','10 01');
      el.dispatchEvent(new ClipboardEvent('paste',{bubbles:true,cancelable:true,clipboardData}));
    });
    await page.locator('#join button').click();
    await page.getByText('Слишком много попыток.',{exact:false}).waitFor();
    expired = 'pairing_cancelled';
    await page.getByRole('button',{name:'Подключиться снова'}).waitFor();
    await page.getByRole('heading',{name:'Что-то пошло не так'}).waitFor();
    assert.equal(await page.locator('#detail').textContent(),'На устройстве отменили подключение');
    assert.equal(calls.length,2);
    assert.notEqual(calls[0],calls[1]);
    expired = false;
    await page.getByRole('button',{name:'Подключиться снова'}).click();
    await pin.waitFor();
    assert.notEqual(calls[1],calls[2]);
    await page.reload();
    await pin.waitFor();
    assert.equal(calls[2],calls[3]);
    await pin.fill('0042');
    await page.locator('#join button').click();
    await page.getByRole('button',{name:'Выбрать файлы',exact:true}).waitFor();
    await page.reload();
    await page.getByRole('button',{name:'Выбрать файлы',exact:true}).waitFor();
    assert.equal(calls.length,4);
    tokenExpired = true;
    await page.evaluate(() => window.dispatchEvent(new Event('online')));
    await page.getByRole('heading',{name:'Подключение завершено'}).waitFor();
    assert.equal(calls.length,4);
    await page.getByRole('button',{name:'Подключиться снова'}).click();
    await pin.waitFor();
    assert.equal(calls.length,5);
    assert.notEqual(calls[3],calls[4]);
    expired = 'pairing_expired';
    await page.getByRole('heading',{name:'Подключение завершено'}).waitFor();
    assert.equal(await page.locator('#detail').textContent(),'Время для ввода кода истекло.');
    assert.equal(page.url(),origin + '/');
    assert.deepEqual(pins,['1000','1001','0042']);
    assert.deepEqual(await page.locator('button').evaluateAll(nodes => [...new Set(nodes.map(n=>getComputedStyle(n).fontWeight))]),['500']);
    assert.deepEqual(errors,[]);
    const dots = page.locator('#backdrop');
    const sample = canvas => Array.from(canvas.getContext('2d').getImageData(0,0,150,150).data).reduce((sum,c)=>sum+c,0);
    await page.emulateMedia({reducedMotion:'reduce'});
    await page.evaluate(() => new Promise(requestAnimationFrame));
    const still = await dots.evaluate(sample);
    assert.ok(still>0);
    await page.waitForTimeout(300);
    assert.equal(await dots.evaluate(sample),still);
    await page.emulateMedia({reducedMotion:'no-preference'});
    await page.waitForFunction(value => {
      const data = document.querySelector('#backdrop').getContext('2d').getImageData(0,0,150,150).data;
      return data.reduce((sum,c)=>sum+c,0)!==value;
    },still);
    console.log('Pairing: four labelled cells, typing, backspace, arrows, paste, autofill, inline invalid PIN, cancelled vs expired, rate limit, reload/re-pair, button weight 500, animated and reduced-motion backdrop');
  } finally { await page.close(); }
}

async function run() {
  const browser = await chromium.launch({executablePath:process.env.BROWSER_BIN, args:['--disable-background-networking']});
  try {
    for (const [width,height] of [[390,844],[800,1280],[1280,800],[1440,900]]) {
      const context = await browser.newContext({viewport:{width,height},hasTouch:width === 390});
      const page = await context.newPage();
      const errors = [];
      let pairingId, verified = false;
      let revision = 1, file, offer, writes = 0, failNext = true, cancelCount = 0;
      const submits = new Set();
      page.on('pageerror',e => errors.push(e.message));
      const snapshot = () => ({
        revision,receiverName:'Гостиная',offers:offer?[offer]:[],files:file?[file]:[],
        summary:{savedCount:Number(file?.state === 'saved'),totalCount:Number(!!file),writtenBytes:file?.written || 0,
          totalBytes:file?.size || 0,active:!!file && !['saved','failed'].includes(file.state)}
      });
      await page.route(origin + '/**',async route => {
        const req = route.request();
        const url = new URL(req.url());
        const pathname = url.pathname;
        const reply = (json,status=200) => route.fulfill({status, json});
        if (!pathname.startsWith('/api/')) return serveAsset(route,pathname);
        if (pathname.endsWith('/clients')) {
          const dto = req.postDataJSON();
          assert.ok(!('invite' in dto));
          assert.match(dto.pairingId,/^[0-9a-f]{32}$/);
          if (width === 390) {
            if (!dto.pin) {
              pairingId = dto.pairingId;
              return reply({pairingId},202);
            }
            assert.equal(dto.pairingId,pairingId);
            assert.equal(dto.pin,'0042');
            verified = true;
          } else assert.equal(dto.pin,undefined);
          return reply({token:'token',receiverName:'Гостиная',revision,limits:{}},201);
        }
        if (pathname === '/api/v1/pairings/' + pairingId) return reply({state:'pending'});
        assert.equal(req.headers().authorization,'Bearer token');
        if (pathname.endsWith('/state')) {
          const tag = '"r' + revision + '"';
          if (req.headers()['if-none-match'] === tag) return route.fulfill({status:304,headers:{ETag:tag}});
          return route.fulfill({json:snapshot(),headers:{ETag:tag}});
        }
        if (pathname.endsWith('/offers') && req.method() === 'POST') {
          const dto = req.postDataJSON();
          assert.ok(dto.requestId && !submits.has(dto.requestId));
          submits.add(dto.requestId);
          assert.equal(dto.files.length,1);
          file = {...dto.files[0],fileId:'f',offerId:'o',written:0,state:'offered',attempt:1,retryable:false};
          offer = {offerId:'o',state:'pending',fileIds:['f']};
          revision++;
          return reply({offerId:'o',state:'pending',files:[{fileId:'f',clientFileId:file.clientFileId}]},201);
        }
        if (pathname.endsWith('/offers/o') && req.method() === 'DELETE') {
          file = offer = null;
          revision++;
          return reply({revision});
        }
        if (pathname.endsWith('/files/f') && req.method() === 'DELETE') {
          cancelCount++;
          file = offer = null;
          revision++;
          return reply({revision});
        }
        if (pathname.endsWith('/content')) {
          assert.equal(req.method(),'PUT');
          assert.equal(req.headers()['content-type'],'application/octet-stream');
          assert.equal(url.searchParams.get('attempt'),String(file.attempt));
          assert.deepEqual(req.postDataBuffer(),payload);
          writes++;
          revision++;
          if (failNext) {
            failNext = false;
            Object.assign(file,{state:'failed',retryable:true});
            return reply({code:'io_error',retryable:true},500);
          }
          Object.assign(file,{state:'saved',written:file.size});
          offer.state = 'finished';
          return route.abort('connectionreset'); // File published; ACK was lost.
        }
        if (pathname.endsWith('/retry')) {
          assert.ok(req.postDataJSON().requestId);
          file.attempt++; file.state = 'ready'; revision++;
          return reply({fileId:'f',attempt:file.attempt,state:'ready'});
        }
        if (pathname.endsWith('/dismiss')) {
          assert.equal(req.postDataJSON().throughRevision,revision);
          file = offer = null;
          return reply({revision:++revision});
        }
        throw Error('Unexpected request ' + req.method() + ' ' + pathname);
      });
      const tick = () => page.evaluate(() => window.dispatchEvent(new Event('online')));
      if (width === 390) {
        await page.goto(origin);
        await page.locator('#pin').fill('0042');
        await page.locator('#join button').click();
      } else {
        await page.goto(origin + '/#0123456789');
      }
      await page.locator('#action:visible').waitFor();
      const brand = await page.locator('.brand-mark').evaluate(img => ({
        loaded: img.complete && img.naturalWidth === 48,
        top: img.getBoundingClientRect().top, left: img.getBoundingClientRect().left,
      }));
      assert(brand.loaded && brand.top >= 0 && brand.left >= 0);
      assert.equal(new URL(page.url()).hash,'');
      assert.equal(verified,width===390);
      if (width === 1440) {
        await page.evaluate(() => {
          const drop = new DataTransfer();
          drop.items.add(new File(['dropped'], 'drop.txt', {type:'text/plain'}));
          document.querySelector('main').dispatchEvent(new DragEvent('drop',{bubbles:true,dataTransfer:drop}));
        });
        await page.getByRole('button',{name:'Отменить',exact:true}).waitFor();
        assert.equal(file.name,'drop.txt');
        file.state = offer.state = 'denied'; revision++;
        await tick();
        await page.getByRole('heading',{name:'Запрос отклонён'}).waitFor();
      }
      await page.locator('#picker').setInputFiles(picked);
      await page.getByRole('button',{name:'Отменить',exact:true}).click();
      await page.getByRole('button',{name:'Выбрать файлы',exact:true}).waitFor();
      await page.locator('#picker').setInputFiles(picked);
      await page.getByRole('button',{name:'Отменить',exact:true}).waitFor();
      offer.state = 'accepted'; file.state = 'queued'; revision++;
      await tick();
      const thumb = page.locator('.thumb');
      await thumb.waitFor();
      if (width === 390) {
        await thumb.tap();
        assert.equal(cancelCount,0);
        await thumb.tap();
      } else await thumb.click();
      await page.getByRole('button',{name:'Выбрать файлы',exact:true}).waitFor();
      assert.equal(cancelCount,1);
      await page.locator('#picker').setInputFiles(picked);
      await page.getByRole('button',{name:'Отменить',exact:true}).waitFor();
      offer.state = 'accepted'; file.state = 'ready'; revision++;
      await tick();
      await page.getByRole('button',{name:'Повторить',exact:true}).click();
      await page.getByRole('button',{name:'Готово',exact:true}).waitFor();
      assert.equal(await page.locator('#count').textContent(),'Отправлен 1 файл');
      assert.equal(await page.locator('.name span').textContent(),picked.name);
      assert.equal(await page.locator('#total').evaluate(el => el.value),1);
      assert.equal(await page.locator('article svg').isVisible(),false);
      await page.reload();
      await page.getByRole('button',{name:'Готово',exact:true}).click();
      await page.getByRole('button',{name:'Выбрать файлы',exact:true}).waitFor();
      assert.equal(writes,2);
      assert.equal(submits.size,width === 1440 ? 4 : 3);
      assert.deepEqual(errors,[]);
      await context.close();
      console.log(width + '×' + height + ': picker, approval, cancel, streamed bytes, retry, lost ACK, reload, dismiss passed');
    }
    await checkThumbnails(browser);
    await checkPairing(browser);
  } finally { await browser.close(); }
}
run().catch(e => { console.error(e); process.exitCode = 1; });
