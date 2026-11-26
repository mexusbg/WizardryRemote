const assert = require('node:assert/strict');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');
(async()=> {
  const browser=await chromium.launch({channel:'chrome',headless:true});
  try {
    const page=await browser.newPage({viewport:{width:393,height:795},isMobile:true,hasTouch:true});
    const errors=[];page.on('pageerror',e=>errors.push(String(e)));
    await page.addInitScript(()=> {
      window.calls=[];
      window.fixture={televisions:[{name:'Mock TV',ip:'192.168.1.10'}],selected:'192.168.1.10',state:'ready',message:'Connected',hasGyro:true,hasShake:true,wheelSpeed:85,touchSpeed:100,gyroSpeed:100,micMode:'dictation'};
      const publish=()=>window.remoteUi.networkState(window.fixture);
      window.Wizardry={networkState:()=>JSON.stringify(window.fixture),irStatus:()=> 'IR ready',tick(){},aim(){},shakeContext(){},
        micMode(mode){window.fixture.micMode=mode;publish()},microphone(){window.calls.push('offline');window.remoteUi.voiceStatus(true,'Listening offline…')},
        cancelVoice(){window.calls.push('cancel')},dictate(){window.calls.push('dictation')},hideKeyboard(){}};
    });
    await page.goto(pathToFileURL(require('node:path').resolve('app/assets/index.html')).href);
    await page.locator('#voice-dictate').click();
    assert.deepEqual(await page.evaluate(()=>calls),['dictation']);
    await page.locator('#pointer-panel .panel-close').click();
    await page.waitForTimeout(300);
    await page.locator('#ir-status').click();
    await page.locator('#mic-mode').selectOption('offline');
    await page.locator('#settings-panel .panel-close').click();
    await page.waitForTimeout(300);
    await page.locator('#voice-dictate').click();
    assert.ok(await page.locator('#voice-dialog').evaluate(e=>e.open));
    assert.equal(await page.locator('#voice-status').textContent(),'Listening offline…');
    assert.equal(await page.locator('#page-deck').getAttribute('data-page'),'remote');
    await page.evaluate(()=>remoteUi.voiceStatus(false,'TV accepted: Turn screen off.'));
    assert.equal(await page.locator('#voice-close').textContent(),'Close');
    await page.locator('#voice-close').click();
    assert.ok(await page.locator('#voice-dialog').evaluate(e=>!e.open));
    await page.evaluate(()=>{fixture.state='idle';remoteUi.networkState(fixture)});
    await page.locator('#voice-dictate').click();
    assert.ok(await page.locator('#voice-dialog').evaluate(e=>e.open),'Offline mic must remain usable for IR without a connection');
    await page.locator('#voice-close').click();
    await page.locator('#voice-dictate').click();
    assert.equal(await page.evaluate(()=>remoteUi.closePanel()),true);
    assert.ok(await page.locator('#voice-dialog').evaluate(e=>!e.open));
    await page.locator('#ir-status').click();
    await page.locator('#mic-mode').selectOption('dictation');
    assert.equal(await page.locator('#voice-dictate').getAttribute('aria-label'),'Dictate text for TV');
    assert.deepEqual(errors,[]);
    console.log('PASS: microphone mode selection, default dictation, offline dialog, cancel/back and unchanged remote page.');
  } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
