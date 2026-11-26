const assert=require('node:assert/strict');
const path=require('node:path');
const {pathToFileURL}=require('node:url');
const {chromium}=require('playwright');
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
  const page=await browser.newPage({viewport:{width:393,height:795},isMobile:true,hasTouch:true,reducedMotion:'reduce'});
  const errors=[];page.on('pageerror',error=>errors.push(error.message));
  await page.addInitScript(()=>{
   window.calls=[];window.fixture={state:'ready',televisions:[{name:'Living room TV',ip:'192.168.1.10'}],selected:'192.168.1.10',hasGyro:true,hasShake:true,shakeEnabled:true,shakeStrength:'balanced',wheelSpeed:85,touchSpeed:100,gyroSpeed:100};
   const publish=()=>remoteUi.networkState(fixture);
   window.Wizardry={networkState:()=>JSON.stringify(fixture),irStatus:()=> 'IR ready',tick(){},release(){},hideKeyboard(){},showKeyboard(){},
    select(){calls.push(['select',!!fixture.aiming])},tap(key){calls.push(['ir',key])},hold(key){calls.push(['ir',key])},
    shakeContext(value){calls.push(['shakeContext',value])},shakeEnabled(value){fixture.shakeEnabled=value;publish()},shakeStrength(value){fixture.shakeStrength=value;publish()},
    aim(value){fixture.aiming=value;publish()},click(){calls.push(['click'])},move(x,y){calls.push(['move',x,y])},scroll(y){calls.push(['scroll',y])}};
  });
  await page.goto(pathToFileURL(path.resolve('app/assets/index.html')).href);
  await page.locator('#wheel').tap();
  assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='select')),[['select',false]],'Wheel tap invokes one atomic native selection');
  await page.evaluate(()=>{fixture.aiming=true;remoteUi.networkState(fixture)});
  assert.equal(await page.locator('.wheel-label').textContent(),'Click');
  assert.ok((await page.locator('#wheel-hint').textContent()).includes('Air mouse'));
  await page.locator('#wheel').tap();
  assert.deepEqual(await page.evaluate(()=>calls.filter(c=>c[0]==='select')),[['select',false],['select',true]],'Active-mode tap invokes one selection');
  await page.locator('#wheel').focus();await page.keyboard.press('Enter');
  assert.equal((await page.evaluate(()=>calls.filter(c=>c[0]==='select'))).length,3,'Keyboard activation does not double-select');
  await page.locator('[data-key="up"]').tap();
  assert.ok(await page.evaluate(()=>calls.some(c=>c[0]==='ir'&&c[1]==='up')),'Other remote keys retain IR');
  await page.locator('#ir-status').click();
  await page.locator('#shake-strength').selectOption('gentle');
  assert.equal(await page.evaluate(()=>fixture.shakeStrength),'gentle');
  await page.locator('#shake-aim').uncheck();assert.ok(await page.locator('#shake-strength').isDisabled());
  await page.locator('#shake-aim').check();
  await page.locator('#settings-panel [data-close-panel]').click();
  await page.locator('#next-page').click();
  for(const size of [{width:280,height:568},{width:375,height:667},{width:393,height:795},{width:480,height:960}]){
   await page.setViewportSize(size);
   const pad=await page.locator('#touchpad').boundingBox();
   assert.ok(Math.abs(pad.width/pad.height-16/9)<.02,'Landscape pad proportions');
   for(const id of ['previous-page','next-page']){
    const arrow=await page.locator('#'+id).boundingBox();
    assert.ok(arrow.y>=pad.y+pad.height-1,'Page arrows clear the touchpad');
   }
   const before=await page.locator('#touchpad').boundingBox();await page.locator('#focus-keyboard').click();
   assert.deepEqual(await page.locator('#touchpad').boundingBox(),before,'Typing controls preserve touchpad geometry');
   await page.locator('#focus-keyboard').click();
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'No horizontal overflow');
  }
  assert.deepEqual(errors,[]);
  console.log('PASS: atomic wheel selection, air-mode indication, shake effort, responsive pad/arrows and keyboard geometry.');
 }finally{await browser.close()}
})().catch(error=>{console.error(error);process.exitCode=1});
