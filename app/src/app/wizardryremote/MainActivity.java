package app.wizardryremote;

import android.app.Activity;
import android.Manifest;
import android.content.pm.PackageManager;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.ConsumerIrManager;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.RoundedCorner;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.speech.RecognizerIntent;

import org.json.JSONObject;
import org.json.JSONException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.ArrayList;

public final class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + HOST + "/index.html";
    private static final int BACKDROP = Color.rgb(16, 17, 19);
    private static final Map<String, String> ASSETS = Map.of(
            "/index.html", "text/html", "/remote.css", "text/css", "/remote.js", "text/javascript",
            "/network.css", "text/css", "/network.js", "text/javascript",
            "/pointer.css", "text/css", "/dm-sans.ttf", "font/ttf",
            "/netflix.svg", "image/svg+xml", "/prime-video.svg", "image/svg+xml",
            "/rakuten-tv.svg", "image/svg+xml");

    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private LgIr infrared;
    private volatile String irStatus;
    private boolean foreground;
    private TvStore televisions;
    private LgPointer pointer;
    private GyroPointer gyro;
    private ShakeToAim shake;
    private boolean shakeContext = true;
    private long lastAimMotion;
    private final Runnable idleAim = this::checkAimIdle;
    private TvDiscovery discovery;
    private volatile String networkSnapshot = "{}";
    private String connectionState = "idle";
    private String connectionMessage = "Connect a TV in Settings.";
    private boolean aiming;
    private String wifiHeld;
    private long wifiHoldUntil;
    private Runnable wifiRepeat;
    private boolean sessionWanted;
    private boolean autoConnectSuppressed;
    private boolean dictating;
    private OfflineVoice offlineVoice;
    private String voiceTarget;
    private boolean pendingVoicePermission;
    private static final int VOICE_PERMISSION = 101;
    private String requestedIp = "";
    private String requestedName = "";
    private static final int DICTATE_REQUEST = 100;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        infrared = new LgIr(getSystemService(ConsumerIrManager.class), () -> main.post(() -> {
            irStatus = infrared.status();
            js("setIrStatus", JSONObject.quote(irStatus));
            js("tell", JSONObject.quote("IR ready".equals(irStatus) ? "IR transmission failed." : irStatus));
        }));
        irStatus = infrared.status();
        televisions = new TvStore(getSharedPreferences("tv", MODE_PRIVATE));
        pointer = new LgPointer(main, televisions, new LgPointer.Listener() {
            @Override public void update(String state, String message) {
                connectionState = state;
                connectionMessage = message;
                if (!"ready".equals(state)) { stopWifiHold(); stopAiming(); }
                updateShake();
                if ("error".equals(state)) sessionWanted = false;
                publishState();
                if ("ready".equals(state) && pendingVoicePermission && foreground
                        && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    pendingVoicePermission = false;
                    microphone();
                }
            }

            @Override public void textResult(String id, boolean success, String message) {
                js("textResult", JSONObject.quote(id) + "," + success + "," + JSONObject.quote(message));
            }

            @Override public void textFocus(boolean focused) {
                js("textFocus", String.valueOf(focused));
            }
            @Override public void commandResult(boolean success, String message) {
                js("voiceStatus", "false," + JSONObject.quote(message));
            }
        });
        offlineVoice = new OfflineVoice(this, main, new OfflineVoice.Listener() {
            @Override public void status(boolean active, String message) {
                updateShake();
                js("voiceStatus", active + "," + JSONObject.quote(message));
            }
            @Override public void result(String text, double confidence) {
                if (!foreground || !"offline".equals(televisions.micMode())) return;
                VoiceCommand command = VoiceCommand.parse(text);
                if (command == null || confidence < .65) {
                    js("voiceStatus", "false," + JSONObject.quote("Command not understood. Try again."));
                } else if (!televisions.selected().equals(voiceTarget)) {
                    js("voiceStatus", "false," + JSONObject.quote("The selected TV changed. Please repeat the command."));
                } else {
                    js("voiceStatus", "false," + JSONObject.quote("Heard: " + text + ". Sending…"));
                    executeVoiceCommand(command);
                }
            }
        });
        gyro = new GyroPointer(getSystemService(SensorManager.class), pointer,
                () -> lastAimMotion = SystemClock.uptimeMillis());
        shake = new ShakeToAim(getSystemService(SensorManager.class), () -> {
            if (canShake()) {
                startAiming();
                publishState();
                if (aiming) js("tell", JSONObject.quote("Air mouse on. Hold still to pause."));
            }
        });
        discovery = new TvDiscovery(this, main, (searching, results, message) ->
                js("discovery", searching + "," + results + "," + JSONObject.quote(message)));
        gyro.sensitivity(televisions.sensitivity("gyro-speed"));

        WebView view = new WebView(this);
        web = view;
        view.setBackgroundColor(BACKDROP);
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setAllowFileAccess(false);
        view.getSettings().setAllowContentAccess(false);
        // The page applies Android's text preference through its responsive styles.
        view.getSettings().setTextZoom(100);
        view.addJavascriptInterface(new RemoteBridge(), "Wizardry");
        view.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                if (HOME.equals(url)) publishState();
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String path = request.getUrl().getEncodedPath();
                String mime = ASSETS.getOrDefault(path == null ? "" : path, "");
                if ("https".equals(request.getUrl().getScheme()) && HOST.equals(request.getUrl().getHost())
                        && !mime.isEmpty()) {
                    try {
                        return new WebResourceResponse(mime, "UTF-8", getAssets().open(path.substring(1)));
                    } catch (IOException ignored) {
                        // Use the same local failure response as any other blocked request.
                    }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", Map.of(),
                        new ByteArrayInputStream(new byte[0]));
            }
        });
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController bars = getWindow().getInsetsController();
        if (bars != null) {
            int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            bars.setSystemBarsAppearance(0, lightBars);
        }
        getWindow().setNavigationBarContrastEnforced(false);
        FrameLayout container = new FrameLayout(this);
        container.setBackgroundColor(BACKDROP);
        container.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        container.setOnApplyWindowInsetsListener((target, insets) -> {
            android.graphics.Insets safe = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            int edge = (int) Math.ceil(8 * getResources().getDisplayMetrics().density);
            if (Build.VERSION.SDK_INT >= 31) {
                for (int position : new int[]{RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                        RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT}) {
                    RoundedCorner corner = insets.getRoundedCorner(position);
                    // A rectangular viewport stays inside the corner circle at its 45-degree point.
                    if (corner != null) edge = Math.max(edge, (int) Math.ceil(corner.getRadius() * (1 - 1 / Math.sqrt(2))) + 2);
                }
            }
            target.setPadding(safe.left + edge, safe.top + edge, safe.right + edge, safe.bottom + edge);
            return WindowInsets.CONSUMED;
        });
        setContentView(container);
        container.requestApplyInsets();
        view.loadUrl(HOME);
        publishState();
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        infrared.setEnabled(true);
        js("setIrStatus", JSONObject.quote(irStatus));
        String selected = televisions.selected();
        if (!autoConnectSuppressed && televisions.contains(selected)
                && !televisions.field(selected, "key").isEmpty()) {
            requestedIp = selected;
            requestedName = televisions.field(selected, "name");
            sessionWanted = true;
            pointer.connect(requestedIp, requestedName);
        } else if (sessionWanted && televisions.contains(requestedIp)) {
            pointer.connect(requestedIp, requestedName);
        }
        updateShake();
        publishState();
        if (pendingVoicePermission
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pendingVoicePermission = false;
            microphone();
        }
    }

    @Override protected void onPause() {
        foreground = false;
        offlineVoice.stop(true);
        infrared.setEnabled(false);
        stopWifiHold();
        pointer.stop();
        discovery.stop();
        js("searchStopped", "");
        stopAiming();
        connectionState = "idle";
        connectionMessage = autoConnectSuppressed ? "Disconnected." : "Connection paused while the app is in the background.";
        publishState();
        super.onPause();
    }

    @Override protected void onDestroy() {
        offlineVoice.close();
        infrared.close();
        pointer.stop();
        gyro.stop();
        shake.stop();
        main.removeCallbacks(idleAim);
        discovery.close();
        web.removeJavascriptInterface("Wizardry");
        ((FrameLayout) web.getParent()).removeView(web);
        web.destroy();
        web = null;
        super.onDestroy();
    }

    private void js(String method, String arguments) {
        if (web != null) web.evaluateJavascript("window.remoteUi&&window.remoteUi." + method + "?window.remoteUi." + method
                + "(" + arguments + "):null", null);
    }

    // API 33+ uses the native dispatcher registered in onCreate. This handles API 30–32.
    @SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() {
        if (Build.VERSION.SDK_INT < 33) back();
    }

    private void back() {
        web.evaluateJavascript("window.remoteUi?window.remoteUi.closePanel():false", result -> {
            if (!"true".equals(result)) finish();
        });
    }

    private void stopAiming() {
        if (gyro != null) gyro.stop();
        aiming = false;
        main.removeCallbacks(idleAim);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateShake();
    }

    private boolean canShake() {
        return foreground && shakeContext && televisions != null && televisions.shakeEnabled()
                && (offlineVoice == null || !offlineVoice.active())
                && gyro != null && gyro.available() && pointer != null && pointer.isReady();
    }

    private void updateShake() {
        if (shake == null) return;
        shake.strength(televisions.shakeStrength());
        if (!aiming && canShake()) shake.start();
        else shake.stop();
    }

    private void startAiming() {
        stopAiming();
        if (foreground && pointer.isReady()) {
            aiming = gyro.start();
            if (aiming) {
                lastAimMotion = SystemClock.uptimeMillis();
                getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                main.postDelayed(idleAim, televisions.aimIdleSeconds() * 1000L);
            } else js("tell", JSONObject.quote("The motion sensor could not start. Try Touchpad."));
        }
        updateShake();
    }

    private void checkAimIdle() {
        if (!aiming) return;
        main.removeCallbacks(idleAim);
        long remaining = televisions.aimIdleSeconds() * 1000L - (SystemClock.uptimeMillis() - lastAimMotion);
        if (remaining > 0) main.postDelayed(idleAim, remaining);
        else {
            stopAiming();
            publishState();
            js("tell", JSONObject.quote("Air mouse paused after inactivity."));
        }
    }

    private void publishState() {
        if (televisions == null || gyro == null) return;
        try {
            networkSnapshot = new JSONObject().put("televisions", televisions.publicProfiles())
                    .put("textScale", android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14, getResources().getDisplayMetrics())
                            / android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 14, getResources().getDisplayMetrics()))
                    .put("selected", televisions.selected()).put("state", connectionState)
                    .put("message", connectionMessage).put("aiming", aiming).put("hasGyro", gyro.available())
                    .put("hasIr", infrared.hasEmitter()).put("buttonMode", televisions.buttonMode(infrared.hasEmitter()))
                    .put("shakeEnabled", televisions.shakeEnabled())
                    .put("shakeStrength", televisions.shakeStrength())
                    .put("aimIdleSeconds", televisions.aimIdleSeconds())
                    .put("hasShake", shake != null && shake.available() && gyro.available())
                    .put("shakeWatching", shake != null && shake.isActive())
                    .put("micMode", televisions.micMode())
                    .put("touchSpeed", televisions.sensitivity("touch-speed"))
                    .put("gyroSpeed", televisions.sensitivity("gyro-speed"))
                    .put("wheelSpeed", televisions.sensitivity("wheel-speed")).toString();
            js("networkState", networkSnapshot);
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    private void stopWifiHold() {
        wifiHeld = null;
        if (wifiRepeat != null) main.removeCallbacks(wifiRepeat);
        wifiRepeat = null;
    }

    private void remoteKey(String key, boolean hold) {
        if (!foreground) return;
        stopWifiHold();
        infrared.release();
        boolean hasIr = infrared.hasEmitter();
        RemoteButtons.Transport transport = RemoteButtons.transport(televisions.buttonMode(hasIr), hasIr, pointer.isReady(), key);
        if (transport == RemoteButtons.Transport.IR) {
            infrared.command(key, hold);
            if ("stb".equals(key)) js("tell", JSONObject.quote("STB power uses IR and LG Universal Remote setup."));
        } else if (transport == RemoteButtons.Transport.WIFI) {
            if (!pointer.remoteKey(key)) { js("tell", JSONObject.quote("Could not send the Wi-Fi command. Check the TV before trying again.")); return; }
            if (hold && (RemoteButtons.repeatable(key) || RemoteButtons.digit(key))) {
                wifiHeld = key;
                wifiHoldUntil = SystemClock.uptimeMillis() + 8000;
                wifiRepeat = new Runnable() {
                    @Override public void run() {
                        if (!foreground || wifiHeld == null || !pointer.isReady()
                                || SystemClock.uptimeMillis() >= wifiHoldUntil
                                || !"wifi".equals(televisions.buttonMode(infrared.hasEmitter()))) { stopWifiHold(); return; }
                        if (RemoteButtons.digit(wifiHeld)) {
                            js("tell", JSONObject.quote("Quick Access holds need IR mode. Wi-Fi sends one digit."));
                            stopWifiHold();
                        } else if (pointer.remoteKey(wifiHeld)) main.postDelayed(this, 110);
                        else stopWifiHold();
                    }
                };
                main.postDelayed(wifiRepeat, RemoteButtons.digit(key) ? 530 : 350);
            }
        } else {
            js("tell", JSONObject.quote(pointer.isReady()
                    ? "This button has no Wi-Fi mapping and this phone has no IR blaster."
                    : "Connect to a TV in Settings to use Wi-Fi buttons."));
        }
    }

    private void disconnect() {
        pendingVoicePermission = false;
        offlineVoice.stop(false);
        sessionWanted = false;
        stopWifiHold();
        autoConnectSuppressed = true;
        pointer.stop();
        stopAiming();
        connectionState = "idle";
        connectionMessage = "Disconnected.";
        publishState();
    }

    private void dictate() {
        if (!foreground || dictating) return;
        stopAiming();
        publishState();
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak the text to send to your TV")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            dictating = true;
            startActivityForResult(intent, DICTATE_REQUEST);
        } catch (ActivityNotFoundException error) {
            dictating = false;
            js("tell", JSONObject.quote("Install or enable a speech recognition service on this phone."));
        }
    }

    private void microphone() {
        if (!"offline".equals(televisions.micMode())) { dictate(); return; }
        if (!foreground) return;
        if (offlineVoice.active()) { offlineVoice.stop(false); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingVoicePermission = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, VOICE_PERMISSION);
            return;
        }
        stopAiming();
        voiceTarget = televisions.selected();
        offlineVoice.start();
        publishState();
    }

    private void executeVoiceCommand(VoiceCommand command) {
        boolean alwaysIr = command.action == VoiceCommand.Action.TV_ON
                || command.action == VoiceCommand.Action.KEY && (command.target.equals("sleep")
                    || command.target.equals("ok") && !"wifi".equals(televisions.buttonMode(infrared.hasEmitter())));
        if (pointer.isReady() && !alwaysIr) { pointer.voiceCommand(command); return; }
        String[] keys = command.irKeys();
        if (keys == null) {
            js("voiceStatus", "false," + JSONObject.quote("This command needs a TV connection; no equivalent IR command is available."));
        } else if (!"IR ready".equals(infrared.status()) || !infrared.supports(keys)) {
            js("voiceStatus", "false," + JSONObject.quote("An IR blaster is needed for this command while disconnected."));
        } else {
            infrared.sequence(keys);
            js("voiceStatus", "false," + JSONObject.quote("Sent by IR. Point the top of your phone at the TV."));
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != VOICE_PERMISSION) return;
        boolean wanted = pendingVoicePermission;
        pendingVoicePermission = false;
        if (!wanted) return; // onResume may already have started after the grant.
        if (wanted && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            if (foreground) microphone();
            else pendingVoicePermission = true;
        } else js("voiceStatus", "false," + JSONObject.quote("Allow microphone access to use offline commands."));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != DICTATE_REQUEST) return;
        dictating = false;
        if (result != RESULT_OK || data == null) return;
        ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (results != null && !results.isEmpty()) js("dictation", JSONObject.quote(results.get(0)));
    }

    public final class RemoteBridge {
        @JavascriptInterface public void microphone() { main.post(MainActivity.this::microphone); }
        @JavascriptInterface public void cancelVoice() { main.post(() -> {
            pendingVoicePermission = false;
            offlineVoice.stop(false);
        }); }
        @JavascriptInterface public void micMode(String mode) { main.post(() -> {
            pendingVoicePermission = false;
            offlineVoice.stop(true);
            televisions.micMode(mode);
            publishState();
        }); }
        @JavascriptInterface public String irStatus() { return irStatus; }
        @JavascriptInterface public String networkState() { return networkSnapshot; }
        @JavascriptInterface public void tap(String key) { main.post(() -> remoteKey(key, false)); }
        @JavascriptInterface public void select() {
            main.post(() -> {
                if (!foreground) return;
                stopWifiHold(); infrared.release();
                if (aiming && pointer.isReady()) {
                    lastAimMotion = SystemClock.uptimeMillis();
                    pointer.click();
                } else remoteKey("ok", false);
            });
        }
        @JavascriptInterface public void hold(String key) { main.post(() -> remoteKey(key, true)); }
        @JavascriptInterface public void release() { main.post(() -> { stopWifiHold(); infrared.release(); }); }
        @JavascriptInterface public void buttonMode(String value) {
            main.post(() -> {
                if (!foreground) return;
                stopWifiHold(); infrared.release();
                televisions.buttonMode(value); publishState();
            });
        }

        @JavascriptInterface public void tick() {
            main.post(() -> {
                if (foreground && web != null) web.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            });
        }

        @JavascriptInterface public void connect(String ip, String name) {
            main.post(() -> {
                if (!foreground) return;
                stopAiming();
                requestedIp = ip;
                requestedName = name;
                sessionWanted = true;
                autoConnectSuppressed = false;
                pointer.connect(ip, name);
            });
        }

        @JavascriptInterface public void disconnect() { main.post(MainActivity.this::disconnect); }

        @JavascriptInterface public void selectTv(String ip) {
            main.post(() -> {
                if (!foreground) return;
                disconnect();
                televisions.select(ip);
                publishState();
            });
        }

        @JavascriptInterface public void forgetTv(String ip) {
            main.post(() -> {
                if (!foreground || !televisions.forget(ip)) return;
                if (requestedIp.equals(ip)) {
                    requestedIp = "";
                    requestedName = "";
                    disconnect();
                } else {
                    publishState();
                }
            });
        }

        @JavascriptInterface public void editTvAddress(String oldIp, String newIp) {
            main.post(() -> {
                String error = "";
                if (!foreground) {
                    error = "Return to Settings to save the address.";
                } else if (!LgPointer.isLocalIp(newIp)) {
                    error = "Enter a private IPv4 address, such as 192.168.1.25.";
                } else if (!newIp.equals(oldIp) && sessionWanted && newIp.equals(requestedIp)) {
                    error = "Disconnect from that address before using it here.";
                } else if (!televisions.moveAddress(oldIp, newIp)) {
                    error = televisions.contains(oldIp) ? "That IP is already saved for another pairing."
                            : "This pairing has already been removed or edited.";
                } else if (!newIp.equals(oldIp) && requestedIp.equals(oldIp)) {
                    requestedIp = "";
                    requestedName = "";
                    disconnect();
                } else {
                    publishState();
                }
                js("tvAddressResult", JSONObject.quote(oldIp) + "," + JSONObject.quote(newIp)
                        + "," + JSONObject.quote(error));
            });
        }

        @JavascriptInterface public void sensitivity(String key, int percent) {
            main.post(() -> {
                if (!foreground || !java.util.Set.of("touch-speed", "gyro-speed", "wheel-speed").contains(key)) return;
                televisions.sensitivity(key, percent);
                if ("gyro-speed".equals(key)) gyro.sensitivity(percent);
                publishState();
            });
        }

        @JavascriptInterface public void aim(boolean active) {
            main.post(() -> {
                if (active) startAiming();
                else stopAiming();
                publishState();
            });
        }

        @JavascriptInterface public void shakeEnabled(boolean enabled) {
            main.post(() -> {
                if (!foreground) return;
                televisions.shakeEnabled(enabled);
                updateShake();
                publishState();
            });
        }

        @JavascriptInterface public void aimIdleSeconds(int seconds) {
            main.post(() -> {
                if (!foreground) return;
                televisions.aimIdleSeconds(seconds);
                checkAimIdle();
                publishState();
            });
        }

        @JavascriptInterface public void shakeStrength(String value) {
            main.post(() -> {
                if (!foreground) return;
                televisions.shakeStrength(value);
                updateShake();
                publishState();
            });
        }

        @JavascriptInterface public void shakeContext(boolean allowed) {
            main.post(() -> {
                shakeContext = allowed;
                updateShake();
                publishState();
            });
        }

        @JavascriptInterface public void move(int dx, int dy) {
            main.post(() -> { if (foreground) pointer.move(dx, dy); });
        }

        @JavascriptInterface public void scroll(int dy) {
            main.post(() -> { if (foreground) {
                if (aiming && dy != 0) lastAimMotion = SystemClock.uptimeMillis();
                pointer.scroll(dy);
            } });
        }

        @JavascriptInterface public void click() {
            main.post(() -> { if (foreground) {
                if (aiming) lastAimMotion = SystemClock.uptimeMillis();
                pointer.click();
            } });
        }

        @JavascriptInterface public void sendText(String text) {
            main.post(() -> { if (foreground) pointer.text(text); });
        }

        @JavascriptInterface public void textKey(String key) {
            main.post(() -> { if (foreground) pointer.textKey(key); });
        }

        @JavascriptInterface public void dictate() { main.post(MainActivity.this::dictate); }

        @JavascriptInterface public void searchTvs() {
            main.post(() -> { if (foreground) discovery.search(); });
        }

        @JavascriptInterface public void hideKeyboard() {
            main.post(() -> {
                if (web != null) getSystemService(InputMethodManager.class)
                        .hideSoftInputFromWindow(web.getWindowToken(), 0);
            });
        }

        @JavascriptInterface public void showKeyboard() {
            main.postDelayed(() -> {
                if (foreground && web != null) {
                    web.requestFocus();
                    getSystemService(InputMethodManager.class).showSoftInput(web, InputMethodManager.SHOW_IMPLICIT);
                }
            }, 100);
        }
    }
}
