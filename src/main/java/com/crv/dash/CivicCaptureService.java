package com.crv.dash;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Keeps a timed capture alive if the tester leaves Dashi and the head unit is low on memory. */
public final class CivicCaptureService extends Service {
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!CivicDiagnostics.get(this).running()) stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
