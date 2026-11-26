package app.wizardryremote;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deliberately bounded local commands. Unrecognized sentences never execute. */
final class VoiceCommand {
    enum Action { VOLUME_UP, VOLUME_DOWN, SET_VOLUME, CHANNEL, SCREEN_OFF, SCREEN_ON, KEY, APP, INPUT, TV_OFF, TV_ON, UNMUTE }
    final Action action;
    final int value;
    final String target;
    private VoiceCommand(Action action, int value) { this(action, value, ""); }
    private VoiceCommand(Action action, int value, String target) { this.action = action; this.value = value; this.target = target; }
    private static final Map<String, String> KEYS = Map.ofEntries(
            Map.entry("mute", "mute"), Map.entry("mute volume", "mute"), Map.entry("home", "home"), Map.entry("go home", "home"),
            Map.entry("back", "back"), Map.entry("go back", "back"), Map.entry("exit", "exit"),
            Map.entry("up", "up"), Map.entry("down", "down"), Map.entry("left", "left"), Map.entry("right", "right"),
            Map.entry("move up", "up"), Map.entry("move down", "down"), Map.entry("move left", "left"), Map.entry("move right", "right"),
            Map.entry("okay", "ok"), Map.entry("ok", "ok"), Map.entry("select", "ok"), Map.entry("enter", "ok"),
            Map.entry("inputs", "input"), Map.entry("input", "input"), Map.entry("show inputs", "input"), Map.entry("input menu", "input"), Map.entry("source", "input"),
            Map.entry("settings", "settings"), Map.entry("open settings", "settings"), Map.entry("quick settings", "settings"),
            Map.entry("guide", "guide"), Map.entry("tv guide", "guide"), Map.entry("channel list", "list"),
            Map.entry("channel up", "channel-up"), Map.entry("next channel", "channel-up"), Map.entry("channel down", "channel-down"), Map.entry("previous channel", "channel-down"),
            Map.entry("play", "play"), Map.entry("resume", "play"), Map.entry("pause", "pause"), Map.entry("stop", "stop"),
            Map.entry("rewind", "rewind"), Map.entry("fast forward", "fast-forward"), Map.entry("information", "info"), Map.entry("info", "info"),
            Map.entry("subtitles", "captions"), Map.entry("toggle subtitles", "captions"), Map.entry("captions", "captions"),
            Map.entry("red button", "red"), Map.entry("green button", "green"), Map.entry("yellow button", "yellow"), Map.entry("blue button", "blue"),
            Map.entry("more actions", "more"), Map.entry("audio description", "ad"), Map.entry("sleep timer", "sleep"));
    private static final Map<String, String> APPS = Map.ofEntries(
            Map.entry("netflix", "netflix"), Map.entry("prime", "prime"), Map.entry("prime video", "prime"), Map.entry("amazon prime", "prime"), Map.entry("amazon prime video", "prime"),
            Map.entry("live tv", "tv"), Map.entry("tv", "tv"), Map.entry("television", "tv"),
            Map.entry("youtube", "youtube"), Map.entry("you tube", "youtube"), Map.entry("rakuten", "rakuten"), Map.entry("rakuten tv", "rakuten"), Map.entry("movies", "rakuten"),
            Map.entry("disney plus", "disney"), Map.entry("disney", "disney"), Map.entry("apple tv", "apple"), Map.entry("browser", "browser"), Map.entry("web browser", "browser"));
    private static final Pattern VOLUME = Pattern.compile("(?:set |change )?(?:the )?volume (?:to )?(.+?)(?: percent)?");
    private static final Pattern CHANNEL = Pattern.compile("(?:change |switch |go )?(?:the )?(?:to )?channel (?:to )?(.+)");
    private static final Map<String, Integer> NUMBERS = Map.ofEntries(
            Map.entry("zero",0), Map.entry("oh",0), Map.entry("one",1), Map.entry("two",2),
            Map.entry("three",3), Map.entry("four",4), Map.entry("five",5), Map.entry("six",6),
            Map.entry("seven",7), Map.entry("eight",8), Map.entry("nine",9), Map.entry("ten",10),
            Map.entry("eleven",11), Map.entry("twelve",12), Map.entry("thirteen",13),
            Map.entry("fourteen",14), Map.entry("fifteen",15), Map.entry("sixteen",16),
            Map.entry("seventeen",17), Map.entry("eighteen",18), Map.entry("nineteen",19),
            Map.entry("twenty",20), Map.entry("thirty",30), Map.entry("forty",40),
            Map.entry("fifty",50), Map.entry("sixty",60), Map.entry("seventy",70),
            Map.entry("eighty",80), Map.entry("ninety",90));

