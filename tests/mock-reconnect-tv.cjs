// Loopback-only fixture; never connects to a physical TV.
const fs=require('node:fs');
const https=require('node:https');
const crypto=require('node:crypto');
const {WebSocketServer}=require('ws');
let currentPhase;
const server=https.createServer({pfx:fs.readFileSync('build/mock-tv.p12'),passphrase:'mock-test-only'},(request,response)=>{
 const phase=new URL(request.url,'https://localhost').searchParams.get('phase');
 if(phase){currentPhase=phase;record({kind:'phase',name:phase});}
 response.end('ok');
});
const sockets=new WebSocketServer({server});
const events=[];
function record(event){events.push({at:Date.now(),...event});fs.writeFileSync('build/reconnect-fixture-events.json',JSON.stringify(events,null,2));}
sockets.on('connection',(socket,request)=>{
 const pointer=request.url.startsWith('/resources/');record({kind:pointer?'pointer':'control'});
 socket.on('message',data=>{
  if(pointer){record({kind:'pointer-message',text:data.toString()});return;}
  const m=JSON.parse(data);
  const response=payload=>socket.send(JSON.stringify({id:m.id,type:'response',payload}));
  if(m.type==='register'){
   if(m.payload['client-key']!=='reconnect-fixture-key')throw Error('Saved pairing was not reused');
   socket.send(JSON.stringify({id:m.id,type:'registered',payload:{'client-key':'reconnect-fixture-key'}}));
  }else if(m.uri.endsWith('getPointerInputSocket'))response({returnValue:true,socketPath:'wss://10.0.2.2:3001/resources/pointer'});
  else if(m.uri.endsWith('registerRemoteKeyboard'))response({returnValue:true,currentWidget:{focus:false}});
  else if(m.uri==='ssap://system.launcher/launch'){
   record({kind:'app-launch',uri:m.uri,payload:m.payload});
   const failure=error=>socket.send(JSON.stringify({id:m.id,type:'error',error,payload:{returnValue:false}}));
   if(currentPhase==='app-refused'||currentPhase==='input-permission')failure('403 insufficient permissions');
   else if(currentPhase==='input-legacy'&&m.payload.id==='com.webos.app.inputpicker'||currentPhase==='input-rejected')failure('500 Application not found');
   else if(currentPhase==='input-unknown')socket.send(JSON.stringify({id:m.id,type:'response',payload:null}));
   else if(!['app-timeout','input-timeout'].includes(currentPhase))response({returnValue:true});
  }
  else if(m.uri==='ssap://com.webos.service.ime/insertText'){record({kind:'text-insert',payload:m.payload});response({returnValue:true});}
 });
 socket.on('close',()=>record({kind:pointer?'pointer-close':'control-close'}));
});
server.listen(3001,'127.0.0.1',()=>{
 const request=https.get({hostname:'127.0.0.1',port:3001,rejectUnauthorized:false},()=>{});
 request.on('socket',socket=>socket.once('secureConnect',()=>{
  fs.writeFileSync('build/reconnect-fixture-pin.txt',crypto.createHash('sha256').update(socket.getPeerCertificate().raw).digest('base64'));
  request.destroy();console.log('Reconnect fixture ready on loopback.');
 }));
 request.on('error',()=>{});
});
