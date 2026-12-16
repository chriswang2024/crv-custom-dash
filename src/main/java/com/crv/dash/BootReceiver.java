package com.crv.dash;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Wireless can run even with the card disabled. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        IgnitionReader.append(System.currentTimeMillis() + " boot " + intent.getAction()
                + " enabled=" + CardSettings.isEnabled(context));
        if (CardSettings.needsService(context)) {
            context.startService(new Intent(context, CardService.class));
        }
    }
}