    static VoiceCommand parse(String input) {
        if (input == null || input.length() > 160) return null;
        if (input.matches(".*(?:[+-]\\s*[0-9]|[0-9][.,][0-9]).*")) return null;
        String text = input.toLowerCase(Locale.ROOT).replace('-', ' ').replaceAll("[.,!?]", "")
                .trim().replaceAll("\\s+", " ").replaceAll("^please | please$", "");
        String key = KEYS.get(text);
        if (key != null) return new VoiceCommand(Action.KEY, 0, key);
        String app = APPS.get(text.replaceFirst("^(?:open|launch|start|watch|switch to|go to) ", ""));
        if (app != null) return new VoiceCommand(Action.APP, 0, app);
        if (text.startsWith("press ")) {
            int digit = number(text.substring(6));
            if (digit >= 0 && digit <= 9) return new VoiceCommand(Action.KEY, 0, Integer.toString(digit));
        }
        if (text.equals("unmute") || text.equals("unmute volume")) return new VoiceCommand(Action.UNMUTE, 0);
        if (text.equals("turn tv off") || text.equals("turn off the tv") || text.equals("turn television off")) return new VoiceCommand(Action.TV_OFF, 0);
        if (text.equals("turn tv on") || text.equals("turn on the tv") || text.equals("turn television on")) return new VoiceCommand(Action.TV_ON, 0);
        String inputText = text.replace("h d m i", "hdmi");
        Matcher hdmi = Pattern.compile("(?:(?:switch|change|go) (?:input )?to |select |input )?hdmi (.+)").matcher(inputText);
        if (hdmi.matches()) {
            int port = number(hdmi.group(1));
            return port >= 1 && port <= 4 ? new VoiceCommand(Action.INPUT, port) : null;
        }
        Matcher digit = Pattern.compile("(?:press |number )(.+)").matcher(text);
        if (digit.matches()) {
            int n = number(digit.group(1));
            return n >= 0 && n <= 9 ? new VoiceCommand(Action.KEY, 0, Integer.toString(n)) : null;
        }
        switch (text) {
            case "volume up": case "turn volume up": case "turn up the volume": case "increase volume":
                return new VoiceCommand(Action.VOLUME_UP, 0);
            case "volume down": case "turn volume down": case "turn down the volume": case "decrease volume":
                return new VoiceCommand(Action.VOLUME_DOWN, 0);
            case "turn screen off": case "turn off screen": case "turn the screen off":
            case "turn off the screen": case "screen off": case "turn display off": case "turn off the display":
                return new VoiceCommand(Action.SCREEN_OFF, 0);
            case "turn screen on": case "turn on screen": case "turn the screen on":
            case "turn on the screen": case "screen on": case "turn display on": case "turn on the display":
                return new VoiceCommand(Action.SCREEN_ON, 0);
            default:
                Matcher volume = VOLUME.matcher(text);
                Matcher channel = CHANNEL.matcher(text);
                if (volume.matches()) {
                    int n = number(volume.group(1));
                    return n >= 0 && n <= 100 ? new VoiceCommand(Action.SET_VOLUME, n) : null;
                }
                if (channel.matches()) {
                    int n = number(channel.group(1));
                    return n >= 1 && n <= 9999 ? new VoiceCommand(Action.CHANNEL, n) : null;
                }
                return null;
        }
    }

