const fs = require('node:fs');
const https = require('node:https');
const assert = require('node:assert/strict');
const {WebSocketServer} = require('ws');
const server = https.createServer({pfx:fs.readFileSync('build/mock-tv.p12'),passphrase:'mock-test-only'});
const wss = new WebSocketServer({server});
const calls = [];
wss.on('connection',(socket,req)=> {
  if(req.url.startsWith('/resources/')) {
    socket.on('message',data=> {
      const text=data.toString();
      assert.ok(text.startsWith('type:button\nname:'));
      calls.push({button:text});fs.writeFileSync('build/voice-command-events.json',JSON.stringify(calls,null,2));
    });return;
  }
  socket.on('message',data=> {
    const m = JSON.parse(data);
    const reply = (payload, error) => socket.send(JSON.stringify({id:m.id,type:error?'error':'response',...(error?{error}:{}),payload}));
    if(m.type==='register') {
      assert.ok(m.payload.manifest.permissions.includes('CONTROL_TV_SCREEN'));
      socket.send(JSON.stringify({id:m.id,type:'registered',payload:{'client-key':'voice-fixture-key'}}));
    } else if(m.uri.endsWith('getPointerInputSocket'))reply({returnValue:true,socketPath:'wss://10.0.2.2:3001/resources/pointer'});
    else if(m.uri.endsWith('registerRemoteKeyboard'))reply({returnValue:true,currentWidget:{focus:false}});
    else {
      calls.push(m);fs.writeFileSync('build/voice-command-events.json',JSON.stringify(calls,null,2));
      assert.ok(!m.uri.endsWith('system/turnOff'),'Screen off must never become TV power off');
      if(m.uri.endsWith('setVolume')&&m.payload.volume===31)reply({returnValue:false},'403 insufficient permissions');
      else if(m.uri.endsWith('setVolume')&&m.payload.volume===32){} // no reply; must not retry
      else if(m.uri.includes('tvpower/power/'))reply({returnValue:false},'404 no such service or method');
      else reply({returnValue:true});
    }
  });
});
server.listen(3001,'127.0.0.1',()=>console.log('Voice fixture ready on laptop loopback only.'));
