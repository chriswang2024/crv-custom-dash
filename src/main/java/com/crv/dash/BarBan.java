package com.crv.dash;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Switches the factory climate and volume bar off while Dashi draws its own bubbles, and back on afterwards.
 *
 * The bar belongs to the head unit's SystemUI. Its own header protocol has a "ban interrupts" request that
 * holds the bar back, and a matching cancel. Both are ordinary broadcasts. The factory refuses the ban while
 * an emergency interrupt is showing. Volume, fan and temperature still change as normal, and the header
 * broadcasts that Dashi reads still arrive.
 *
 * If Dashi stops without handing the bar back, the bar would stay off. So the app refreshes a lease file and a
 * small root script (assets/bar/bar_guard.sh) puts the bar back when the lease goes stale. A lease left over
 * from a crash is also undone the next time the service starts.
 */
final class BarBan {
    private static final String TAG = "CrvBarBan";
    private static final String SU = "/system/xbin/su";
    private static final String TOKEN = "dashi";
    private static final int FUNCTION_SET = 6, FUNCTION_CANCEL = 7;
    private static final long REFRESH_MS = 2000;

    private final Context context;
    private final File lease;
    private final File script;
    private boolean active;
    private long nextRefresh;

    BarBan(Context context) {
        this.context = context.getApplicationContext();
        lease = new File(this.context.getFilesDir(), "bar.lease");
        script = new File(this.context.getFilesDir(), "bar_guard.sh");
    }

    boolean isActive() {
        return active;
    }

    /** Called every tick while the bar should stay off. Cheap when nothing has changed. */
    void hold(long now) {
        // The guard hands the bar back and removes the lease if it goes stale, as after a clock change.
        if (active && now >= nextRefresh && !lease.exists()) {
            active = false;
            Log.i(TAG, "The guard restored the factory bar. Holding it back again");
        }
        if (!active) {
            // Cancel first so that a ban is never counted twice, whatever state the head unit was left in.
            send(FUNCTION_CANCEL);
            touch();
            send(FUNCTION_SET);
            active = true;
            nextRefresh = now + REFRESH_MS;
            startGuard();
            Log.i(TAG, "Factory bar held back");
        } else if (now >= nextRefresh) {
            nextRefresh = now + REFRESH_MS;
            touch();
        }
    }

    void release() {
        if (!active) return;
        active = false;
        lease.delete();
        send(FUNCTION_CANCEL);
        Log.i(TAG, "Factory bar restored");
    }

    /** After a crash the lease is still there, and so may be the ban. Hand the bar back. */
    void recover() {
        if (!lease.exists()) return;
        lease.delete();
        send(FUNCTION_CANCEL);
        Log.i(TAG, "Factory bar restored after an unclean stop");
    }

    private void send(int function) {
        context.sendBroadcast(new Intent(HeaderEvent.ACTION)
                .putExtra(HeaderEvent.EXTRA_FUNCTION, new int[] {function})
                .putExtra("key.token", TOKEN));
    }

    private void touch() {
        try {
            if (!lease.createNewFile()) lease.setLastModified(System.currentTimeMillis());
        } catch (IOException error) {
            Log.w(TAG, "Cannot refresh the lease", error);
        }
    }

    private void startGuard() {
        try {
            copyScript();
            final Process process = new ProcessBuilder(SU, "-c", "/system/xbin/busybox setsid /system/bin/sh "
                    + script.getAbsolutePath() + " " + lease.getAbsolutePath() + " </dev/null >/dev/null 2>&1 &")
                    .start();
            new Thread(() -> {
                try {
                    process.waitFor();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    process.destroy();
                }
            }, "bar-guard-su").start();
        } catch (IOException error) {
            // Without root the ban still works. Only the recovery after a crash is lost.
            Log.w(TAG, "The bar guard did not start", error);
        }
    }

    private void copyScript() throws IOException {
        InputStream asset = context.getAssets().open("bar/bar_guard.sh");
        try {
            OutputStream copy = new FileOutputStream(script);
            try {
                byte[] buffer = new byte[1024];
                int count;
                while ((count = asset.read(buffer)) != -1) copy.write(buffer, 0, count);
            } finally {
                copy.close();
            }
        } finally {
            asset.close();
        }
        script.setReadable(true, false);
    }
}
