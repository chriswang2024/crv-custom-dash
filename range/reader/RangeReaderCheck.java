package com.crv.dash.rangebridge;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;

/** Checks the reader's own grant and Honda connection before a Dashi client is added. */
public final class RangeReaderCheck extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        Context target = getTargetContext();
        boolean granted = target.checkPermission(HondaRangeSource.VEHICLE_PERMISSION,
                Process.myPid(), Process.myUid()) == PackageManager.PERMISSION_GRANTED;
        Bundle result = new Bundle();
        result.putString("reader", target.getPackageName());
        result.putInt("uid", Process.myUid());
        result.putString("vehiclePermission", granted ? "granted" : "denied");
        if (!granted) {
            finish(Activity.RESULT_CANCELED, result);
            return;
        }

        HondaRangeSource source = new HondaRangeSource(target);
        RangeValue value = RangeValue.UNAVAILABLE;
        boolean connected = false;
        try {
            runOnMainSync(source::start);
            long deadline = SystemClock.elapsedRealtime() + 8000;
            while (SystemClock.elapsedRealtime() < deadline) {
                HondaRangeSource.Connection connection = source.connection();
                if (connection != null) {
                    connected = true;
                    value = connection.read();
                    if (value.isValid() && source.connection() == connection) break;
                    value = RangeValue.UNAVAILABLE;
                }
                SystemClock.sleep(250);
            }
        } finally {
            runOnMainSync(source::stop);
        }
        result.putString("hondaBinder", connected ? "connected" : "unavailable");
        result.putString("range", value.isValid() ? value.distance
                + (value.unit == RangeValue.MILES ? " mi" : " km") : "unavailable");
        finish(value.isValid() ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }
}
