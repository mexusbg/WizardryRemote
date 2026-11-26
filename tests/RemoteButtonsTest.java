package app.wizardryremote;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.regex.Pattern;

public final class RemoteButtonsTest {
    private static int checks;
    private static void check(boolean value, String why) { checks++; if (!value) throw new AssertionError(why); }
    public static void main(String[] args) throws Exception {
        check(RemoteButtons.mode(null, true).equals("ir"), "IR hardware default");
        check(RemoteButtons.mode("", false).equals("wifi"), "No IR hardware default");
        check(RemoteButtons.mode("invalid", false).equals("wifi"), "Invalid stored mode default");
        check(RemoteButtons.mode("wifi", true).equals("wifi"), "Saved Wi-Fi preserved");
        check(RemoteButtons.mode("ir", true).equals("ir"), "Saved IR preserved");
        var keys = Pattern.compile("data-(?:key|long)=\"([^\"]+)\"").matcher(Files.readString(Path.of("app/assets/index.html")));
        int visible = 0;
        while (keys.find()) {
            String key = keys.group(1); visible++;
            boolean supported = !key.equals("stb");
            check(RemoteButtons.wifiSupported(key) == supported, "Visible mapping: " + key);
            check(RemoteButtons.transport("wifi", true, true, key) == (supported ? RemoteButtons.Transport.WIFI : RemoteButtons.Transport.IR), "Connected IR phone: " + key);
            check(RemoteButtons.transport("wifi", false, true, key) == (supported ? RemoteButtons.Transport.WIFI : RemoteButtons.Transport.UNAVAILABLE), "Connected no-IR phone: " + key);
            check(RemoteButtons.transport("wifi", true, false, key) == RemoteButtons.Transport.IR, "Offline IR fallback: " + key);
            check(RemoteButtons.transport("wifi", false, false, key) == RemoteButtons.Transport.UNAVAILABLE, "Offline no-IR: " + key);
            check(RemoteButtons.transport("ir", true, true, key) == RemoteButtons.Transport.IR, "Explicit IR: " + key);
        }
        check(visible == 40, "Unexpected button/secondary count: " + visible);
        String[][] aliases = {{"ok","ENTER"},{"settings","MENU"},{"more","SCREEN_REMOTE"},{"ad","AD"},{"list","LIST"},{"volume-up","VOLUMEUP"},{"channel-down","CHANNELDOWN"}};
        for (String[] alias : aliases) check(alias[1].equals(RemoteButtons.button(alias[0])), "Protocol alias " + alias[0]);
        check("ui30".equals(RemoteButtons.app("movies")), "Rakuten app id");
        check(RemoteButtons.button("movies") == null, "No guessed Rakuten key");
        check("netflix".equals(RemoteButtons.app("netflix")), "Netflix app id");
        check("amazon".equals(RemoteButtons.app("prime")), "Prime Video app id");
        check(RemoteButtons.button("netflix") == null && RemoteButtons.button("prime") == null, "No silently ignored app shortcut keys");
        check("com.webos.app.tvguide".equals(RemoteButtons.app("guide")), "TV Guide launcher");
        check("com.webos.app.inputpicker".equals(RemoteButtons.app("input")), "Input picker launcher");
        check(RemoteButtons.button("guide") == null && RemoteButtons.button("input") == null, "No ignored Guide/Input socket keys");
        check("com.webos.app.inputmgr".equals(RemoteButtons.fallbackApp("com.webos.app.inputpicker")), "Older Input UI alternative");
        check(RemoteButtons.fallbackApp("com.webos.app.inputmgr") == null && RemoteButtons.fallbackApp(null) == null, "Alternative is bounded, not guessed");
        for (String key : new String[]{null,"", "IN_STOP", "IN_START", "ADJ", "POWER", "ok\nname:IN_STOP", "stb"}) {
            check(!RemoteButtons.wifiSupported(key), "Reject unknown/service/injected key");
            check(!RemoteButtons.repeatable(key), "Never repeat unknown key");
        }
        Set<String> repeating = Set.of("up","down","left","right","volume-up","volume-down","channel-up","channel-down");
        for (String key : repeating) check(RemoteButtons.repeatable(key), "Repeat " + key);
        for (String key : new String[]{"home","back","settings","input","power","ok","movies","1"}) check(!RemoteButtons.repeatable(key), "One-shot " + key);
        for (int i=0; i<10; i++) { check(RemoteButtons.digit(""+i), "Digit hold classification"); check((""+i).equals(RemoteButtons.button(""+i)), "Digit protocol name"); }
        check(!RemoteButtons.digit(null) && !RemoteButtons.digit("10"), "Strict digit classification");
        System.out.println("PASS: " + checks + " mapping/default/fallback/repeat checks across " + visible + " visible and secondary actions.");
    }
}
