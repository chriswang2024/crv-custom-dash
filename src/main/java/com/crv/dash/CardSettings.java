package com.crv.dash;

import android.content.Context;

/** Independent startup choices, stored in the head unit's private app data. */
final class CardSettings {
    private static final String PREFERENCES = "crv-dash";
    private static final String KEY_ENABLED = "card_enabled";
    private static final String KEY_WIRELESS = "wireless_carplay";
    private static final String KEY_POPUPS = "dash_feedback";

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

    static boolean needsService(Context context) {
        return isEnabled(context) || wireless(context);
    }
}
