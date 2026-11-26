const assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const {chromium}=require('playwright');
(async()=> {
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try {
  const page=await browser.newPage({viewport:{width:393,height:795},isMobile:true,hasTouch:true,reducedMotion:'reduce'});
  const errors=[];page.on('pageerror',e=>errors.push(String(e)));
  await page.addInitScript(()=> {
   window.fixture={televisions:[{name:'Living room',ip:'192.168.1.10'}],selected:'192.168.1.10',state:'idle',message:'Disconnected',hasGyro:true,hasShake:true,wheelSpeed:85,touchSpeed:100,gyroSpeed:100,micMode:'offline'};
   window.irCalls=[];
   window.Wizardry={networkState:()=>JSON.stringify(fixture),irStatus:()=> 'IR ready',tick(){},aim(){},shakeContext(){},hideKeyboard(){},tap(k){irCalls.push(k)},microphone(){remoteUi.voiceStatus(true,'Listening offline…')},cancelVoice(){}};
  });
  await page.goto(pathToFileURL(require('node:path').resolve('app/assets/index.html')).href);
  const publish=state=>page.evaluate(state=>{fixture.state=state;remoteUi.networkState(fixture)},state);
  assert.ok(await page.locator('#page-arrows').isHidden());
  const disconnectedSize=await page.locator('.handset').boundingBox();
  assert.equal(await page.locator('#wheel-hint').textContent(),'Wizardry Remote');
  await publish('ready');
  assert.deepEqual(await page.locator('.handset').boundingBox(),disconnectedSize,'Connection must not resize the remote');
  assert.equal(await page.locator('#wheel-hint').textContent(),'Wizardry Remote');
  for(const size of [{width:280,height:568},{width:375,height:667},{width:393,height:795},{width:480,height:960},{width:844,height:390}]) {
   await page.setViewportSize(size);
   const handset=await page.locator('.handset').boundingBox();
   const pad=await page.locator('.dpad').boundingBox();
   for(const key of ['home','settings','back','guide']) {
    const b=await page.locator(`[data-key="${key}"]`).boundingBox();
    assert.ok(b.y+b.height<=pad.y||b.y>=pad.y+pad.height,`${key} must clear the entire D-pad`);
   }
   for(const id of ['previous-page','next-page']) {
    const b=await page.locator('#'+id).boundingBox();
    assert.ok(b.width>=28&&b.height>=48,'Responsive arrow target clears the handset on narrow phones');
    assert.ok(b.x>=0&&b.x+b.width<=size.width,'Arrow stays inside safe viewport');
    assert.ok(id==='previous-page'?b.x+b.width<=handset.x:b.x>=handset.x+handset.width,'Arrow must not overlap remote');
   }
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'No horizontal overflow');
  }
  await page.setViewportSize({width:393,height:795});
  for(const id of ['previous-page','next-page']) {
   await page.locator('#'+id).click();
   await page.waitForTimeout(40);
   assert.equal(await page.locator('#page-deck').getAttribute('data-page'),'pointer');
   const mouseArrows=await page.locator('.page-arrow').evaluateAll(es=>es.map(e=>{const b=e.getBoundingClientRect();return [b.x,b.y,b.width,b.height]}));
   const touchSize=await page.locator('#touchpad').boundingBox();
   assert.ok(touchSize.width>300,'Touchpad retains the full landscape width on a 393px phone');
   assert.ok(mouseArrows.every(b=>b[1]>=touchSize.y+touchSize.height),'Arrows clear the touchpad vertically');
   if(id==='previous-page')await page.screenshot({path:'build/phase2-2.1.3-mouse.png'});
   await page.locator('#focus-keyboard').click();
   assert.deepEqual(await page.locator('#touchpad').boundingBox(),touchSize,'Keyboard must not shift or resize the touchpad');
   if(id==='previous-page')await page.screenshot({path:'build/phase2-2.1.3-keyboard.png'});
   await page.locator('#focus-keyboard').click();
   await page.locator('#'+id).click();
   await page.waitForTimeout(40);
   assert.equal(await page.locator('#page-deck').getAttribute('data-page'),'remote');
   assert.deepEqual(await page.locator('.page-arrow').evaluateAll(es=>es.map(e=>{const b=e.getBoundingClientRect();return [b.x,b.y,b.width,b.height]})),mouseArrows,'Arrows stay in identical positions on both pages');
  }
  assert.deepEqual(await page.evaluate(()=>irCalls),[],'Page arrows never send TV commands');
  await page.locator('#ir-status').click();
  assert.ok(await page.locator('#page-arrows').isHidden());
  assert.equal(await page.locator('#manual-tv').evaluate(e=>e.open),false);
  await page.locator('#manual-tv summary').click();
  assert.ok(await page.locator('#forget-tv').isVisible());
  await page.locator('#settings-panel .panel-close').click();
  await page.locator('#next-page').click();
  await publish('idle');
  await page.waitForTimeout(60);
  assert.equal(await page.locator('#page-deck').getAttribute('data-page'),'remote');
  assert.ok(await page.locator('#page-arrows').isHidden());
  await page.locator('#voice-dictate').click();
  await page.evaluate(()=>remoteUi.voiceStatus(false,'Sent by IR.'));
  await page.waitForTimeout(2100);
  assert.equal(await page.locator('#voice-dialog').evaluate(e=>e.open),false,'Terminal voice feedback closes automatically');
  await page.locator('#voice-dictate').click();
  await page.evaluate(()=>remoteUi.voiceStatus(false,'A completed earlier command.'));
  await page.waitForTimeout(900);
  await page.evaluate(()=>remoteUi.voiceStatus(true,'Listening again…'));
  await page.waitForTimeout(1200);
  assert.equal(await page.locator('#voice-dialog').evaluate(e=>e.open),true,'Previous auto-close timer must not end new listening');
  await page.locator('#voice-close').click();
  assert.deepEqual(errors,[]);
  console.log('PASS: connected-only arrows, responsive nonoverlapping targets, button-only Settings, connection loss and voice auto-close timer isolation.');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
