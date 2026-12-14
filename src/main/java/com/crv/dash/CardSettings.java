package com.crv.dash;

import android.content.Context;

/**
 * The on/off setting for the background card. When enabled, the card shows while the car is on and the
 * service starts at boot. When disabled, neither happens. Stored in private preferences; defaults to enabled.
 */
final class CardSettings {
    private static final String PREFERENCES = "crv-dash";
    private static final String KEY_ENABLED = "card_enabled";

    private CardSettings() {
    }

    static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, enabled).apply();
    }
}
