const assert=require('node:assert/strict');
const path=require('node:path');
const fs=require('node:fs/promises');
const { remoteSizes, allViewSizes } = require('./layout-sizes.cjs');
const {chromium}=require('playwright');
(async()=>{
 const version=(await fs.readFile('app/build.gradle','utf8')).match(/versionName = '([^']+)'/)[1];
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
  const page=await browser.newPage({viewport:{width:393,height:795},isMobile:true,hasTouch:true,deviceScaleFactor:3,reducedMotion:'reduce'});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  // Chrome's own favicon fetch bypasses page routes; the APK WebView has no tab icon.
  page.on('console',m=>{if(m.type()==='error'&&m.location().url!=='http://remote.test/favicon.ico')errors.push({message:m.text(),url:m.location().url})});
  page.on('requestfailed',r=>errors.push({url:r.url(),failure:r.failure()?.errorText}));
  await page.route('http://remote.test/**',async route=>{
   const name=new URL(route.request().url()).pathname.slice(1);
   const types={html:'text/html',css:'text/css',js:'text/javascript',svg:'image/svg+xml',ttf:'font/ttf'};
   try{await route.fulfill({body:await fs.readFile(path.resolve('app/assets',name)),contentType:types[name.split('.').pop()]||'text/plain'})}
   catch{await route.fulfill({status:404,body:''})}
  });
  await page.addInitScript(()=>{
   window.calls=[];window.fixture={state:'idle',buttonMode:'ir',hasIr:true,televisions:[{ip:'192.168.1.10',name:'Living room'}],selected:'192.168.1.10',hasGyro:true,hasShake:true,wheelSpeed:85,touchSpeed:100,gyroSpeed:100};
   window.Wizardry={networkState:()=>JSON.stringify(fixture),irStatus:()=>fixture.hasIr?'IR ready':'No IR blaster',tick(){},aim(){},shakeContext(){},hideKeyboard(){},release(){},
    tap(k){calls.push(k)},hold(k){calls.push(k)}};
  });
  await page.goto('http://remote.test/index.html');await page.evaluate(()=>document.fonts.ready);
  assert.ok(await page.evaluate(()=>document.fonts.check('650 10px "DM Sans"')),'Bundled font loads from the same origin as the APK UI');
  for(const size of remoteSizes){
   await page.setViewportSize(size);
   await page.evaluate(()=>{fixture.state='idle';fixture.buttonMode='ir';remoteUi.networkState(fixture)});
   const before=await page.locator('.handset').boundingBox();
   assert.equal(await page.locator('#ir-status').textContent(),'IR');
   assert.match(await page.locator('#ir-status').getAttribute('aria-label'),/IR ready/,'Full readiness remains accessible');
   for(const mode of ['ir','wifi']){
    await page.evaluate(mode=>{fixture.state='ready';fixture.buttonMode=mode;remoteUi.networkState(fixture)},mode);
    const frame=await page.locator('.handset').boundingBox();assert.deepEqual(frame,before,'Connection and button method never change handset geometry');
    const top=await page.locator('.top-row > button').evaluateAll(nodes=>nodes.map(n=>{const r=n.getBoundingClientRect();return {x:r.x,right:r.right,y:r.y,bottom:r.bottom,width:r.width,height:r.height,clipped:n.scrollWidth>n.clientWidth+1}}));
    assert.ok(top[0].right+3<=top[1].x&&top[1].right+3<=top[2].x,`${size.width}px ${mode}: status clears both circles`);
    assert.ok(!top[1].clipped,`${size.width}px ${mode}: compact status never clips`);
    assert.ok(top[1].height<=30,`${size.width}px: status stays a single row`);
    for(const circle of [top[0],top[2]])assert.ok(Math.abs(circle.width-circle.height)<.5,'Circular keys stay circular');
    const labels=await page.locator('.utility,.zero small,.more small,.label,.wheel-hint').evaluateAll(nodes=>nodes.map(n=>{
     const r=n.getBoundingClientRect(),range=document.createRange();range.selectNodeContents(n);const t=range.getBoundingClientRect();
     const button=n.closest('button'),owner=button?button.getBoundingClientRect():r;
     const inset=button?6:0;
     return {text:n.textContent,oneLine:getComputedStyle(n).whiteSpace==='nowrap',
      fits:t.left>=owner.left+inset-.5&&t.right<=owner.right-inset+.5,
      fitsHeight:t.top>=owner.top+1&&t.bottom<=owner.bottom-1};
    }));
    assert.ok(labels.every(l=>l.oneLine&&l.fits),`${size.width}px labels fit inside their actual buttons: ${JSON.stringify(labels.filter(l=>!l.oneLine||!l.fits))}`);
    assert.ok(labels.filter(l=>l.text==='QUICK ACCESS').every(l=>l.fitsHeight),'Quick Access has vertical breathing room');
    for(const id of ['previous-page','next-page']){
     const arrow=await page.locator('#'+id).boundingBox();
     assert.ok(arrow.width>=28&&arrow.height>=48,'Page arrows retain usable targets');
     assert.ok(arrow.x+arrow.width<=frame.x+1||arrow.x>=frame.x+frame.width-1,'Arrow targets do not overlap the handset');
    }
    assert.ok(frame.y>=-1&&frame.y+frame.height<=size.height+1,`${size.width}x${size.height}: full remote fits vertically`);
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'No horizontal overflow');
   }
   if([344,393].includes(size.width))await page.screenshot({path:`build/layout-${version}-${size.width}-wifi.png`});
  }
  await page.evaluate(()=>{fixture.hasIr=false;fixture.state='idle';remoteUi.networkState(fixture)});
  assert.equal(await page.locator('#ir-status').textContent(),'Connect');assert.match(await page.locator('#ir-status').getAttribute('title'),/Connect TV/);
  await page.locator('#ir-status').click();assert.ok(await page.locator('#settings-panel').isVisible(),'Compact badge still opens Settings');
  const done=page.locator('#settings-panel .panel-close');
  await done.click();
  await page.evaluate(()=>{fixture.state='ready';remoteUi.networkState(fixture)});
  const assertPanelWidth=async panel=>{
   assert.ok(await panel.evaluate(n=>n.scrollWidth<=n.clientWidth+1),'Panel has no sideways overflow');
  };
  for(const size of allViewSizes){
   await page.setViewportSize(size);
   const remote=page.locator('#remote-page');
   assert.ok(await remote.evaluate(n=>n.scrollWidth<=n.clientWidth+1),'Handset never scrolls sideways');
   await remote.evaluate(n=>n.scrollTop=0);
   assert.ok((await page.locator('[data-key="power"]').boundingBox()).y>=0,'Power stays reachable at the top');
   const pause=page.locator('[data-key="pause"]');
   await pause.tap();assert.equal(await page.evaluate(()=>calls.at(-1)),'pause','Bottom key stays reachable on short screens');
   await page.locator('#ir-status').tap();
   const settings=page.locator('#settings-panel');
   await assertPanelWidth(settings);
   await page.evaluate(()=>remoteUi.discovery(false,[{ip:'192.168.1.11',name:'LG-'.repeat(22)}],'One TV found'));
   await assertPanelWidth(settings);
   if(size.width===256)await page.screenshot({path:`build/layout-${version}-compact-settings.png`});
   await page.locator('#mic-mode').scrollIntoViewIfNeeded();
   const doneBox=await done.boundingBox();assert.ok(doneBox.y>=0&&doneBox.y+doneBox.height<=size.height,'Settings Done stays in view while scrolling');
   await done.tap();await page.locator('#next-page').tap();
   const pointer=page.locator('#pointer-panel');
   await pointer.evaluate(n=>n.scrollTop=0);
   await assertPanelWidth(pointer);
   const pad=await page.locator('#touchpad').boundingBox();
   assert.ok(Math.abs(pad.width/pad.height-16/9)<.02,'Touchpad remains landscape');
   const visibleArrows=await page.locator('#next-page').isVisible();
   if(visibleArrows){
    const arrow=await page.locator('#next-page').boundingBox();
    assert.ok(arrow.y>=pad.y+pad.height-1,'Arrow clears the touchpad');
   }
   await page.locator('#focus-keyboard').tap();
   await page.locator('#tv-text').fill('Retain this draft');
   if(size.width===393){
    await page.setViewportSize({width:size.width,height:320});
    await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
    const editor=await page.locator('#tv-text').boundingBox();
    assert.ok(editor.y>=48&&editor.y+editor.height<=320,'Focused text stays visible as the keyboard shrinks the viewport');
    await page.setViewportSize(size);
   }
   await page.locator('#send-text').scrollIntoViewIfNeeded();
   await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
   if(await pointer.evaluate(n=>n.scrollTop>1))assert.ok(await page.locator('#next-page').isHidden(),'Scrolled typing controls are clear of the arrows');
   const send=page.locator('#send-text');
   assert.ok(await send.evaluate(n=>{const r=n.getBoundingClientRect();return n.contains(document.elementFromPoint(r.x+r.width/2,r.y+r.height/2));}),'Send text receives taps at its visible centre');
   await assertPanelWidth(pointer);
   const back=pointer.locator('[data-close-panel]');
   const backBox=await back.boundingBox();assert.ok(backBox.y>=0&&backBox.y+backBox.height<=size.height,'Back remains visible while typing');
   if(size.width===344)await page.screenshot({path:`build/layout-${version}-compact-keyboard.png`});
   await page.locator('#pointer-settings').tap();await done.tap();
   assert.equal(await page.locator('#page-deck').getAttribute('data-page'),'pointer','Done returns to the view that opened Settings');
   assert.equal(await page.locator('#tv-text').inputValue(),'Retain this draft');
   await page.locator('#focus-keyboard').tap();await back.tap();
  }
  await page.locator('#next-page').tap();await page.locator('#pointer-settings').tap();
  await page.evaluate(()=>{fixture.state='idle';remoteUi.networkState(fixture)});
  await done.tap();assert.equal(await page.locator('#page-deck').getAttribute('data-page'),'remote','Done falls back to Remote when TV disconnects');
  assert.deepEqual(errors,[]);console.log('PASS: remote fit, short-screen scroll reachability, Settings overflow and return, sticky pointer navigation, and unobstructed typing.');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
