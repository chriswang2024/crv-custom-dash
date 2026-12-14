package com.crv.dash;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the background card service when the head unit finishes booting, if the card is enabled. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        IgnitionReader.append(System.currentTimeMillis() + " boot " + intent.getAction()
                + " enabled=" + CardSettings.isEnabled(context));
        if (CardSettings.isEnabled(context)) {
            context.startService(new Intent(context, CardService.class));
        }
    }
}
