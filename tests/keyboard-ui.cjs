const assert=require('node:assert/strict');
const {pathToFileURL}=require('node:url');
const path=require('node:path');
const {chromium}=require('playwright');
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
  const page=await browser.newPage({viewport:{width:393,height:795},isMobile:true,hasTouch:true,reducedMotion:'reduce'});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.addInitScript(()=>{
   window.calls=[];window.fixture={state:'ready',selected:'192.168.1.10',televisions:[{ip:'192.168.1.10',name:'Mock TV'}],hasIr:false,buttonMode:'wifi',hasGyro:true,hasShake:true,wheelSpeed:85,touchSpeed:100,gyroSpeed:100,aimIdleSeconds:8};
   window.Wizardry={networkState:()=>JSON.stringify(fixture),irStatus:()=> 'No IR blaster',aim(){},shakeContext(){},hideKeyboard(){},showKeyboard(){},release(){},tick(){},
    sendText(text){calls.push(['text',text])},textKey(key){calls.push(['key',key])},
    aimIdleSeconds(value){calls.push(['idle',value]);fixture.aimIdleSeconds=value;remoteUi.networkState(fixture)}};
  });
  await page.goto(pathToFileURL(path.resolve('app/assets/index.html')).href);
  await page.locator('#ir-status').click();assert.equal(await page.locator('#aim-idle').inputValue(),'8');
  await page.locator('#aim-idle').fill('2');await page.locator('#aim-idle').dispatchEvent('change');
  assert.equal(await page.locator('#aim-idle-value').textContent(),'2 s');
  assert.ok(await page.evaluate(()=>calls.some(c=>c[0]==='idle'&&c[1]===2)));
  await page.locator('#settings-panel [data-close-panel]').click();await page.locator('#next-page').click();
  await page.evaluate(()=>{fixture.aiming=true;remoteUi.networkState(fixture)});
  assert.match(await page.locator('#gyro-instruction').textContent(),/2 seconds/);
  const pad=await page.locator('#touchpad').boundingBox();await page.locator('#focus-keyboard').click();
  assert.deepEqual(await page.locator('#touchpad').boundingBox(),pad,'Opening composer preserves touchpad size');
  const draft=page.locator('#tv-text');assert.equal(await draft.evaluate(n=>n.tagName),'INPUT');assert.equal(await draft.getAttribute('enterkeyhint'),'send');
  await draft.fill('Search for a film');await draft.press('Enter');await draft.press('Enter');
  assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='text')),[['text','Search for a film']],'Enter sends once while awaiting acknowledgement');
  await page.evaluate(()=>remoteUi.textResult('text-insert-1',true,'Sent'));assert.equal(await draft.inputValue(),'');
  await draft.press('Enter');assert.equal(await page.evaluate(()=>calls.filter(c=>c[0]==='text').length),1,'Empty Enter ignored');
  await draft.fill('Composition');await draft.dispatchEvent('keydown',{key:'Enter',isComposing:true});
  assert.equal(await page.evaluate(()=>calls.filter(c=>c[0]==='text').length),1,'IME composition confirmation does not send');
  await draft.press('Enter');await draft.fill('Edited after sending');
  await page.evaluate(()=>remoteUi.textResult('text-insert-2',true,'Sent'));assert.equal(await draft.inputValue(),'Edited after sending','Acknowledgement preserves later edits');
  await page.locator('#tv-enter').click();assert.ok(await page.evaluate(()=>calls.some(c=>c[0]==='key'&&c[1]==='enter')),'TV Enter is a separate action');
  await draft.press('Enter');await page.evaluate(()=>remoteUi.textResult('text-insert-3',false,'Refused'));assert.equal(await draft.inputValue(),'Edited after sending','Failed send keeps draft');
  await page.evaluate(()=>{fixture.state='idle';remoteUi.networkState(fixture);document.getElementById('text-form').requestSubmit()});
  assert.equal(await page.evaluate(()=>calls.filter(c=>c[0]==='text').length),3,'Offline submit does not send');
  assert.deepEqual(errors,[]);console.log('PASS: single-line Enter/Send, pending/empty/composition guards, ack/edit/failure preservation, TV Enter separation, idle-time setting and stable pad.');
 }finally{await browser.close()}
})().catch(error=>{console.error(error);process.exitCode=1});
