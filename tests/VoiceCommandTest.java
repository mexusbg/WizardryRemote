package app.wizardryremote;

public final class VoiceCommandTest {
    private static void command(String phrase, VoiceCommand.Action action, int value) {
        VoiceCommand result = VoiceCommand.parse(phrase);
        if (result == null || result.action != action || result.value != value)
            throw new AssertionError("Wrong command: " + phrase);
    }
    public static void main(String[] args) {
        command("Volume up!", VoiceCommand.Action.VOLUME_UP, 0);
        command("volume down", VoiceCommand.Action.VOLUME_DOWN, 0);
        command("please set volume to thirty", VoiceCommand.Action.SET_VOLUME, 30);
        command("set volume to 30", VoiceCommand.Action.SET_VOLUME, 30);
        command("volume one hundred", VoiceCommand.Action.SET_VOLUME, 100);
        command("volume zero", VoiceCommand.Action.SET_VOLUME, 0);
        command("volume ninety nine percent", VoiceCommand.Action.SET_VOLUME, 99);
        command("change channel to ninety five", VoiceCommand.Action.CHANNEL, 95);
        command("switch to channel nine five", VoiceCommand.Action.CHANNEL, 95);
        command("channel one hundred and five", VoiceCommand.Action.CHANNEL, 105);
        command("channel one thousand nine hundred and five", VoiceCommand.Action.CHANNEL, 1905);
        command("turn screen off", VoiceCommand.Action.SCREEN_OFF, 0);
        command("turn off the screen", VoiceCommand.Action.SCREEN_OFF, 0);
        command("turn screen on", VoiceCommand.Action.SCREEN_ON, 0);
        command("turn tv off", VoiceCommand.Action.TV_OFF, 0);
        command("turn tv on", VoiceCommand.Action.TV_ON, 0);
        command("Netflix", VoiceCommand.Action.APP, 0);
        command("open Prime Video", VoiceCommand.Action.APP, 0);
        command("live tv", VoiceCommand.Action.APP, 0);
        command("tv", VoiceCommand.Action.APP, 0);
        command("inputs", VoiceCommand.Action.KEY, 0);
        command("switch to h d m i two", VoiceCommand.Action.INPUT, 2);
        command("HDMI four", VoiceCommand.Action.INPUT, 4);
        command("press zero", VoiceCommand.Action.KEY, 0);
        for (String rejected : new String[]{"", "turn off", "set volume to 101", "set volume to -30",
                "channel 0", "channel 10000", "volume thirty forty", "volume twenty ten", "channel hundred",
                "volume up and turn screen off", "don't turn screen off", "[unk] turn screen off",
                "set volume to thirty cats", "channel one and five", "set volume to 3.0"}) {
            if (VoiceCommand.parse(rejected) != null) throw new AssertionError("Unsafe/invalid phrase accepted: " + rejected);
        }
        for (String phrase : VoiceCommand.extraPhrases())
            if (VoiceCommand.parse(phrase) == null) throw new AssertionError("Grammar phrase unsupported: " + phrase);
        for (String phrase : new String[]{"volume up", "volume down", "change channel to 95", "netflix", "prime", "live tv", "inputs", "hdmi three", "pause", "turn tv off", "turn tv on", "subtitles", "press one"})
            if (VoiceCommand.parse(phrase).irKeys() == null) throw new AssertionError("Missing IR fallback: " + phrase);
        for (String phrase : new String[]{"set volume to 30", "turn screen off", "turn screen on", "unmute", "youtube"})
            if (VoiceCommand.parse(phrase).irKeys() != null) throw new AssertionError("Invented IR fallback: " + phrase);
        if (!java.util.Arrays.equals(VoiceCommand.parse("channel 95").irKeys(), new String[]{"tv","9","5","ok"}))
            throw new AssertionError("Wrong channel IR sequence");
        System.out.println("PASS: offline command parsing, numeric ranges and unrelated/ambiguous speech rejection.");
    }
}
