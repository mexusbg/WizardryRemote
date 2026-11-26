package app.wizardryremote;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One tap, one utterance; model and audio stay on the phone. */
final class OfflineVoice {
    interface Listener {
        void status(boolean active, String message);
        void result(String text, double confidence);
    }
    private final Context context;
    private final Handler main;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;
    private boolean active, closed;
    // Native resources are confined to worker, including cleanup after cancellation.
    private Model model;
    private Recognizer recognizer;
    private SpeechService service;

    OfflineVoice(Context context, Handler main, Listener listener) {
        this.context = context.getApplicationContext(); this.main = main; this.listener = listener;
    }
    boolean active() { return active; }

    @SuppressLint("MissingPermission") // Activity requests RECORD_AUDIO before start().
    void start() {
        if (closed) return;
        if (active) { stop(false); return; }
        active = true;
        int token = ++generation;
        listener.status(true, "Preparing offline voice…");
        worker.execute(() -> {
            try {
                if (token != generation) return;
                if (model == null) model = new Model(StorageService.sync(context, "model-en-us", "voice"));
                if (token != generation) return;
                // Include unknown words so unrelated speech can be rejected rather
                // than being forced into the closest permitted command.
                recognizer = new Recognizer(model, 16000, grammar());
                recognizer.setWords(true);
                service = new SpeechService(recognizer, 16000);
                if (token != generation) { releaseAudio(); return; }
                if (!service.startListening(new RecognitionListener() {
                    public void onPartialResult(String json) { }
                    public void onResult(String json) { accept(token, json, false); }
                    public void onFinalResult(String json) { accept(token, json, true); }
                    public void onError(Exception error) { fail(token, "Microphone unavailable. Try again."); }
                    public void onTimeout() { fail(token, "No command heard. Tap the microphone to retry."); }
                }, 12000)) throw new IllegalStateException("Microphone did not start");
                main.post(() -> { if (token == generation) listener.status(true, "Listening offline… Tap mic to cancel."); });
            } catch (Exception | LinkageError error) {
                releaseAudio();
                fail(token, "Offline voice could not start. Check microphone permission and free storage.");
            }
        });
    }

    static String grammar() {
                JSONArray phrases = new JSONArray().put("volume up").put("volume down")
                        .put("turn volume up").put("turn volume down").put("set volume to")
                        .put("change channel to").put("switch to channel").put("channel")
                        .put("turn screen off").put("turn off the screen").put("screen off")
                        .put("turn screen on").put("turn on the screen").put("screen on")
                        .put("turn display off").put("turn display on").put("please").put("percent")
                        .put("zero oh one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty thirty forty fifty sixty seventy eighty ninety hundred thousand and")
                        .put("[unk]");
                for (String phrase : VoiceCommand.extraPhrases()) phrases.put(phrase);
                return phrases.toString();
    }

    private void accept(int token, String json, boolean last) {
        if (token != generation || !active) return;
        try {
            JSONObject hypothesis = new JSONObject(json);
            String text = hypothesis.optString("text").trim();
            if (text.isEmpty() && !last) return;
            JSONArray words = hypothesis.optJSONArray("result");
            double confidence = 0;
            if (words != null && words.length() > 0) {
                for (int i = 0; i < words.length(); i++) confidence += words.getJSONObject(i).optDouble("conf", 0);
                confidence /= words.length();
            }
            stop(false);
            listener.result(text, confidence);
        } catch (Exception error) { fail(token, "Could not understand the command. Try again."); }
    }

    private void fail(int token, String message) {
        main.post(() -> {
            if (token != generation) return;
            stop(false);
            listener.status(false, message);
        });
    }

    void stop(boolean releaseModel) {
        if (closed) return;
        generation++;
        boolean wasActive = active;
        active = false;
        worker.execute(() -> {
            releaseAudio();
            if (releaseModel && model != null) { model.close(); model = null; }
        });
        if (wasActive) listener.status(false, "Offline voice stopped.");
    }

    private void releaseAudio() {
        if (service != null) { service.cancel(); service.shutdown(); service = null; }
        if (recognizer != null) { recognizer.close(); recognizer = null; }
    }

    void close() { if (!closed) { stop(true); closed = true; worker.shutdown(); } }
}
