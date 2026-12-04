package app.wizardryremote;

import android.content.SharedPreferences;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class TvStore {
    private final SharedPreferences preferences;
    private final JSONObject televisions;
    private String selected;

    TvStore(SharedPreferences preferences) {
        this.preferences = preferences;
        JSONObject saved;
        try {
            saved = new JSONObject(preferences.getString("televisions", "{}"));
        } catch (JSONException error) {
            Log.w("WizardryTV", "Could not read saved televisions", error);
            saved = new JSONObject();
        }
        televisions = saved;
        selected = preferences.getString("selected-tv", "");
        // Import the initial single-TV prototype if it was ever installed.
        String oldIp = preferences.getString("tv-ip", "");
        if (televisions.length() == 0 && !oldIp.isEmpty()) {
            savePairing(oldIp, oldIp, preferences.getString("tv-key", ""),
                    preferences.getString("tv-pin", ""));
            preferences.edit().remove("tv-ip").remove("tv-key").remove("tv-pin").apply();
        }
        if (!televisions.has(selected)) selected = "";
    }

    String selected() { return selected; }

    boolean contains(String ip) { return televisions.has(ip); }

    String field(String ip, String key) {
        JSONObject tv = televisions.optJSONObject(ip);
        return tv == null ? "" : tv.optString(key);
    }

    boolean select(String ip) {
        if (!televisions.has(ip)) return false;
        selected = ip;
        persist();
        return true;
    }

    void savePairing(String ip, String name, String key, String pin) {
        try {
            JSONObject tv = new JSONObject().put("name", name.trim().isEmpty() ? ip : name)
                    .put("key", key).put("pin", pin);
            televisions.put(ip, tv);
            selected = ip;
            persist();
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    boolean forget(String ip) {
        if (televisions.remove(ip) == null) return false;
        if (selected.equals(ip)) {
            var remaining = televisions.keys();
            selected = remaining.hasNext() ? remaining.next() : "";
        }
        persist();
        return true;
    }

    boolean moveAddress(String oldIp, String newIp) {
        JSONObject tv = televisions.optJSONObject(oldIp);
        if (tv == null) return false;
        if (newIp.equals(oldIp)) return true;
        if (televisions.has(newIp)) return false;
        try {
            // Only reuse a key if the endpoint can still be checked against its saved certificate.
            if (tv.optString("pin").isEmpty()) tv.put("key", "");
            if (oldIp.equals(tv.optString("name"))) tv.put("name", newIp);
            televisions.put(newIp, tv);
            televisions.remove(oldIp);
            if (selected.equals(oldIp)) selected = newIp;
            persist();
            return true;
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    JSONArray publicProfiles() {
        JSONArray result = new JSONArray();
        televisions.keys().forEachRemaining(ip -> {
            try {
                result.put(new JSONObject().put("ip", ip).put("name", field(ip, "name")));
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        });
        return result;
    }

    int sensitivity(String key) {
        return Math.max(40, Math.min(250, preferences.getInt(key, "wheel-speed".equals(key) ? 85 : 100)));
    }

    boolean shakeEnabled() { return preferences.getBoolean("shake-aim", false); }
    int aimIdleSeconds() { return Math.max(2, Math.min(20, preferences.getInt("aim-idle-seconds", 8))); }
    void aimIdleSeconds(int seconds) {
        if (seconds >= 2 && seconds <= 20) preferences.edit().putInt("aim-idle-seconds", seconds).apply();
    }

    String buttonMode(boolean hasIr) { return RemoteButtons.mode(preferences.getString("button-mode", ""), hasIr); }
    void buttonMode(String value) {
        if ("ir".equals(value) || "wifi".equals(value)) preferences.edit().putString("button-mode", value).apply();
    }

    String shakeStrength() {
        String value = preferences.getString("shake-strength", "balanced");
        return "gentle".equals(value) || "firm".equals(value) ? value : "balanced";
    }

    void shakeStrength(String value) {
        if ("gentle".equals(value) || "balanced".equals(value) || "firm".equals(value))
            preferences.edit().putString("shake-strength", value).apply();
    }

    String micMode() { return "offline".equals(preferences.getString("mic-mode", "dictation")) ? "offline" : "dictation"; }

    void micMode(String mode) { preferences.edit().putString("mic-mode", "offline".equals(mode) ? "offline" : "dictation").apply(); }

    void shakeEnabled(boolean enabled) { preferences.edit().putBoolean("shake-aim", enabled).apply(); }

    void sensitivity(String key, int value) {
        preferences.edit().putInt(key, Math.max(40, Math.min(250, value))).apply();
    }

    private void persist() {
        preferences.edit().putString("televisions", televisions.toString())
                .putString("selected-tv", selected).apply();
    }
}
