package app.wizardryremote;

import java.util.Map;
import java.util.Set;

/** Consumer remote keys only. Unknown keys never become guessed service/factory commands. */
final class RemoteButtons {
    enum Transport { IR, WIFI, UNAVAILABLE }
    private static final Map<String,String> KEYS = Map.ofEntries(
        Map.entry("power","POWER"), Map.entry("dash","DASH"), Map.entry("list","LIST"),
        Map.entry("more","SCREEN_REMOTE"), Map.entry("ad","AD"),
        Map.entry("volume-up","VOLUMEUP"), Map.entry("volume-down","VOLUMEDOWN"), Map.entry("mute","MUTE"),
        Map.entry("channel-up","CHANNELUP"), Map.entry("channel-down","CHANNELDOWN"),
        Map.entry("home","HOME"), Map.entry("settings","MENU"), Map.entry("back","BACK"),
        Map.entry("up","UP"), Map.entry("down","DOWN"), Map.entry("left","LEFT"), Map.entry("right","RIGHT"),
        Map.entry("ok","ENTER"),
        Map.entry("red","RED"), Map.entry("green","GREEN"), Map.entry("yellow","YELLOW"), Map.entry("blue","BLUE"),
        Map.entry("play","PLAY"), Map.entry("pause","PAUSE"));
    private static final Set<String> REPEATABLE = Set.of("up","down","left","right","volume-up","volume-down","channel-up","channel-down");

    static String mode(String saved, boolean hasIr) {
        if ("wifi".equals(saved) || "ir".equals(saved)) return saved;
        return hasIr ? "ir" : "wifi";
    }
    static String button(String key) {
        if (key == null) return null;
        return key.matches("[0-9]") ? key : KEYS.get(key);
    }
    static String app(String key) {
        if ("guide".equals(key)) return "com.webos.app.tvguide";
        if ("input".equals(key)) return "com.webos.app.inputpicker";
        if ("netflix".equals(key)) return "netflix";
        if ("prime".equals(key)) return "amazon";
        return "movies".equals(key) ? "ui30" : null;
    }
    static String fallbackApp(String id) {
        return "com.webos.app.inputpicker".equals(id) ? "com.webos.app.inputmgr" : null;
    }
    static boolean wifiSupported(String key) { return button(key) != null || app(key) != null; }
    static boolean repeatable(String key) { return key != null && REPEATABLE.contains(key); }
    static boolean digit(String key) { return key != null && key.matches("[0-9]"); }
    static Transport transport(String mode, boolean hasIr, boolean ready, String key) {
        if ("wifi".equals(mode) && ready && wifiSupported(key)) return Transport.WIFI;
        return hasIr ? Transport.IR : Transport.UNAVAILABLE;
    }
}
