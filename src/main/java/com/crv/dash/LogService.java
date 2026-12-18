package com.crv.dash;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

/**
 * Hosts the {@link LogRecorder}, apart from {@link CardService}: the record must also cover the minutes when the
 * card is off, the ignition is off or the card's service restarts, because that is when something goes wrong
 * unseen. It runs while "Keep diagnostic logs" is on, which it is unless the owner turns it off.
 */
public final class LogService extends Service {
    private static LogRecorder active;

    /** Starts or stops the service to match the setting. Safe to call whenever the app starts or a setting changes. */
    static void sync(Context context) {
        Intent intent = new Intent(context, LogService.class);
        if (CardSettings.diagnostics(context)) context.startService(intent);
        else context.stopService(intent);
    }

    /** Deletes the stored logs, whether or not the recorder is running. */
    static void clear() {
        LogRecorder recorder;
        synchronized (LogService.class) {
            recorder = active;
        }
        if (recorder != null) recorder.clear();
        else LogRecorder.clearFiles();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!CardSettings.diagnostics(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        synchronized (LogService.class) {
            if (active == null) {
                active = new LogRecorder(this);
                active.start();
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        LogRecorder recorder;
        synchronized (LogService.class) {
            recorder = active;
            active = null;
        }
        if (recorder != null) recorder.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
