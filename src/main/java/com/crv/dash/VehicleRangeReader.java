package com.crv.dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

/** Reads the optional, same-signer range service. Only its binder calls run on the worker. */
final class VehicleRangeReader {
    private static final String TAG = "CrvRange";
    private static final String PACKAGE = "com.crv.dash.rangebridge";
    private static final String SERVICE = PACKAGE + ".RangeBridgeService";
    private static final String DESCRIPTOR = PACKAGE + ".IRangeReaderV1";
    private static final long RETRY_MS = 15_000;
    private static final long POLL_MS = 2000;
    private static final long MAX_AGE_MS = 4000;

    private final Context context;
    private final Runnable onChange;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::poll;
    private HandlerThread thread;
    private Handler worker;
    private Connection connection;
    private long retryAt;
    private long expiresAt;
    private String range;

    VehicleRangeReader(Context context, Runnable onChange) {
        this.context = context.getApplicationContext();
        this.onChange = onChange;
    }

    void update(boolean enabled) {
        if (!enabled) {
            stop();
        } else if (connection == null && SystemClock.elapsedRealtime() >= retryAt) {
            retryAt = SystemClock.elapsedRealtime() + RETRY_MS;
            if (context.getPackageManager().checkSignatures(context.getPackageName(), PACKAGE)
                    != PackageManager.SIGNATURE_MATCH) return;

            Connection next = new Connection();
            try {
                Intent intent = new Intent().setClassName(PACKAGE, SERVICE);
                if (context.bindService(intent, next, Context.BIND_AUTO_CREATE)) connection = next;
            } catch (SecurityException denied) {
                Log.w(TAG, "Range reader refused the connection", denied);
            }
        }
    }

    private void stop() {
        main.removeCallbacks(poll);
        Connection previous = connection;
        connection = null;
        retryAt = 0;
        if (previous != null) context.unbindService(previous);
        publish(null, 0);
    }

    void close() {
        stop();
        if (thread != null) thread.quit();
    }

    String latest() {
        return SystemClock.elapsedRealtime() < expiresAt ? range : null;
    }

    private void poll() {
        Connection target = connection;
        if (target == null || target.binder == null) return;
        IBinder binder = target.binder;
        worker.post(() -> {
            long started = SystemClock.elapsedRealtime();
            String value = read(binder);
            main.post(() -> {
                if (connection != target || target.binder != binder) return;
                long expiry = started + MAX_AGE_MS;
                publish(SystemClock.elapsedRealtime() < expiry ? value : null, expiry);
                main.postDelayed(poll, POLL_MS);
            });
        });
    }

    private void publish(String value, long expiry) {
        boolean changed = !TextUtils.equals(latest(), value);
        range = value;
        expiresAt = expiry;
        if (changed) onChange.run();
    }

    private static String read(IBinder binder) {
        Parcel request = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            request.writeInterfaceToken(DESCRIPTOR);
            if (!binder.transact(IBinder.FIRST_CALL_TRANSACTION, request, reply, 0)) return null;
            reply.readException();
            if (reply.dataAvail() != 12 || reply.readInt() != 1) return null;
            int distance = reply.readInt();
            int unit = reply.readInt();
            if (distance < 0 || distance > 1610 || (unit != 0 && unit != 1)) return null;
            return distance + (unit == 1 ? " mi" : " km");
        } catch (RemoteException | RuntimeException unavailable) {
            return null;
        } finally {
            request.recycle();
            reply.recycle();
        }
    }

    private final class Connection implements ServiceConnection {
        IBinder binder;

        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            if (connection != this) return;
            binder = service;
            if (thread == null) {
                thread = new HandlerThread("vehicle-range");
                thread.start();
                worker = new Handler(thread.getLooper());
            }
            main.removeCallbacks(poll);
            poll();
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            if (connection != this) return;
            binder = null;
            main.removeCallbacks(poll);
            publish(null, 0);
        }
    }
}