    String[] irKeys() {
        switch (action) {
            case VOLUME_UP: return new String[]{"volume-up"};
            case VOLUME_DOWN: return new String[]{"volume-down"};
            case KEY: return new String[]{target};
            case APP:
                if (target.equals("netflix") || target.equals("prime")) return new String[]{target};
                if (target.equals("rakuten")) return new String[]{"movies"};
                if (target.equals("tv")) return new String[]{"tv"};
                if (target.equals("disney")) return new String[]{"disney"};
                return null;
            case INPUT: return new String[]{"hdmi-" + value};
            case TV_ON: return new String[]{"power-on"};
            case TV_OFF: return new String[]{"power-off"};
            case CHANNEL:
                String digits = Integer.toString(value);
                String[] result = new String[digits.length() + 2];
                result[0] = "tv";
                for (int i=0; i<digits.length(); i++) result[i+1] = digits.substring(i, i+1);
                result[result.length-1] = "ok";
                return result;
            default: return null;
        }
    }

    String appId() {
        switch (target) {
            case "netflix": return "netflix";
            case "prime": return "amazon";
            case "tv": return "com.webos.app.livetv";
            case "youtube": return "youtube.leanback.v4";
            case "rakuten": return "ui30";
            case "disney": return "com.disney.disneyplus-prod";
            case "apple": return "com.apple.appletv";
            case "browser": return "com.webos.app.browser";
            default: return "";
        }
    }

    static String[] extraPhrases() {
        java.util.ArrayList<String> phrases = new java.util.ArrayList<>(KEYS.keySet());
        for (String app : APPS.keySet()) {
            phrases.add(app);
            for (String verb : new String[]{"open", "launch", "start", "watch", "switch to", "go to"}) phrases.add(verb + " " + app);
        }
        for (String prefix : new String[]{"hdmi", "switch to hdmi", "input hdmi", "h d m i", "switch to h d m i"})
            for (String port : new String[]{"one", "two", "three", "four"}) phrases.add(prefix + " " + port);
        phrases.addAll(java.util.List.of("unmute", "turn tv off", "turn off the tv", "turn tv on", "turn on the tv"));
        for (String digit : new String[]{"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"}) phrases.add("press " + digit);
        for (String digit : new String[]{"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"}) phrases.add("press " + digit);
        return phrases.toArray(new String[0]);
    }

    private static int number(String text) {
        if (text.matches("[0-9]{1,4}")) return Integer.parseInt(text);
        String[] words = text.split(" ");
        if (words.length > 8 || words.length == 0) return -1;
        boolean digits = true;
        int digitNumber = 0;
        for (String word : words) {
            Integer n = NUMBERS.get(word);
            if (n == null || n > 9) { digits = false; break; }
            digitNumber = digitNumber * 10 + n;
        }
        if (digits) return words.length <= 4 ? digitNumber : -1;
        int total = 0, group = 0, previous = -1;
        boolean hundred = false, thousand = false;
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (word.equals("and")) {
                if (i == 0 || i == words.length - 1 || !(words[i-1].equals("hundred") || words[i-1].equals("thousand"))) return -1;
                continue;
            }
            if (word.equals("hundred")) {
                if (hundred || group < 1 || group > 9) return -1;
                group *= 100; hundred = true; previous = -1;
            } else if (word.equals("thousand")) {
                if (thousand || group < 1 || group > 9) return -1;
                total = group * 1000; group = 0; thousand = true; hundred = false; previous = -1;
            } else {
                Integer n = NUMBERS.get(word);
                if (n == null || (previous >= 0 && !(previous >= 20 && previous % 10 == 0 && n > 0 && n < 10))) return -1;
                group += n; previous = n;
            }
        }
        return total + group;
    }
}
