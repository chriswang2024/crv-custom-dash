package com.crv.dash;

import android.content.Context;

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
    private static final String KEY_POPUPS = "dash_feedback";
    private static final String KEY_RANGE = "show_vehicle_range";
    private static final String KEY_RANGE_POSITION = "vehicle_range_position";
    private static final String KEY_BUBBLES = "head_unit_bubbles";
    private static final String KEY_CLIMATE = "climate_screen";
    private static final String KEY_JAM_QR = "spotify_jam_qr";
    private static final String KEY_PASSENGER = "climate_passenger", KEY_DRIVER = "climate_driver";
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

    static RangePlacement rangePlacement(Context context) {
        String key = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(KEY_RANGE_POSITION, "");
        for (RangePlacement placement : RangePlacement.values()) {
            if (placement.name().equals(key)) return placement;
        }
        return RangePlacement.BOTTOM_RIGHT;
    }

    static void setRangePlacement(Context context, RangePlacement placement) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(KEY_RANGE_POSITION, placement.name()).apply();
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

    /** Off until chosen: it draws over the factory climate screen, so that is the owner's decision. */
    static boolean climate(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_CLIMATE, false);
    }

    static void setClimate(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_CLIMATE, enabled).apply();
    }

    static boolean jamQr(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_JAM_QR, true);
    }

    static void setJamQr(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_JAM_QR, enabled).apply();
    }

    /** The temperatures last heard, as {passenger, driver}. Both null before any. The car only sends changes. */
    static String[] temperatures(Context context) {
        android.content.SharedPreferences saved = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        return new String[] {saved.getString(KEY_PASSENGER, null), saved.getString(KEY_DRIVER, null)};
    }

    static void setTemperatures(Context context, String passenger, String driver) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putString(KEY_PASSENGER, passenger).putString(KEY_DRIVER, driver).apply();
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
                || climate(context) || jamQr(context);
    }
}
