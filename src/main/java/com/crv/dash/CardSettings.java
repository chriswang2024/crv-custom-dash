package com.crv.dash;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Independent startup choices, stored in the head unit's private app data.
 *
 * An update installs over the app (pm install -r), which keeps this data, so every choice survives it. That holds
 * only while the file name, the keys and their types stay as they are: renaming one, or changing its type, silently
 * resets that choice to its default for everyone who updates. Add a new key instead, and read the old one as the
 * fallback.
 */
final class CardSettings {
    private static final String PREFERENCES = "crv-dash";
    private static final String KEY_ENABLED = "card_enabled";
    private static final String KEY_WIRELESS = "wireless_carplay";
    private static final String KEY_LOUDNESS = "dynamic_loudness";
    private static final String KEY_LOUDNESS_PRESET = "dynamic_loudness_preset";
    private static final String KEY_EQ = "custom_eq";
    private static final String KEY_EQ_GAIN = "custom_eq_half_db_";
    private static final String KEY_EQ_PRESET = "custom_eq_preset";
    static final int[] EQ_FREQUENCIES = {40, 63, 100, 160, 315, 1000, 3000, 8000};
    static final int EQ_MAX_STEPS = 12;
    private static final String KEY_POPUPS = "dash_feedback";
    private static final String KEY_RANGE = "show_vehicle_range";
    private static final String KEY_BUBBLES = "head_unit_bubbles";
    private static final String KEY_JAM_QR = "spotify_jam_qr";
    private static final String KEY_AUTO_UPDATE = "auto_update";
    private static final String KEY_LAST_CHECK = "auto_update_checked";
    private static final String KEY_SETUP_SEEN = "setup_seen";
    private static final String KEY_SETUP_RESULT = "setup_result";
    private static final String KEY_DIAGNOSTICS = "diagnostic_logs";
    private static final String KEY_LOG_SALT = "log_salt";

    private CardSettings() {
    }

    static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, enabled).apply();
    }

    static boolean wireless(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_WIRELESS, false);
    }

    static void setWireless(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_WIRELESS, enabled).apply();
    }

    static boolean loudness(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_LOUDNESS, false);
    }

    static void setLoudness(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_LOUDNESS, enabled).apply();
    }

    static int loudnessPreset(Context context) {
        int preset = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getInt(KEY_LOUDNESS_PRESET, LoudnessControl.MED);
        return preset >= LoudnessControl.LOW && preset <= LoudnessControl.EXTRA_HIGH ? preset : LoudnessControl.MED;
    }

    static void setLoudnessPreset(Context context, int preset) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putInt(KEY_LOUDNESS_PRESET, preset).apply();
    }

    static boolean equalizer(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_EQ, false);
    }

    static void setEqualizer(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_EQ, enabled).apply();
    }

    static EqualizerPreset equalizerPreset(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY_EQ_PRESET, "");
        for (EqualizerPreset preset : EqualizerPreset.values()) {
            if (preset.name().equals(saved)) return preset;
        }
        // Builds without presets stored the curve directly under these keys.
        for (int hz : EQ_FREQUENCIES) {
            if (prefs.getInt(KEY_EQ_GAIN + hz, 0) != 0) return EqualizerPreset.CUSTOM;
        }
        return EqualizerPreset.FLAT;
    }

    static void setEqualizerPreset(Context context, EqualizerPreset preset) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(KEY_EQ_PRESET, preset.name()).apply();
    }

    static int[] equalizerGains(Context context) {
        return equalizerGains(context, equalizerPreset(context));
    }

    static int[] equalizerGains(Context context, EqualizerPreset preset) {
        if (preset != EqualizerPreset.CUSTOM) return preset.gains();
        SharedPreferences prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        int[] steps = new int[EQ_FREQUENCIES.length];
        for (int i = 0; i < steps.length; i++) {
            int saved = prefs.getInt(KEY_EQ_GAIN + EQ_FREQUENCIES[i], 0);
            steps[i] = Math.max(-EQ_MAX_STEPS, Math.min(EQ_MAX_STEPS, saved));
        }
        return steps;
    }

    static void setCustomEqualizerGains(Context context, int[] gains) {
        SharedPreferences.Editor edit = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(KEY_EQ_PRESET, EqualizerPreset.CUSTOM.name());
        for (int i = 0; i < gains.length; i++) edit.putInt(KEY_EQ_GAIN + EQ_FREQUENCIES[i], gains[i]);
        edit.apply();
    }

    static boolean feedback(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_POPUPS, true);
    }

    static void setFeedback(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_POPUPS, enabled).apply();
    }

    static boolean showRange(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_RANGE, false);
    }

    static void setShowRange(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_RANGE, enabled).apply();
    }

    /**
     * Off until chosen: it switches off part of the factory screen, so that is the owner's decision. When on, the
     * factory climate and volume bar is replaced by Dashi's bubbles while CarPlay is in front.
     */
    static boolean bubbles(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_BUBBLES, false);
    }

    static void setBubbles(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_BUBBLES, enabled).apply();
    }

    static boolean jamQr(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_JAM_QR, true);
    }

    static void setJamQr(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_JAM_QR, enabled).apply();
    }

    /** Off until chosen: the app installs new versions as root, so that is the owner's decision. */
    static boolean autoUpdate(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_UPDATE, false);
    }

    static void setAutoUpdate(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_AUTO_UPDATE, enabled).apply();
    }

    /** When GitHub last answered an automatic check, in wall-clock milliseconds. */
    static long lastAutoUpdateCheck(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getLong(KEY_LAST_CHECK, 0);
    }

    static void setLastAutoUpdateCheck(Context context, long time) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_CHECK, time).apply();
    }

    /** Whether the setup check has been offered, so that it opens by itself only the first time. */
    static boolean setupSeen(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_SETUP_SEEN, false);
    }

    static void setSetupSeen(Context context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_SETUP_SEEN, true).apply();
    }

    /** What the last finished setup check found: 0 never run, 1 all good, 2 something needs attention. */
    static int setupResult(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getInt(KEY_SETUP_RESULT, 0);
    }

    static void setSetupResult(Context context, int result) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putInt(KEY_SETUP_RESULT, result).apply();
    }

    /**
     * On unless switched off: a rolling record of CarPlay and wireless activity kept on the head unit, so that a
     * problem can be diagnosed after it has happened. It does not need the card or wireless to be on.
     */
    static boolean diagnostics(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_DIAGNOSTICS, true);
    }

    static void setDiagnostics(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_DIAGNOSTICS, enabled).apply();
    }

    /** Random text made once per install, so that masked Bluetooth addresses cannot be worked back to the address. */
    static String logSalt(Context context) {
        android.content.SharedPreferences saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String salt = saved.getString(KEY_LOG_SALT, null);
        if (salt == null) {
            salt = Long.toHexString(new java.security.SecureRandom().nextLong());
            saved.edit().putString(KEY_LOG_SALT, salt).apply();
        }
        return salt;
    }

    static boolean needsService(Context context) {
        return isEnabled(context) || wireless(context) || autoUpdate(context) || bubbles(context)
                || jamQr(context) || (LoudnessControl.supported() && (loudness(context) || equalizer(context)));
    }
}
