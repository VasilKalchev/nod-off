package io.github.vasilkalchev.nodoff;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/**
 * Three timers, all counted from the last remote button press:
 * - offAfter: IdleService puts the TV to sleep (-1 = disabled).
 * - warning: IdleService shows its countdown this long before offAfter.
 * - backstop: Android's own inattentive sleep ("attentive_timeout") fires this long after
 *   offAfter, in case IdleService is not running (-1 = no backstop).
 * Stored in device-protected prefs, readable before the user unlocks at boot.
 */
final class Config {
    static final String KEY = "attentive_timeout";
    static final long MIN = 60_000;
    private static final long DEFAULT_WARNING = 2 * MIN;
    private static final long DEFAULT_BACKSTOP = 5 * MIN;
    /** Countdown lengths offered; only those shorter than offAfter can be chosen. */
    static final long[] WARNINGS = {15_000, 30_000, MIN, 2 * MIN, 3 * MIN, 5 * MIN, 10 * MIN};
    private static final String P_OFF = "off_after_ms", P_WARN = "warning_ms", P_BACK = "backstop_ms";

    private Config() {}

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("config", Context.MODE_PRIVATE);
    }

    static long offAfter(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.contains(P_OFF)) { // v4 and older kept it only in attentive_timeout, minus 5 min
            long v = Settings.Secure.getLong(c.getContentResolver(), KEY, -1);
            return v > DEFAULT_BACKSTOP ? v - DEFAULT_BACKSTOP : -1;
        }
        return p.getLong(P_OFF, -1);
    }

    static long warning(Context c) {
        return prefs(c).getLong(P_WARN, DEFAULT_WARNING);
    }

    static long backstop(Context c) {
        return prefs(c).getLong(P_BACK, DEFAULT_BACKSTOP);
    }

    /** Sound sets, made by tools/make_chime.py: index 0 is Off, set i uses entry i - 1. */
    static final String[] SOUND_LABELS = {"Off", "Chime", "Marimba", "Sleepy"};
    static final int[] START_SOUNDS = {R.raw.chime_start, R.raw.marimba_start, R.raw.sleepy_start};
    static final int[] END_SOUNDS = {R.raw.chime_end, R.raw.marimba_end, R.raw.sleepy_end};

    /** The sound set IdleService plays (0 = off); v10 and older stored only on/off. */
    static int sound(Context c) {
        SharedPreferences p = prefs(c);
        int set = p.contains("sound_set") ? p.getInt("sound_set", 1) : p.getBoolean("sound", true) ? 1 : 0;
        return set >= 0 && set < SOUND_LABELS.length ? set : 1;
    }

    static void setSound(Context c, int set) {
        prefs(c).edit().putInt("sound_set", set).commit();
    }

    static final long[] FINALS = {5_000, 10_000, 15_000, 20_000, 30_000, MIN};
    static final String[] POSITIONS = {"Top right", "Top left", "Top centre", "Bottom right", "Bottom left"};
    static final String[] SIZES = {"Small", "Medium", "Large"};
    /** Colour themes, see Ui.THEMES. */
    static final String[] THEMES = {"Night", "Graphite", "Forest", "Plum", "Ember"};
    /** Popup scale per size; Large is the v9-v13 popup. */
    static final float[] SCALES = {0.7f, 0.85f, 1f};
    static final long[] OPACITIES = {20, 30, 40, 50, 60, 70, 80, 90, 100};

    /** Whether the screen fades to black over the final seconds. */
    static boolean dims(Context c) { return prefs(c).getBoolean("dims", true); }
    /** How long before the end the screen starts fading to black (0: no fade). */
    static long fade(Context c) { return dims(c) ? finalMs(c) : 0; }
    /**
     * The final seconds: from this much time left the second sound plays, the popup turns
     * orange and, if ticking is on, a tick plays every second.
     */
    static long finalMs(Context c) {
        long v = prefs(c).getLong("final_ms", 10_000);
        return v > 0 ? v : 10_000;
    }
    static boolean ticking(Context c) { return prefs(c).getBoolean("ticking", false); }
    static int position(Context c) { return clamp(prefs(c).getInt("position", 0), POSITIONS.length); }
    static int theme(Context c) { return clamp(prefs(c).getInt("theme", 0), THEMES.length); }
    static int size(Context c) { return clamp(prefs(c).getInt("size", 0), SIZES.length); }
    /** Popup background opacity, percent. */
    static int opacity(Context c) { return prefs(c).getInt("opacity", 60); }

    static void setDims(Context c, boolean on) { prefs(c).edit().putBoolean("dims", on).commit(); }
    static void setFinal(Context c, long ms) { prefs(c).edit().putLong("final_ms", ms).commit(); }
    static void setTicking(Context c, boolean on) { prefs(c).edit().putBoolean("ticking", on).commit(); }
    static void setPosition(Context c, int i) { prefs(c).edit().putInt("position", i).commit(); }
    static void setTheme(Context c, int i) { prefs(c).edit().putInt("theme", i).commit(); }
    static void setSize(Context c, int i) { prefs(c).edit().putInt("size", i).commit(); }
    static void setOpacity(Context c, int pct) { prefs(c).edit().putInt("opacity", pct).commit(); }

    private static int clamp(int i, int n) {
        return i >= 0 && i < n ? i : 0;
    }

    static void setOffAfter(Context c, long ms) {
        save(c, ms, warning(c), backstop(c));
    }

    static void setWarning(Context c, long ms) {
        save(c, offAfter(c), ms, backstop(c));
    }

    static void setBackstop(Context c, long ms) {
        save(c, offAfter(c), warning(c), ms);
    }

    /** Writes the prefs and the matching Android backstop. Throws without WRITE_SECURE_SETTINGS. */
    private static void save(Context c, long off, long warn, long back) {
        if (off > 0 && warn >= off) { // a countdown as long as the idle time would start at once
            for (long w : WARNINGS) if (w < off) warn = w;
        }
        long attentive = off > 0 && back > 0 ? off + back : -1;
        Settings.Secure.putLong(c.getContentResolver(), KEY, attentive);
        prefs(c).edit().putLong(P_OFF, off).putLong(P_WARN, warn).putLong(P_BACK, back).commit();
        IdleService s = IdleService.instance;
        if (s != null) s.configChanged();
    }

    static String serviceId(Context c) {
        return new ComponentName(c, IdleService.class).flattenToString();
    }

    static boolean serviceEnabled(Context c) {
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list == null) return false;
        ComponentName me = new ComponentName(c, IdleService.class);
        for (String s : list.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(s))) return true;
        }
        return false;
    }

    /** Adds IdleService to the enabled accessibility services, keeping the others. */
    static void enableService(Context c) {
        if (serviceEnabled(c)) return;
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String id = serviceId(c);
        list = (list == null || list.isEmpty()) ? id : list + ":" + id;
        Settings.Secure.putString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list);
        Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
    }

    /**
     * Removes IdleService from the enabled accessibility services. Android does not rebind a
     * service it saw die (force stop, TCL's TGuard); disabling and enabling it again does.
     */
    static void disableService(Context c) {
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list == null) return;
        ComponentName me = new ComponentName(c, IdleService.class);
        StringBuilder keep = new StringBuilder();
        for (String s : list.split(":")) {
            if (s.isEmpty() || me.equals(ComponentName.unflattenFromString(s))) continue;
            if (keep.length() > 0) keep.append(':');
            keep.append(s);
        }
        Settings.Secure.putString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, keep.toString());
    }

    /** 3630000 -> "1 h 30 s", 5400000 -> "1 h 30 min". */
    static String duration(long ms) {
        long s = ms / 1000, h = s / 3600, m = s % 3600 / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(" h");
        if (m > 0) b.append(b.length() > 0 ? " " : "").append(m).append(" min");
        if (sec > 0 || b.length() == 0) b.append(b.length() > 0 ? " " : "").append(sec).append(" s");
        return b.toString();
    }

    /** Idle time for the settings screen: 52000 -> "52 s", 845000 -> "14 min". */
    static String approx(long ms) {
        return ms < MIN ? Math.max(0, ms) / 1000 + " s" : duration(ms - ms % MIN);
    }

    /** For TalkBack: 120000 -> "2 minutes", 90000 -> "1 minute 30 seconds". */
    static String spoken(long ms) {
        long s = Math.max(0, ms) / 1000, m = s / 60, sec = s % 60;
        String out = m > 0 ? m + (m == 1 ? " minute" : " minutes") : "";
        if (sec > 0 || m == 0) out += (out.isEmpty() ? "" : " ") + sec + (sec == 1 ? " second" : " seconds");
        return out;
    }

    /** 75000 -> "1:15", 3725000 -> "1:02:05". */
    static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }
}
