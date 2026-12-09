// Run with Playwright on NODE_PATH. BROWSER_BIN can select a local Chromium browser.
const {chromium} = require('playwright');
const fs = require('node:fs/promises');
const assert = require('node:assert/strict');
const {resolve, join} = require('node:path');
const assets = resolve(__dirname, '../../../app/assets');
const mime = {js:'text/javascript', css:'text/css', ttf:'font/ttf', svg:'image/svg+xml', html:'text/html'};
(async () => {
  const browser = await chromium.launch({executablePath:process.env.BROWSER_BIN,headless:true,
    args:['--disable-background-networking','--disable-gpu']});
  try {
    const page = await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true});
    const errors = [];
    page.on('pageerror', e => errors.push(e.message));
    let active = false, revision = 1, id = 1, field = null, actionCount = 0, busy = false, cancel = false;
    const snapshot = () => ({id, revision, field});
    await page.route('http://keyboard.test/**', async route => {
      const request = route.request();
      const path = new URL(request.url()).pathname;
      const send = (json,status=200) => route.fulfill({status, json});
      if (path === '/api/v1/clients') {
        const {pin} = request.postDataJSON();
        if (busy) return send({code:'keyboard_busy'},409);
        if (pin == null) return send({pairingId:'id'},202);
        if (pin !== '0042') return send({code:'invalid_pin'},403);
        active = true;
        return send({token:'test-key'},201);
      }
      if (path.startsWith('/api/v1/pairings/')) return cancel ? send({code:'pairing_cancelled'},410) : send({});
      if (path.startsWith('/api/')) {
        if (!active || request.headers().authorization !== 'Bearer test-key') return send({code:'unauthorized'},401);
        if (path.endsWith('edit')) {
          const value = request.postDataJSON();
          if (value.revision !== revision || value.id !== id) return send({code:'editor_changed'},409);
          await new Promise(r=>setTimeout(r,60));
          Object.assign(field, {text:value.text, selectionStart:value.selectionStart, selectionEnd:value.selectionEnd});
          revision++;
        } else if (path.endsWith('action')) actionCount++;
        return send(snapshot());
      }
      const file = path === '/' ? 'index.html' : path.slice(1);
      const shared = ['paperplane.svg','pin-entry.js','backdrop.js','sender.css','manrope.ttf'].includes(file);
      return route.fulfill({contentType:mime[file.split('.').pop()], body:await fs.readFile(
        join(assets, shared ? 'file-transfer' : 'keyboard', file))});
    });
    const wait = predicate => page.waitForFunction(predicate, null, {timeout:5000});
    await page.goto('http://keyboard.test/');
    await page.waitForSelector('#join:visible');
    assert(await page.locator('.brand-mark').evaluate(img => img.complete && img.naturalWidth === 48));
    assert.equal(await page.locator('#detail').innerText(),'чтобы подключить клавиатуру к устройству');
    async function pin(code) {
      await page.locator('#pin').fill(code);
      await page.locator('#join button').click();
    }
    await pin('1142');
    await page.waitForSelector('#pin-error:visible');
    assert.equal(await page.locator('#pin-error').innerText(),'Неправильный код');
    await pin('0042');
    await page.waitForSelector('#connected:visible');
    assert.equal(await page.locator('#editor').isDisabled(),true);
    const bounds = await page.locator('#editor').boundingBox();
    assert.equal(bounds.x,16); assert.equal(bounds.width,358); assert.equal(bounds.height,52); assert.equal(bounds.y+52,820);
    field = {text:'',selectionStart:0,selectionEnd:0,label:'Название фильма',hint:'Введите название',error:'',
      inputType:1,imeOptions:3,actionLabel:'',maxLength:100,readOnly:false};
    revision++;
    await wait(()=>!document.querySelector('#editor').disabled);
    assert.equal(await page.locator('#label').innerText(),'Название фильма');
    assert.equal(await page.locator('#editor').getAttribute('enterkeyhint'),'search');
    await page.locator('#editor').pressSequentially('Paperplane TV', {delay:4});
    for(let i=0;i<80 && field.text!=='Paperplane TV';i++) await page.waitForTimeout(30);
    assert.equal(field.text,'Paperplane TV');
    await page.locator('#editor').evaluate(el=>el.setSelectionRange(3,8,'backward'));
    for(let i=0;i<50 && (field.selectionStart!==8 || field.selectionEnd!==3);i++) await page.waitForTimeout(30);
    assert.equal(field.selectionStart,8); assert.equal(field.selectionEnd,3);
    await page.locator('#editor').press('Enter');
    for(let i=0;i<50 && !actionCount;i++) await page.waitForTimeout(30);
    assert.equal(actionCount,1);
    id++; revision++;
    field = {...field, inputType:0x20001, imeOptions:1, text:'TV', selectionStart:2, selectionEnd:2, error:'Проверьте текст'};
    await page.waitForSelector('textarea#editor:visible');
    assert.equal(await page.locator('#editor').inputValue(),'TV');
    assert.equal(await page.locator('#editor').getAttribute('aria-invalid'),'true');
    field = null; id++; revision++;
    await wait(()=>document.querySelector('#editor').disabled);
    assert.equal(await page.locator('#editor').inputValue(),'');
    await page.reload(); await page.waitForSelector('#connected:visible');
    active = false; busy = true;
    await page.waitForSelector('#action:visible'); await page.locator('#action').click();
    await page.waitForFunction(()=>document.querySelector('#title').textContent==='Клавиатура уже подключена');
    busy = false; cancel = true; await page.locator('#action').click();
    await page.waitForFunction(()=>document.querySelector('#detail').textContent==='На устройстве отменили подключение');
    assert.deepEqual(errors,[]);
    console.log('PASS mobile Chromium: PIN validation, PIN submit, disabled dock geometry, metadata, coalesced edits, reverse selection, IME action, remote multiline/error, detachment, refresh, TV disconnect, busy and cancel; zero page errors');
  } finally { await browser.close(); }
})().catch(error=>{console.error(error);process.exitCode=1;});
