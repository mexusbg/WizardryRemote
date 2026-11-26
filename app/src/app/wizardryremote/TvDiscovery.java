package app.wizardryremote;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Xml;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class TvDiscovery {
    interface Listener { void update(boolean searching, JSONArray results, String message); }

    private static final String TARGET = "urn:lge-com:service:webos-second-screen:1";
    private final Handler main;
    private final WifiManager wifi;
    private final Listener listener;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;
    private volatile DatagramSocket activeSocket;

    TvDiscovery(Context context, Handler main, Listener listener) {
        this.main = main;
        this.listener = listener;
        wifi = context.getApplicationContext().getSystemService(WifiManager.class);
    }

    void search() {
        stop();
        int attempt = generation;
        listener.update(true, new JSONArray(), "Looking for LG TVs…");
        worker.execute(() -> scan(attempt));
    }

    void stop() {
        generation++;
        DatagramSocket socket = activeSocket;
        if (socket != null) socket.close();
    }

    void close() {
        stop();
        worker.shutdownNow();
    }

    private void scan(int attempt) {
        JSONArray found = new JSONArray();
        Set<String> addresses = new HashSet<>();
        WifiManager.MulticastLock lock = null;
        try (DatagramSocket socket = new DatagramSocket()) {
            if (attempt != generation) return;
            activeSocket = socket;
            if (wifi != null) {
                lock = wifi.createMulticastLock("Wizardry TV search");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
            socket.setSoTimeout(400);
            byte[] query = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + TARGET + "\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            DatagramPacket search = new DatagramPacket(query, query.length, InetAddress.getByName("239.255.255.250"), 1900);
            socket.send(search);
            long deadline = SystemClock.uptimeMillis() + 5500;
            long repeatAt = SystemClock.uptimeMillis() + 2200;
            byte[] buffer = new byte[8192];
            while (attempt == generation && SystemClock.uptimeMillis() < deadline && found.length() < 20) {
                if (SystemClock.uptimeMillis() >= repeatAt) {
                    socket.send(search);
                    repeatAt = Long.MAX_VALUE;
                }
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(reply);
                } catch (SocketTimeoutException ignored) {
                    continue;
                }
                String ip = reply.getAddress().getHostAddress();
                if (!LgPointer.isLocalIp(ip) || addresses.contains(ip)) continue;
                Map<String, String> headers = headers(new String(reply.getData(), 0, reply.getLength(), StandardCharsets.UTF_8));
                String service = headers.getOrDefault("st", "") + headers.getOrDefault("usn", "");
                if (!service.toLowerCase(Locale.ROOT).contains(TARGET)) continue;
                addresses.add(ip);
                String name = friendlyName(ip, headers.get("location"));
                if (attempt != generation) return;
                found.put(new JSONObject().put("ip", ip).put("name", name));
                report(attempt, true, found, "Found " + found.length() + (found.length() == 1 ? " TV." : " TVs."));
            }
            report(attempt, false, found, found.length() == 0
                    ? "No LG TVs found. Check the Wi-Fi network or enter the TV address."
                    : "Choose a TV below to pair.");
        } catch (Exception error) {
            report(attempt, false, found, "Search could not finish. Check Wi-Fi or enter the TV address.");
        } finally {
            if (lock != null && lock.isHeld()) lock.release();
            if (attempt == generation) activeSocket = null;
        }
    }

    private void report(int attempt, boolean searching, JSONArray results, String message) {
        // Scan results are append-only. Freeze each update before crossing threads.
        String snapshot = results.toString();
        main.post(() -> {
            if (attempt != generation) return;
            try {
                listener.update(searching, new JSONArray(snapshot), message);
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        });
    }

    private static Map<String, String> headers(String response) {
        Map<String, String> result = new HashMap<>();
        for (String line : response.split("\r?\n")) {
            int separator = line.indexOf(':');
            if (separator > 0) result.put(line.substring(0, separator).trim().toLowerCase(Locale.ROOT),
                    line.substring(separator + 1).trim());
        }
        return result;
    }

    private static String friendlyName(String ip, String location) {
        String fallback = "LG TV · " + ip;
        if (location == null) return fallback;
        HttpURLConnection connection = null;
        try {
            URL advertised = new URL(location);
            if (!"http".equals(advertised.getProtocol()) || !advertised.getHost().equals(ip)) return fallback;
            connection = (HttpURLConnection) advertised.openConnection(java.net.Proxy.NO_PROXY);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(700);
            connection.setReadTimeout(700);
            if (connection.getResponseCode() != 200) return fallback;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[2048];
                int count;
                long deadline = SystemClock.uptimeMillis() + 1400;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 32768 || SystemClock.uptimeMillis() > deadline) return fallback;
                    bytes.write(buffer, 0, count);
                }
            }
            String xml = bytes.toString(StandardCharsets.UTF_8.name());
            if (xml.toUpperCase(Locale.ROOT).contains("<!DOCTYPE")) return fallback;
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(new StringReader(xml));
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.getEventType() == XmlPullParser.START_TAG && "friendlyName".equals(parser.getName())) {
                    String name = parser.nextText().trim();
                    if (!name.isEmpty()) return name.substring(0, Math.min(60, name.length()));
                }
            }
        } catch (Exception ignored) {
            // The SSDP address still works when a TV's optional description is unavailable.
        } finally {
            if (connection != null) connection.disconnect();
        }
        return fallback;
    }
}
