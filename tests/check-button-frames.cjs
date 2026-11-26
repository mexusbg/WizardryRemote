// Run after ButtonInstrumentation completes against mock-reconnect-tv.cjs.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const events=JSON.parse(fs.readFileSync('build/reconnect-fixture-events.json'));
const phases=new Map();let phase;
for(const event of events){if(event.kind==='phase'){phase=event.name;phases.set(phase,[])}else if(phase)phases.get(phase).push(event)}
assert.equal(events.findLast(e=>e.kind==='phase')?.name,process.argv.includes('--keyboard')?'keyboard-done':'done','Wait for the current native run to finish');
if(process.argv.includes('--keyboard')){
 assert.ok(phases.has('keyboard-done'),'Native keyboard run did not complete');
 assert.deepEqual(phases.get('keyboard').filter(e=>e.kind==='text-insert').map(e=>e.payload),[{text:'Native Enter sends once',replace:0}],'Native WebView Enter submits once');
 console.log('PASS: native keyboard sends exactly one text request.');process.exit(0);
}
assert.ok(phases.has('done'),'Native backend run did not complete');
const frames=name=>(phases.get(name)||[]).filter(e=>e.kind==='pointer-message');
const names=name=>frames(name).map(e=>/^type:button\nname:([^\n]+)\n\n$/.exec(e.text)?.[1]||e.text);
assert.deepEqual(names('buttons'),['POWER','0','1','2','3','4','5','6','7','8','9','DASH','LIST','SCREEN_REMOTE','AD','VOLUMEUP','VOLUMEDOWN','MUTE','CHANNELUP','CHANNELDOWN','HOME','MENU','UP','DOWN','LEFT','RIGHT','BACK','RED','GREEN','YELLOW','BLUE','PLAY','PAUSE','ENTER']);
assert.deepEqual(phases.get('buttons').filter(e=>e.kind==='app-launch').map(e=>({uri:e.uri,...e.payload})),['netflix','amazon','ui30','com.webos.app.tvguide','com.webos.app.inputpicker'].map(id=>({uri:'ssap://system.launcher/launch',id})),'One acknowledged launcher request per app/menu, no unsupported Guide/Input keys');
for(const phase of ['input-legacy','input-rejected'])assert.deepEqual(phases.get(phase).filter(e=>e.kind==='app-launch').map(e=>e.payload.id),['com.webos.app.inputpicker','com.webos.app.inputmgr'],phase+' tries legacy UI at most once');
for(const phase of ['input-permission','input-unknown','input-timeout'])assert.deepEqual(phases.get(phase).filter(e=>e.kind==='app-launch').map(e=>e.payload.id),['com.webos.app.inputpicker'],phase+' must not attempt another UI');
assert.deepEqual(phases.get('voice-menu').filter(e=>e.kind==='app-launch').map(e=>e.payload.id),['com.webos.app.tvguide','com.webos.app.inputpicker'],'Voice and remote use same menu routes');
for(const [phase,id] of [['app-refused','netflix'],['app-timeout','amazon']]){
 assert.deepEqual(phases.get(phase).filter(e=>e.kind==='app-launch').map(e=>e.payload),[{id}],phase+' sends once with no retry');
 assert.deepEqual(frames(phase),[],phase+' must not replay an app shortcut key');
}
assert.deepEqual(frames('aim-click').map(e=>e.text),['type:click\n\n'],'Air mode uses click without ENTER');
const repeated=names('repeat');assert.ok(repeated.length>=2&&repeated.every(name=>name==='VOLUMEUP'),'Only held volume repeats');
assert.deepEqual(names('digit'),['0'],'Held digit sends once');
for(const [phase,key] of [['mode-cancel','VOLUMEDOWN'],['deadline','RIGHT'],['disconnect-cancel','CHANNELUP'],['background-cancel','LEFT']])assert.deepEqual(names(phase),[key],phase+' stops before next repeat');
for(const phase of ['ir-no-emitter','offline','done'])assert.deepEqual(names(phase),[],phase+' sends no network frames');
console.log('PASS: exact native wire frames, Netflix/Prime/Rakuten launcher requests, pointer-only air click, repeat and cancellation; no unsupported or duplicate sends.');
