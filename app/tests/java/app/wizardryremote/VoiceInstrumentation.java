package app.wizardryremote;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.StorageService;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Isolated emulator tests, synthetic speech and a laptop mock only. */
public final class VoiceInstrumentation extends Instrumentation {
    private final LinkedBlockingQueue<String> replies = new LinkedBlockingQueue<>();
    private LgPointer pointer;
    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }
    private void log(String message) { Bundle b = new Bundle(); b.putString("stream", message + "\n"); sendStatus(0, b); }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            modelTest();
            transportTest();
            result.putString("stream", "PASS: native Vosk recognition and mock-TV voice transport.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + error + "\n");
            finish(Activity.RESULT_CANCELED, result);
        } finally {
            if (pointer != null) runOnMainSync(() -> pointer.stop());
        }
    }

    private void modelTest() throws Exception {
        String[] phrases = {"volume up", "volume down", "set volume to thirty", "change channel to ninety five", "turn screen off", "turn screen on",
                "netflix", "prime video", "live tv", "tv", "inputs", "h d m i one", "home", "pause"};
        try (Model model = new Model(StorageService.sync(getTargetContext(), "model-en-us", "voice"))) {
            for (int i = 0; i <= phrases.length; i++) {
                try (Recognizer recognizer = new Recognizer(model, 16000, OfflineVoice.grammar());
                     InputStream audio = getContext().getAssets().open("voice-" + i + ".wav")) {
                    recognizer.setWords(true);
                    byte[] header = new byte[44];
                    check(audio.read(header) == 44, "WAV header missing");
                    byte[] buffer = new byte[4096];
                    String recognized = "";
                    int n;
                    while ((n = audio.read(buffer)) >= 0) {
                        if (recognizer.acceptWaveForm(buffer, n)) {
                            String text = new JSONObject(recognizer.getResult()).optString("text");
                            if (!text.isEmpty()) recognized = text;
                        }
                    }
                    String finalText = new JSONObject(recognizer.getFinalResult()).optString("text");
                    if (!finalText.isEmpty()) recognized = finalText;
                    VoiceCommand actual = VoiceCommand.parse(recognized);
                    if (i < phrases.length) {
                        VoiceCommand expected = VoiceCommand.parse(phrases[i]);
                        check(actual != null && actual.action == expected.action && actual.value == expected.value && actual.target.equals(expected.target),
                                "Wrong native recognition: " + phrases[i] + " -> " + recognized);
                    } else check(actual == null, "Unrelated synthetic speech became a command: " + recognized);
                    log("Native model: " + recognized);
                }
            }
        }
    }

    private void transportTest() throws Exception {
        LgIr offlineIr = new LgIr(null, () -> { });
        try {
            for (String phrase : new String[]{"volume up", "channel 95", "netflix", "prime", "tv", "hdmi one", "pause", "subtitles", "turn tv on", "turn tv off", "press one"})
                check(offlineIr.supports(VoiceCommand.parse(phrase).irKeys()), "IR mapping missing: " + phrase);
        } finally { offlineIr.close(); }
        CountDownLatch connected = new CountDownLatch(1);
        runOnMainSync(() -> {
            TvStore store = new TvStore(getTargetContext().getSharedPreferences("voice-test", 0));
            pointer = new LgPointer(new Handler(Looper.getMainLooper()), store, new LgPointer.Listener() {
                public void update(String state, String message) { if (state.equals("ready")) connected.countDown(); }
                public void textResult(String id, boolean success, String message) { }
                public void textFocus(boolean focused) { }
                public void commandResult(boolean success, String message) { replies.add(success + ":" + message); }
            });
            pointer.connect("10.0.2.2", "Offline voice fixture");
        });
        check(connected.await(20, TimeUnit.SECONDS), "Mock TV connection failed");
        for (String phrase : new String[]{"volume up", "volume down", "set volume to thirty", "change channel to ninety five", "turn screen off", "turn screen on",
                "netflix", "prime", "tv", "hdmi two", "unmute", "inputs", "home", "guide", "pause", "mute", "press one"}) {
            runOnMainSync(() -> pointer.voiceCommand(VoiceCommand.parse(phrase)));
            String reply = replies.poll(10, TimeUnit.SECONDS);
            check(reply != null && reply.startsWith("true:"), "Command/fallback failed: " + phrase + " " + reply);
            log("Mock TV: " + phrase);
        }
        runOnMainSync(() -> pointer.voiceCommand(VoiceCommand.parse("volume thirty one")));
        String denied = replies.poll(10, TimeUnit.SECONDS);
        check(denied != null && denied.startsWith("false:"), "Denied command was reported successful");
        runOnMainSync(() -> pointer.voiceCommand(VoiceCommand.parse("volume thirty two")));
        String timedOut = replies.poll(10, TimeUnit.SECONDS);
        check(timedOut != null && timedOut.contains("timed out"), "Timeout wasn't reported");
        runOnMainSync(() -> pointer.stop());
    }
}
