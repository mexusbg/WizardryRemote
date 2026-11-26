package app.wizardryremote;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.net.URL;

/** Local TLS fixture only. Never run on the user's phone or a real TV. */
public final class ButtonInstrumentation extends Instrumentation {
    private String pin;
    private boolean runKeyboard;
    private MainActivity activity;
    private MainActivity.RemoteBridge bridge;
    @Override public void onCreate(Bundle args) { super.onCreate(args); pin=args.getString("pin"); runKeyboard="true".equals(args.getString("keyboard")); start(); }
    private static Object field(Object object,String name) throws Exception { Field f=object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object); }
    private static void set(Object object,String name,Object value) throws Exception { Field f=object.getClass().getDeclaredField(name); f.setAccessible(true); f.set(object,value); }
    private void check(boolean v,String why) { if(!v)throw new AssertionError(why); }
    private void main(Runnable action) { runOnMainSync(action); }
    private void ready() throws Exception {
        long until=SystemClock.uptimeMillis()+60_000;
        while(SystemClock.uptimeMillis()<until) {
            boolean[] value={false}; main(()->{try{value[0]=((LgPointer)field(activity,"pointer")).isReady();}catch(Exception e){throw new RuntimeException(e);}});
            if(value[0]){
                main(()->{try{check((boolean)field(activity,"foreground"),"Fixture Activity is not foreground");}catch(Exception e){throw new RuntimeException(e);}});
                return;
            } Thread.sleep(100);
        }
        throw new AssertionError("Mock did not connect");
    }
    private void phase(String name) throws Exception {
        Thread.sleep(400);
        Bundle progress=new Bundle();progress.putString("stream","Phase: "+name+"\n");sendStatus(0,progress);
        var tls=javax.net.ssl.SSLContext.getInstance("TLS");
        tls.init(null,new javax.net.ssl.TrustManager[]{new javax.net.ssl.X509TrustManager(){
            public java.security.cert.X509Certificate[] getAcceptedIssuers(){return new java.security.cert.X509Certificate[0];}
            public void checkClientTrusted(java.security.cert.X509Certificate[] chain,String auth) throws java.security.cert.CertificateException {throw new java.security.cert.CertificateException("No clients");}
            public void checkServerTrusted(java.security.cert.X509Certificate[] chain,String auth) throws java.security.cert.CertificateException {
                try {String actual=android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()),android.util.Base64.NO_WRAP);
                    if(!pin.equals(actual))throw new java.security.cert.CertificateException("Fixture certificate mismatch");
                }catch(java.security.NoSuchAlgorithmException e){throw new java.security.cert.CertificateException(e);}
            }
        }},null);
        var connection=(javax.net.ssl.HttpsURLConnection)new URL("https://10.0.2.2:3001/?phase="+name).openConnection();
        connection.setSSLSocketFactory(tls.getSocketFactory());connection.setHostnameVerifier((host,session)->host.equals("10.0.2.2"));
        connection.setRequestProperty("Connection","close");
        connection.setConnectTimeout(5000);connection.setReadTimeout(5000);
        try(var in=connection.getInputStream()){in.readAllBytes();}finally{connection.disconnect();}
    }
    private void released() { main(()->{try{check(field(activity,"wifiHeld")==null && field(activity,"wifiRepeat")==null,"Hold was not cancelled");}catch(Exception e){throw new RuntimeException(e);}}); }
    private void settled() throws Exception {
        long until=SystemClock.uptimeMillis()+5000;
        while(SystemClock.uptimeMillis()<until){
            boolean[] busy={true};main(()->{try{busy[0]=field(field(activity,"pointer"),"pendingCommand")!=null;}catch(Exception e){throw new RuntimeException(e);}});
            if(!busy[0])return;Thread.sleep(100);
        }
        throw new AssertionError("Command not acknowledged");
    }
    private void timeoutCommand() {
        main(()->{try{Object pointer=field(activity,"pointer");check(field(pointer,"pendingCommand")!=null,"Expected pending launch");((Runnable)field(pointer,"commandTimer")).run();check(field(pointer,"pendingCommand")==null,"Timeout did not clear launch");}catch(Exception e){throw new RuntimeException(e);}});
    }
    private String evaluate(String script) throws Exception {
        java.util.concurrent.CountDownLatch complete=new java.util.concurrent.CountDownLatch(1);
        String[] result={null};
        main(()->{try{((android.webkit.WebView)field(activity,"web")).evaluateJavascript(script,value->{result[0]=value;complete.countDown();});}catch(Exception e){throw new RuntimeException(e);}});
        check(complete.await(15,java.util.concurrent.TimeUnit.SECONDS),"WebView did not answer");return result[0];
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            check(android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.MODEL.contains("sdk"),"Emulator required");
            check(pin!=null&&!pin.isBlank(),"Fixture pin required");
            getTargetContext().getSharedPreferences("tv",0).edit().clear().commit();
            TvStore store=new TvStore(getTargetContext().getSharedPreferences("tv",0));
            store.savePairing("10.0.2.2","Button fixture","reconnect-fixture-key",pin);
            activity=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            bridge=activity.new RemoteBridge(); ready();
            main(()->{try{check(!((LgIr)field(activity,"infrared")).hasEmitter(),"Fixture must have no IR");}catch(Exception e){throw new RuntimeException(e);}});
            check(store.buttonMode(false).equals("wifi"),"No-IR default must be Wi-Fi");
            check(store.aimIdleSeconds()==8,"Existing idle default changed");
            main(()->bridge.aimIdleSeconds(2));Thread.sleep(150);check(store.aimIdleSeconds()==2,"Idle timeout not saved");
            main(()->bridge.aimIdleSeconds(0));Thread.sleep(150);check(store.aimIdleSeconds()==2,"Invalid idle timeout saved");
            main(()->{try{set(activity,"aiming",true);set(activity,"lastAimMotion",SystemClock.uptimeMillis()-2500);bridge.aimIdleSeconds(2);}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(150);
            main(()->{try{check(!(boolean)field(activity,"aiming"),"Shortened idle timeout did not stop aiming");}catch(Exception e){throw new RuntimeException(e);}});
            main(()->bridge.aimIdleSeconds(8));Thread.sleep(150);
            if(runKeyboard){
            phase("keyboard");
            check("true".equals(evaluate("(()=>{document.getElementById('next-page').click();document.getElementById('focus-keyboard').click();let draft=document.getElementById('tv-text');draft.value='Native Enter sends once';draft.focus();return draft.tagName==='INPUT'&&draft.enterKeyHint==='send';})()")),"Native composer is not single-line Send");
            Thread.sleep(500);
            check("true".equals(evaluate("document.activeElement===document.getElementById('tv-text')")),"Native draft did not receive focus");
            main(()->{try{
                android.view.inputmethod.EditorInfo info=new android.view.inputmethod.EditorInfo();
                android.view.inputmethod.InputConnection input=((android.webkit.WebView)field(activity,"web")).onCreateInputConnection(info);
                check(input!=null,"WebView has no input connection");
                check((info.imeOptions&android.view.inputmethod.EditorInfo.IME_MASK_ACTION)==android.view.inputmethod.EditorInfo.IME_ACTION_SEND,"Keyboard did not offer Send");
                check((info.inputType&android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE)==0,"Native editor is multiline");
                check(input.performEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEND),"IME Send not handled");
            }catch(Exception e){throw new RuntimeException(e);}});
            long textDeadline=SystemClock.uptimeMillis()+5000;
            while(SystemClock.uptimeMillis()<textDeadline&&!"true".equals(evaluate("document.getElementById('tv-text').value===''")))Thread.sleep(100);
            check("true".equals(evaluate("document.getElementById('tv-text').value===''")),"Native IME Send did not send and clear acknowledged draft");
            evaluate("document.getElementById('focus-keyboard').click();document.querySelector('#pointer-panel [data-close-panel]').click()");
                main(()->activity.finish());waitForIdleSync();phase("keyboard-done");
                result.putString("stream","PASS: native single-line input connection and IME Send. Validate keyboard wire frame separately.\n");
                finish(android.app.Activity.RESULT_OK,result);return;
            }
            phase("buttons");
            String[] keys={"power","0","1","2","3","4","5","6","7","8","9","dash","list","more","ad","volume-up","volume-down","mute","channel-up","channel-down","home","settings","up","down","left","right","back","red","green","yellow","blue","play","pause","stb","IN_STOP"};
            for(String key:keys){main(()->bridge.tap(key));Thread.sleep(60);}
            main(()->bridge.select());Thread.sleep(100);
            for(String shortcut:new String[]{"netflix","prime","movies","guide","input"}){
                main(()->bridge.tap(shortcut));Thread.sleep(150);settled();
            }
            for(String test:new String[]{"input-legacy","input-rejected","input-permission","input-unknown"}){
                phase(test);main(()->bridge.tap("input"));Thread.sleep(150);settled();
            }
            phase("input-timeout");main(()->bridge.tap("input"));Thread.sleep(150);timeoutCommand();
            phase("voice-menu");
            for(String phrase:new String[]{"guide","inputs"}){
                main(()->{try{((LgPointer)field(activity,"pointer")).voiceCommand(VoiceCommand.parse(phrase));}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(150);settled();
            }
            phase("app-refused");main(()->bridge.tap("netflix"));Thread.sleep(700);
            main(()->{try{check(field(field(activity,"pointer"),"pendingCommand")==null,"Refused app remains pending");}catch(Exception e){throw new RuntimeException(e);}});
            phase("app-timeout");main(()->bridge.tap("prime"));Thread.sleep(300);
            timeoutCommand();
            phase("aim-click");
            main(()->{try{check(field(field(activity,"pointer"),"pendingCommand")==null,"App launch still pending");}catch(Exception e){throw new RuntimeException(e);}});
            main(()->{try{set(activity,"aiming",true);bridge.select();}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(200);
            main(()->{try{set(activity,"aiming",false);}catch(Exception e){throw new RuntimeException(e);}});
            phase("repeat");main(()->bridge.hold("volume-up"));Thread.sleep(650);main(()->bridge.release());Thread.sleep(300);released();
            phase("digit");main(()->bridge.hold("0"));Thread.sleep(700);main(()->bridge.release());released();
            phase("mode-cancel");main(()->bridge.hold("volume-down"));Thread.sleep(100);main(()->bridge.buttonMode("ir"));Thread.sleep(500);released();
            check(store.buttonMode(false).equals("ir"),"Saved IR preference");
            main(()->bridge.buttonMode("invalid"));Thread.sleep(100);check(store.buttonMode(false).equals("ir"),"Invalid mode changed preference");
            phase("ir-no-emitter");main(()->bridge.tap("mute"));Thread.sleep(150);main(()->bridge.buttonMode("wifi"));Thread.sleep(100);
            phase("deadline");main(()->bridge.hold("right"));Thread.sleep(100);
            main(()->{try{set(activity,"wifiHoldUntil",SystemClock.uptimeMillis()-1);((Runnable)field(activity,"wifiRepeat")).run();}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(400);released();
            phase("disconnect-cancel");main(()->bridge.hold("channel-up"));Thread.sleep(100);main(()->bridge.disconnect());Thread.sleep(500);released();
            phase("offline");main(()->{bridge.tap("mute");bridge.select();});Thread.sleep(300);
            main(()->bridge.connect("10.0.2.2","Button fixture"));ready();
            phase("background-cancel");main(()->bridge.hold("left"));Thread.sleep(100);main(()->activity.finish());waitForIdleSync();Thread.sleep(500);released();
            phase("done");
            result.putString("stream","PASS: native no-IR default, all consumer key sends, Rakuten launch, air click, held repeat, digit one-shot, mode/deadline/disconnect/background cancellation. Validate fixture frames separately.\n");
            finish(android.app.Activity.RESULT_OK,result);
        }catch(Throwable error){if(activity!=null)main(()->activity.finish());result.putString("stream",error.toString()+"\n");finish(android.app.Activity.RESULT_CANCELED,result);}
    }
}
