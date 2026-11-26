package app.wizardryremote;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Proxy;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.concurrent.TimeUnit;
import java.util.ArrayDeque;

import javax.net.ssl.SSLContext;
import javax.net.ssl.X509TrustManager;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

final class LgPointer {
    interface Listener {
        void update(String state, String message);
        void textResult(String id, boolean success, String message);
        void textFocus(boolean focused);
        default void commandResult(boolean success, String message) { }
    }

    private static final int SECURE_PORT = 3001;
    private static final String TAG = "WizardryTV";
    private final Handler main;
    private final TvStore store;
    private final Listener listener;
    private final OkHttpClient client = new OkHttpClient.Builder()
            .socketFactory(new LowLatencySocketFactory())
            .connectTimeout(5, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build();

    private String ip;
    private String name;
    private WebSocket control;
    private WebSocket pointer;
    private Runnable timer;
    private int generation;
    private int retries;
    private boolean registered;
    private boolean ready;
    private final ReconnectWindow reconnect = new ReconnectWindow();
    private Runnable reconnectDeadline;
    private final ArrayDeque<JSONObject> textRequests = new ArrayDeque<>();
    private Runnable textTimer;
    private String pendingTextId;
    private long nextTextId;
    private JSONObject pendingCommand;
    private String commandLabel;
    private Runnable commandTimer;
    private long nextCommandId;
    private final MotionBuffer motion = new MotionBuffer();
    private boolean motionScheduled;
    private final Runnable motionFrame = this::flushMotion;

    LgPointer(Handler main, TvStore store, Listener listener) {
        this.main = main;
        this.store = store;
        this.listener = listener;
    }

    static boolean isLocalIp(String input) {
        if (input == null || !input.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] parts = input.split("\\.");
        int[] bytes = new int[4];
        for (int index = 0; index < parts.length; index++) {
            bytes[index] = Integer.parseInt(parts[index]);
            if (bytes[index] > 255 || !parts[index].equals(Integer.toString(bytes[index]))) return false;
        }
        return bytes[0] == 10 || bytes[0] == 192 && bytes[1] == 168
                || bytes[0] == 172 && bytes[1] >= 16 && bytes[1] <= 31
                || bytes[0] == 169 && bytes[1] == 254;
    }

    String savedIp() {
        return store.selected();
    }

    boolean isReady() { return ready; }

    void connect(String address, String label) {
        stop();
        if (!isLocalIp(address)) {
            listener.update("error", "Enter the TV’s private IPv4 address.");
            return;
        }
        ip = address;
        String trimmedLabel = label == null ? "" : label.trim();
        name = trimmedLabel.substring(0, Math.min(trimmedLabel.length(), 60));
        retries = 0;
        beginReconnectWindow();
        open();
    }

    void forget() {
        stop();
        store.forgetSelected();
        listener.update("idle", "TV pairing cleared.");
    }

    void stop() {
        endReconnectWindow();
        closeTransport();
    }

    private void closeTransport() {
        generation++;
        clearTimer();
        registered = false;
        ready = false;
        motion.clear();
        main.removeCallbacks(motionFrame);
        motionScheduled = false;
        clearText("Connection closed. Check the TV before sending again.");
        finishCommand(false, "Connection closed. The command outcome is unknown.");
        listener.textFocus(false);
        closeSocket(pointer);
        closeSocket(control);
        pointer = null;
        control = null;
    }

    void move(int dx, int dy) {
        queueMotion(dx, dy, 0);
    }

    void scroll(int dy) {
        queueMotion(0, 0, dy);
    }

    void click() {
        flushMotion();
        motion.clear();
        send("type:click\n\n", false);
    }

    boolean remoteKey(String key) {
        if (!ready || pointer == null) return false;
        String button = RemoteButtons.button(key);
        if (button != null) return send("type:button\nname:" + button + "\n\n", false);
        String app = RemoteButtons.app(key);
        if (app != null) return launchApp(app, key);
        return false;
    }

    private boolean launchApp(String appId, String label) {
        if (!ready || control == null) { listener.commandResult(false, "Connect to a TV first."); return false; }
        if (pendingCommand != null) { listener.commandResult(false, "Wait for the current TV command."); return false; }
        try {
            commandLabel = "Open " + label;
            pendingCommand = new JSONObject().put("type", "request").put("uri", "ssap://system.launcher/launch")
                    .put("payload", new JSONObject().put("id", appId));
            sendCommand();
            return pendingCommand != null;
        } catch (JSONException error) { finishCommand(false, "Could not prepare the TV command."); return false; }
    }

    void voiceCommand(VoiceCommand command) {
        if (!ready || control == null) { listener.commandResult(false, "Connect to a TV first."); return; }
        if (pendingCommand != null) { listener.commandResult(false, "Wait for the current TV command."); return; }
        if (command.action == VoiceCommand.Action.APP) { launchApp(command.appId(), command.target); return; }
        if (command.action == VoiceCommand.Action.KEY) {
            String app = RemoteButtons.app(command.target);
            if (app != null) { launchApp(app, command.target); return; }
            String button;
            switch (command.target) {
                case "ok": button = "ENTER"; break;
                case "settings": button = "MENU"; break;
                case "captions": button = "CC"; break;
                case "more": button = "SCREEN_REMOTE"; break;
                default: button = command.target.replace("-", "").toUpperCase(java.util.Locale.ROOT); break;
            }
            if (pointer != null && pointer.queueSize() <= 4096 && pointer.send("type:button\nname:" + button + "\n\n"))
                listener.commandResult(true, "Sent TV button: " + command.target + ".");
            else listener.commandResult(false, "Button could not be sent. Check the TV before retrying.");
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            String uri;
            switch (command.action) {
                case VOLUME_UP: uri = "audio/volumeUp"; commandLabel = "Volume up"; break;
                case VOLUME_DOWN: uri = "audio/volumeDown"; commandLabel = "Volume down"; break;
                case SET_VOLUME:
                    uri = "audio/setVolume"; payload.put("volume", command.value);
                    commandLabel = "Set volume to " + command.value; break;
                case CHANNEL:
                    uri = "tv/openChannel"; payload.put("channelNumber", Integer.toString(command.value));
                    commandLabel = "Change channel to " + command.value; break;
                case INPUT:
                    uri = "tv/switchInput"; payload.put("inputId", "HDMI_" + command.value);
                    commandLabel = "HDMI " + command.value; break;
                case UNMUTE:
                    uri = "audio/setMute"; payload.put("mute", false); commandLabel = "Unmute"; break;
                case TV_OFF:
                    uri = "system/turnOff"; commandLabel = "Turn TV off"; break;
                case SCREEN_OFF: case SCREEN_ON:
                    boolean off = command.action == VoiceCommand.Action.SCREEN_OFF;
                    uri = "com.webos.service.tvpower/power/turn" + (off ? "Off" : "On") + "Screen";
                    payload.put("standbyMode", "active");
                    commandLabel = off ? "Turn screen off" : "Turn screen on"; break;
                default: throw new IllegalArgumentException("Unsupported command");
            }
            pendingCommand = new JSONObject().put("type", "request").put("uri", "ssap://" + uri).put("payload", payload);
            sendCommand();
        } catch (JSONException error) { finishCommand(false, "Could not prepare the TV command."); }
    }

    private void sendCommand() throws JSONException {
        pendingCommand.put("id", "voice-" + ++nextCommandId);
        if (control == null || !control.send(pendingCommand.toString())) {
            finishCommand(false, "Command could not be sent. Check the TV before retrying."); return;
        }
        commandTimer = () -> finishCommand(false, "TV command timed out. Check the TV before retrying.");
        main.postDelayed(commandTimer, 6000);
    }

    private void finishCommand(boolean success, String message) {
        if (commandTimer != null) main.removeCallbacks(commandTimer);
        commandTimer = null;
        boolean hadCommand = pendingCommand != null;
        pendingCommand = null;
        if (hadCommand) listener.commandResult(success, message);
    }

    private void queueMotion(int dx, int dy, int scroll) {
        if (!ready || dx == 0 && dy == 0 && scroll == 0) return;
        motion.add(dx, dy, scroll, SystemClock.uptimeMillis());
        scheduleMotion();
    }

    private void scheduleMotion() {
        if (motionScheduled) return;
        motionScheduled = true;
        // Coalesce to a display frame; TCP_NODELAY prevents those frames being batched again.
        main.postDelayed(motionFrame, 16);
    }

    private void flushMotion() {
        main.removeCallbacks(motionFrame);
        motionScheduled = false;
        if (!ready || pointer == null) { motion.clear(); return; }
        if (!motion.pending()) return;
        // Keep at most a single frame in OkHttp, rather than up to 2 KB of old moves.
        if (pointer.queueSize() != 0) {
            scheduleMotion();
            return;
        }
        int[] frame = motion.take(SystemClock.uptimeMillis());
        if (frame[0] != 0 || frame[1] != 0)
            send("type:move\ndx:" + frame[0] + "\ndy:" + frame[1] + "\ndown:0\n\n", true);
        if (frame[2] != 0) send("type:scroll\ndx:0\ndy:" + frame[2] + "\n\n", true);
    }

    private void closeSocket(WebSocket socket) {
        if (socket == null) return;
        if (!socket.close(1000, "Remote paused")) socket.cancel();
        else main.postDelayed(socket::cancel, 1200);
    }

    void text(String text) {
        if (text == null || text.isEmpty() || text.length() > 4000) {
            listener.textResult("draft", false, "Enter up to 4,000 characters.");
            return;
        }
        queueText("insertText", new JSONObject(), text);
    }

    void textKey(String key) {
        if ("enter".equals(key)) queueText("sendEnterKey", new JSONObject(), null);
        else if ("delete".equals(key)) {
            try {
                queueText("deleteCharacters", new JSONObject().put("count", 1), null);
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        }
    }

    private void queueText(String method, JSONObject payload, String text) {
        if (!ready || textRequests.size() >= 12) {
            listener.textResult("draft", false, ready ? "Wait for the current text to finish." : "Connect to a TV first.");
            return;
        }
        try {
            if (text != null) payload.put("text", text).put("replace", 0);
            String id = ("insertText".equals(method) ? "text-insert-" : "text-key-") + ++nextTextId;
            textRequests.addLast(new JSONObject().put("id", id)
                    .put("type", "request").put("uri", "ssap://com.webos.service.ime/" + method)
                    .put("payload", payload));
            sendNextText();
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    private void sendNextText() {
        if (pendingTextId != null || textRequests.isEmpty()) return;
        JSONObject request = textRequests.peekFirst();
        pendingTextId = request.optString("id");
        if (control == null || !control.send(request.toString())) {
            clearText("Text could not be sent. Check the TV before retrying.");
            return;
        }
        textTimer = () -> clearText("Text response timed out. Check the TV before retrying.");
        main.postDelayed(textTimer, 6000);
    }

    private void clearText(String reason) {
        if (textTimer != null) main.removeCallbacks(textTimer);
        textTimer = null;
        boolean hadRequests = !textRequests.isEmpty();
        textRequests.clear();
        pendingTextId = null;
        if (hadRequests) listener.textResult("draft", false, reason);
    }

    private boolean send(String message, boolean continuous) {
        if (!ready || pointer == null) return false;
        long backlog = pointer.queueSize();
        if (backlog > 128 && continuous) return false;
        if (backlog > 4096 || !pointer.send(message)) { connectionLost(generation); return false; }
        return true;
    }

    private static int clamp(int value, int limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private void open() {
        final int attempt = ++generation;
        Log.i(TAG, "Opening attempt " + attempt + ", retry " + retries);
        String key = store.field(ip, "key");
        TvCertificate certificate = new TvCertificate(store.field(ip, "pin"));
        String host = ip;
        listener.update("connecting", retries == 0 ? "Connecting…" : "Reconnecting…");
        try {
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(null, new X509TrustManager[]{certificate}, null);
            OkHttpClient tvClient = client.newBuilder()
                    .sslSocketFactory(tls.getSocketFactory(), certificate)
                    .hostnameVerifier((name, session) -> host.equals(name))
                    .build();
            control = tvClient.newWebSocket(new Request.Builder()
                    .url("wss://" + host + ":" + SECURE_PORT + "/").build(), new SocketEvents(attempt, certificate) {
                @Override public void onOpen(WebSocket socket, Response response) {
                    main.post(() -> {
                        if (attempt != generation) return;
                        Log.i(TAG, "Control open, attempt " + attempt);
                        try {
                            if (!socket.send(registration(key))) {
                                connectionLost(attempt);
                                return;
                            }
                            setTimer(() -> connectionTimeout(attempt, "Pairing timed out. Check the TV for a prompt."), 35000);
                        } catch (JSONException error) {
                            fail(attempt, "Could not create the pairing request.");
                        }
                    });
                }

                @Override public void onMessage(WebSocket socket, String text) {
                    main.post(() -> controlMessage(attempt, tvClient, certificate, text));
                }
            });
            setTimer(() -> connectionLost(attempt), 6500);
        } catch (GeneralSecurityException error) {
            fail(attempt, "Could not start a secure connection.");
        }
    }

    private static String registration(String key) throws JSONException {
        JSONObject manifest = new JSONObject()
                .put("manifestVersion", 1)
                .put("appVersion", "2.0")
                .put("localizedAppNames", new JSONObject().put("", "Wizardry Remote"))
                .put("permissions", new JSONArray().put("CONTROL_MOUSE_AND_KEYBOARD").put("CONTROL_INPUT_TEXT")
                        .put("CONTROL_AUDIO").put("CONTROL_INPUT_TV").put("CONTROL_POWER").put("CONTROL_TV_SCREEN")
                        .put("LAUNCH").put("CONTROL_DISPLAY"));
        JSONObject payload = new JSONObject().put("forcePairing", false)
                .put("pairingType", "PROMPT").put("manifest", manifest);
        if (!key.isEmpty()) payload.put("client-key", key);
        return new JSONObject().put("id", "register").put("type", "register")
                .put("payload", payload).toString();
    }

    private void controlMessage(int attempt, OkHttpClient tvClient, TvCertificate certificate, String text) {
        if (attempt != generation) return;
        try {
            JSONObject message = new JSONObject(text);
            String id = message.optString("id");
            String type = message.optString("type");
            if ("register".equals(id) || "pointer".equals(id))
                Log.i(TAG, "Response " + id + " type " + type + " attempt " + attempt
                        + ("error".equals(type) ? " " + message.optString("error") : ""));
            JSONObject payload = message.optJSONObject("payload");
            if (pendingCommand != null && id.equals(pendingCommand.optString("id"))) {
                boolean success = "response".equals(type) && payload != null && payload.optBoolean("returnValue", true);
                String error = message.optString("error", payload == null ? "" : payload.optString("errorText"));
                boolean missingMethod = error.startsWith("404") || payload != null && payload.optInt("errorCode") == 404;
                JSONObject sentPayload = pendingCommand.optJSONObject("payload");
                String alternateApp = "ssap://system.launcher/launch".equals(pendingCommand.optString("uri")) && sentPayload != null
                        ? RemoteButtons.fallbackApp(sentPayload.optString("id")) : null;
                String lowerError = error.toLowerCase(java.util.Locale.ROOT);
                int errorCode = payload == null ? 0 : payload.optInt("errorCode");
                boolean denied = error.startsWith("401") || error.startsWith("403") || errorCode == 401 || errorCode == 403
                        || lowerError.contains("permission") || lowerError.contains("denied") || lowerError.contains("unauthorized");
                boolean rejected = "error".equals(type) || "response".equals(type) && payload != null
                        && payload.has("returnValue") && !payload.optBoolean("returnValue", true);
                if (rejected && !denied && alternateApp != null) {
                    // LG's older input UI has a second app ID. Try it once only
                    // after an explicit refusal, never after timeout/disconnection.
                    sentPayload.put("id", alternateApp);
                    if (commandTimer != null) main.removeCallbacks(commandTimer);
                    sendCommand();
                } else if (!success && missingMethod && pendingCommand.optString("uri").contains("tvpower/power/turn")) {
                    // Older webOS uses a different display-only service. Never
                    // substitute system/turnOff, which would put the TV in standby.
                    pendingCommand.put("uri", pendingCommand.optString("uri").replace("tvpower/power/", "tv.power/"));
                    if (commandTimer != null) main.removeCallbacks(commandTimer);
                    sendCommand();
                } else finishCommand(success, success ? "TV accepted: " + commandLabel + "."
                        : "The TV refused this command. It may be unsupported or need pairing permissions.");
                return;
            }
            if (id.equals(pendingTextId)) {
                boolean success = !"error".equals(type) && payload != null && payload.optBoolean("returnValue", true);
                if (!success) {
                    clearText("The TV refused text input. Focus a text field and try again.");
                    return;
                }
                if (textTimer != null) main.removeCallbacks(textTimer);
                textTimer = null;
                textRequests.pollFirst();
                pendingTextId = null;
                listener.textResult(id, true, "Sent to TV.");
                sendNextText();
                return;
            }
            if ("keyboard".equals(id)) {
                JSONObject widget = payload == null ? null : payload.optJSONObject("currentWidget");
                listener.textFocus(!"error".equals(type) && widget != null && widget.optBoolean("focus"));
                return;
            }
            if ("register".equals(id) && !registered) {
                if ("error".equals(type) || payload == null) {
                    fail(attempt, "Pairing was declined or rejected by the TV.");
                    return;
                }
                if ("registered".equals(type)) {
                    String key = payload.optString("client-key", store.field(ip, "key"));
                    if (key.isEmpty() || certificate.observed == null) {
                        fail(attempt, "The TV did not return a pairing key.");
                        return;
                    }
                    registered = true;
                    store.savePairing(ip, name, key, certificate.observed);
                    control.send(new JSONObject().put("id", "keyboard").put("type", "subscribe")
                            .put("uri", "ssap://com.webos.service.ime/registerRemoteKeyboard").toString());
                    boolean sent = control.send(new JSONObject().put("id", "pointer").put("type", "request")
                            .put("uri", "ssap://com.webos.service.networkinput/getPointerInputSocket").toString());
                    if (!sent) {
                        connectionLost(attempt);
                        return;
                    }
                    setTimer(() -> connectionTimeout(attempt, "The TV did not provide a pointer connection."), 6500);
                } else if ("PROMPT".equals(payload.optString("pairingType"))) {
                    listener.update("connecting", "Accept the pairing prompt on the TV.");
                }
            } else if ("pointer".equals(id) && registered && pointer == null) {
                if ("error".equals(type) || payload == null || !payload.optBoolean("returnValue", true)) {
                    fail(attempt, "The TV refused pointer access.");
                    return;
                }
                openPointer(attempt, tvClient, certificate, payload.optString("socketPath"));
            }
        } catch (JSONException error) {
            fail(attempt, "The TV sent an invalid connection response.");
        }
    }

    private void openPointer(int attempt, OkHttpClient tvClient, TvCertificate certificate, String socketPath) {
        HttpUrl returned = HttpUrl.parse(socketPath.replaceFirst("^wss:", "https:").replaceFirst("^ws:", "http:"));
        if (returned == null || !returned.encodedPath().startsWith("/resources/")
                || !returned.username().isEmpty() || !returned.password().isEmpty()) {
            fail(attempt, "The TV returned an invalid pointer address.");
            return;
        }
        // Keep both sockets on the manually selected host and the same TLS identity.
        HttpUrl endpoint = returned.newBuilder().scheme("https").host(ip).port(SECURE_PORT).fragment(null).build();
        pointer = tvClient.newWebSocket(new Request.Builder().url(endpoint).build(),
                new SocketEvents(attempt, certificate) {
                    @Override public void onOpen(WebSocket socket, Response response) {
                        main.post(() -> {
                            if (attempt != generation) return;
                            Log.i(TAG, "Pointer ready, attempt " + attempt);
                            clearTimer();
                            ready = true;
                            endReconnectWindow();
                            retries = 0;
                            listener.update("ready", "Connected to " + ip);
                        });
                    }
                });
        setTimer(() -> connectionLost(attempt), 6500);
    }

    private void connectionLost(int attempt) {
        if (attempt != generation) return;
        if (store.contains(ip) && !reconnect.active()) beginReconnectWindow();
        long delay = store.contains(ip) ? reconnect.nextDelay(SystemClock.uptimeMillis()) : -1;
        closeTransport();
        if (delay >= 0) {
            retries++;
            Log.i(TAG, "Retry " + retries + " in " + delay + " ms; window remaining "
                    + reconnect.remaining(SystemClock.uptimeMillis()) + " ms");
            listener.update("connecting", "Waiting for the TV. Reconnecting…");
            setTimer(() -> {
                if (reconnect.remaining(SystemClock.uptimeMillis()) > 0) open();
            }, delay);
        } else if (store.contains(ip) && reconnect.remaining(SystemClock.uptimeMillis()) > 0) {
            listener.update("connecting", "Waiting for the TV. Reconnecting…");
        } else {
            endReconnectWindow();
            listener.update("error", "The phone cannot reach " + ip + ":3001. Tap Connect to retry.");
        }
    }

    private void connectionTimeout(int attempt, String message) {
        if (store.contains(ip)) connectionLost(attempt);
        else fail(attempt, message);
    }

    private void beginReconnectWindow() {
        endReconnectWindow();
        reconnect.start(SystemClock.uptimeMillis());
        reconnectDeadline = () -> {
            if (!reconnect.active()) return;
            stop();
            listener.update("error", "Could not connect after 5 minutes. Tap Connect to try again.");
        };
        main.postDelayed(reconnectDeadline, ReconnectWindow.DURATION_MS);
    }

    private void endReconnectWindow() {
        if (reconnectDeadline != null) main.removeCallbacks(reconnectDeadline);
        reconnectDeadline = null;
        reconnect.stop();
    }

    private void fail(int attempt, String message) {
        if (attempt != generation) return;
        stop();
        listener.update("error", message);
    }

    private void setTimer(Runnable pending, long delay) {
        clearTimer();
        timer = pending;
        main.postDelayed(pending, delay);
    }

    private void clearTimer() {
        if (timer != null) main.removeCallbacks(timer);
        timer = null;
    }

    private class SocketEvents extends WebSocketListener {
        final int attempt;
        final TvCertificate certificate;

        SocketEvents(int attempt, TvCertificate certificate) {
            this.attempt = attempt;
            this.certificate = certificate;
        }

        @Override public void onClosing(WebSocket socket, int code, String reason) {
            socket.close(code, null);
            main.post(() -> {
                if (attempt != generation) return;
                Log.i(TAG, (socket == control ? "Control" : "Pointer") + " closing " + code);
                connectionLost(attempt);
            });
        }

        @Override public void onFailure(WebSocket socket, Throwable error, Response response) {
            main.post(() -> {
                if (attempt != generation) return;
                Log.w(TAG, (socket == control ? "Control" : "Pointer") + " failure attempt "
                        + attempt + " " + error.getClass().getSimpleName() + ": " + error.getMessage()
                        + (error.getCause() == null ? "" : "; " + error.getCause().getMessage()));
                if (certificate.mismatch) {
                    fail(attempt, "TV certificate changed. If this is your TV, forget it and pair again.");
                } else {
                    connectionLost(attempt);
                }
            });
        }
    }

    private static final class TvCertificate implements X509TrustManager {
        final String saved;
        volatile String observed;
        volatile boolean mismatch;

        TvCertificate(String saved) {
            this.saved = saved;
        }

        @Override public synchronized void checkServerTrusted(X509Certificate[] chain, String auth)
                throws CertificateException {
            if (chain == null || chain.length == 0) throw new CertificateException("Missing TV certificate");
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                String pin = Base64.encodeToString(digest, Base64.NO_WRAP);
                if ((!saved.isEmpty() && !saved.equals(pin)) || (observed != null && !observed.equals(pin))) {
                    mismatch = true;
                    throw new CertificateException("TV certificate changed");
                }
                observed = pin;
            } catch (java.security.NoSuchAlgorithmException error) {
                throw new CertificateException(error);
            }
        }

        @Override public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException {
            throw new CertificateException("Client certificates are unavailable");
        }

        @Override public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
