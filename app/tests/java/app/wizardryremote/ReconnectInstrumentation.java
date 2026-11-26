package app.wizardryremote;

import android.app.Instrumentation;
import static android.app.Activity.RESULT_OK;
import static android.app.Activity.RESULT_CANCELED;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Runs only on the isolated test emulator with its laptop TLS fixture. */
public final class ReconnectInstrumentation extends Instrumentation {
    private String pin;
    private boolean selectionOnly;
    private MainActivity activity;
    @Override public void onCreate(Bundle args) { super.onCreate(args); pin=args.getString("pin"); selectionOnly="true".equals(args.getString("selectionOnly")); start(); }
    private static Object field(Object object, String name) throws Exception {
        Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    private static void invoke(Object object, String name, Class<?>[] types, Object... args) throws Exception {
        Method m=object.getClass().getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(object,args);
    }
    private void check(boolean value, String message) { if(!value)throw new AssertionError(message); }
    private LgPointer pointer() throws Exception { return (LgPointer)field(activity,"pointer"); }
    private void main(Runnable task) { runOnMainSync(task); }
    private void ready(String label) throws Exception {
        long end=SystemClock.uptimeMillis()+60_000;
        while(SystemClock.uptimeMillis()<end){
            boolean[] value={false}; main(()->{try{value[0]=pointer().isReady();}catch(Exception e){throw new RuntimeException(e);}});
            if(value[0]){log(label);return;}Thread.sleep(100);
        }
        throw new AssertionError("Not ready: "+label);
    }
    private void log(String text) { Bundle b=new Bundle();b.putString("stream",text+"\n");sendStatus(0,b); }
    private void loss(boolean slowPhase) {
        main(()->{try{
            LgPointer p=pointer();
            if(slowPhase)((ReconnectWindow)field(p,"reconnect")).start(SystemClock.uptimeMillis()-121_000);
            invoke(p,"connectionLost",new Class<?>[]{int.class},(int)field(p,"generation"));
        }catch(Exception e){throw new RuntimeException(e);}});
    }
    private MainActivity open() {
        return (MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            check("app.wizardryremote".equals(getTargetContext().getPackageName()),"Unexpected target");
            check(pin!=null&&!pin.isEmpty(),"Fixture pin required");
            getTargetContext().getSharedPreferences("tv",0).edit().clear().commit();
            new TvStore(getTargetContext().getSharedPreferences("tv",0)).savePairing("10.0.2.2","Reconnect fixture","reconnect-fixture-key",pin);
            activity=open();ready("App open automatically connects the saved TV");
            if(selectionOnly){
                TvStore settings=new TvStore(getTargetContext().getSharedPreferences("tv",0));
                settings.shakeStrength("gentle");check(settings.shakeStrength().equals("gentle"),"Shake effort did not persist");
                settings.shakeStrength("invalid");check(settings.shakeStrength().equals("gentle"),"Invalid effort changed setting");
                main(()->activity.new RemoteBridge().select());Thread.sleep(500);
                main(()->{try{Field aiming=MainActivity.class.getDeclaredField("aiming");aiming.setAccessible(true);aiming.setBoolean(activity,true);
                    activity.new RemoteBridge().select();}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(500);
                main(()->{try{Field aiming=MainActivity.class.getDeclaredField("aiming");aiming.setAccessible(true);aiming.setBoolean(activity,false);
                    activity.new RemoteBridge().select();}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(500);
                main(()->{try{pointer().stop();Field aiming=MainActivity.class.getDeclaredField("aiming");aiming.setAccessible(true);aiming.setBoolean(activity,true);
                    activity.new RemoteBridge().select();}catch(Exception e){throw new RuntimeException(e);}});Thread.sleep(500);
                main(()->activity.finish());waitForIdleSync();
                result.putString("stream","PASS: native select exercised in normal, active air mouse and disconnected modes. Fixture must record exactly one type:click frame. Shake effort persisted.\n");
                finish(RESULT_OK,result);return;
            }
            loss(false);ready("Connection loss recovers through a real new TLS/control/pointer session");
            loss(true);Thread.sleep(3_500);
            boolean[] connected={true};main(()->{try{connected[0]=pointer().isReady();}catch(Exception e){throw new RuntimeException(e);}});
            check(!connected[0],"Slow phase retried too frequently");
            ready("Slow phase reconnects after its longer delay");
            loss(false);
            main(()->{try{
                ((Runnable)field(pointer(),"reconnectDeadline")).run();
                check(!pointer().isReady(),"Deadline left sockets ready");
                check(!((ReconnectWindow)field(pointer(),"reconnect")).active(),"Deadline left retries active");
                check(field(activity,"connectionMessage").toString().contains("5 minutes"),"Deadline not reported");
            }catch(Exception e){throw new RuntimeException(e);}});
            Thread.sleep(3_500);
            main(()->{try{check(!pointer().isReady(),"Stale retry ran after deadline");}catch(Exception e){throw new RuntimeException(e);}});
            log("Hard deadline cancels queued retries and reports failure (deadline callback advanced by test)");
            main(()->activity.finish());waitForIdleSync();activity=open();ready("Fresh app open starts a new bounded retry window");
            loss(false);
            main(()->{try{invoke(activity,"disconnect",new Class<?>[]{});}catch(Exception e){throw new RuntimeException(e);}});
            Thread.sleep(3_500);
            main(()->{try{
                check(!pointer().isReady(),"Manual disconnect reconnected");
                check(!((ReconnectWindow)field(pointer(),"reconnect")).active(),"Manual disconnect left deadline active");
            }catch(Exception e){throw new RuntimeException(e);}});
            log("Manual disconnect cancels retries");
            main(()->activity.finish());waitForIdleSync();activity=open();ready("Saved pairing survives disconnect and reopen");
            main(()->activity.finish());waitForIdleSync();Thread.sleep(3_500);
            main(()->{try{
                check(!pointer().isReady(),"Background left sockets open");
                check(!((ReconnectWindow)field(pointer(),"reconnect")).active(),"Background left retries active");
            }catch(Exception e){throw new RuntimeException(e);}});
            log("Leaving the app stops sockets and retries");
            result.putString("stream","PASS: native reconnect lifecycle, both retry phases, hard deadline and cancellation.\n");finish(RESULT_OK,result);
        }catch(Throwable e){result.putString("stream",e.toString()+"\n");finish(RESULT_CANCELED,result);}
    }
}
