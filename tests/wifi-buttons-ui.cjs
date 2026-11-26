const assert=require('node:assert/strict');
const path=require('node:path');
const {pathToFileURL}=require('node:url');
const {chromium}=require('playwright');
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
  const page=await browser.newPage({viewport:{width:393,height:795},isMobile:true,hasTouch:true,reducedMotion:'reduce'});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.addInitScript(()=>{
   window.calls=[];window.fixture={state:'ready',hasIr:false,buttonMode:'wifi',televisions:[],selected:'',hasGyro:true,hasShake:true,wheelSpeed:85,touchSpeed:100,gyroSpeed:100};
   window.Wizardry={networkState:()=>JSON.stringify(fixture),irStatus:()=>fixture.hasIr?'IR ready':'No IR blaster',tick(){},release(){calls.push(['release'])},aim(){},shakeContext(){},hideKeyboard(){},
    tap(key){calls.push(['tap',key])},hold(key){calls.push(['hold',key])},select(){calls.push(['select',!!fixture.aiming])},scroll(n){calls.push(['scroll',n])},
    buttonMode(mode){calls.push(['mode',mode]);fixture.buttonMode=mode;remoteUi.networkState(fixture)}};
  });
  await page.goto(pathToFileURL(path.resolve('app/assets/index.html')).href);
  assert.ok(await page.locator('[data-key="stb"]').isDisabled(),'No-IR STB is greyed out and disabled');
  assert.equal(await page.locator('[data-key="stb"]').evaluate(node=>getComputedStyle(node).opacity),'0.38');
  await page.screenshot({path:'build/phase2-2.1.5-no-ir-connected.png'});
  const publish=patch=>page.evaluate(patch=>{Object.assign(fixture,patch);remoteUi.networkState(fixture)},patch);
  assert.equal(await page.locator('#ir-status').getAttribute('data-status'),'Wi-Fi ready');
  // Actual pointer gestures, not synthetic clicks: each control must dispatch once.
  const keys=await page.locator('.handset [data-key]').evaluateAll(nodes=>nodes.map(n=>n.dataset.key));
  for(const key of keys){
   await page.evaluate(()=>calls=[]);
   if(key==='stb'){
    await page.locator('[data-key="stb"]').dispatchEvent('click');
    assert.deepEqual(await page.evaluate(()=>calls.filter(c=>['tap','hold','select'].includes(c[0]))),[]);
    continue;
   }
   await page.locator(`[data-key="${key}"]`).tap();
   const sent=await page.evaluate(()=>calls.filter(c=>['tap','hold','select'].includes(c[0])));
   assert.equal(sent.length,1,`Single dispatch for ${key}`);
   assert.equal(sent[0][0],key==='ok'?'select':await page.locator(`[data-key="${key}"]`).getAttribute('data-hold')!==null?'hold':'tap');
  }
  // Secondary functions stay single-shot and suppress the short action.
  for(const [key,secondary] of [['dash','list'],['more','ad']]){
   await page.evaluate(()=>calls=[]);
   const box=await page.locator(`[data-key="${key}"]`).boundingBox();
   await page.mouse.move(box.x+box.width/2,box.y+box.height/2);await page.mouse.down();await page.waitForTimeout(600);await page.mouse.up();
   assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='tap')),[['tap',secondary]]);
  }
  await page.locator('#ir-status').click();
  assert.equal(await page.locator('#button-mode').inputValue(),'wifi');
  await page.locator('#button-mode').scrollIntoViewIfNeeded();
  await page.screenshot({path:'build/phase2-2.1.5-button-settings.png'});
  assert.ok(await page.locator('#button-mode option[value="ir"]').isDisabled());
  await page.locator('#settings-panel [data-close-panel]').click();
  await publish({state:'idle'});assert.equal(await page.locator('#ir-status').getAttribute('data-status'),'Connect TV');
  await page.evaluate(()=>calls=[]);
  assert.ok(await page.locator('[data-key="mute"]').isDisabled(),'Offline no-IR TV controls disabled');
  assert.ok(await page.locator('#wheel').isDisabled());
  await page.locator('[data-key="mute"]').dispatchEvent('click');
  assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='tap')),[]);
  assert.ok(await page.locator('#page-arrows').isHidden());
  // Hardware IR remains usable offline while the selected preference stays Wi-Fi.
  await publish({hasIr:true});assert.equal(await page.locator('#ir-status').getAttribute('data-status'),'IR ready');
  assert.ok(await page.locator('[data-key="stb"]').isEnabled(),'IR fallback remains available');
  await page.locator('[data-key="mute"]').tap();assert.ok(await page.evaluate(()=>calls.some(c=>c[0]==='tap'&&c[1]==='mute')));
  await page.locator('#ir-status').click();assert.equal(await page.locator('#button-mode').inputValue(),'wifi');
  await page.locator('#button-mode').selectOption('ir');
  assert.ok(await page.evaluate(()=>calls.some(c=>c[0]==='mode'&&c[1]==='ir')));
  await publish({state:'ready'});assert.equal(await page.locator('#ir-status').getAttribute('data-status'),'IR ready');
  await page.locator('#button-mode').selectOption('wifi');assert.equal(await page.locator('#ir-status').getAttribute('data-status'),'Wi-Fi ready');
  await page.locator('#settings-panel [data-close-panel]').click();
  await publish({aiming:true});await page.evaluate(()=>calls=[]);await page.locator('#wheel').tap();
  assert.deepEqual(await page.evaluate(()=>calls.filter(c=>['tap','hold','select'].includes(c[0]))),[['select',true]]);
  assert.deepEqual(errors,[]);
  console.log(`PASS: ${keys.length} visible buttons, secondary holds, no-IR Wi-Fi gating, offline fallback UI, preference changes and atomic air-mouse selection.`);
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
