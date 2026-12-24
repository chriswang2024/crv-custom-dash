package com.crv.dash.rangebridge;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

public final class RangeBridgeService extends Service {
    private static final long SAMPLE_INTERVAL_MS = 2000;
    private static final long SAMPLE_MAX_AGE_MS = 5000;

    private HondaRangeSource source;
    private HandlerThread worker;
    private Handler sampler;
    private volatile Sample latest;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            HondaRangeSource.Connection connection = source.connection();
            long started = SystemClock.elapsedRealtime();
            latest = connection == null ? null : new Sample(connection, connection.read(), started);
            sampler.postDelayed(this, SAMPLE_INTERVAL_MS);
        }
    };

    private final Binder api = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code != RangeApi.GET_LATEST || reply == null) {
                return super.onTransact(code, data, reply, flags);
            }
            data.enforceInterface(RangeApi.DESCRIPTOR);
            enforceDashiCaller();
            RangeValue value = freshValue();
            reply.writeNoException();
            reply.writeInt(value.isValid() ? 1 : 0);
            reply.writeInt(value.distance);
            reply.writeInt(value.unit);
            return true;
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        source = new HondaRangeSource(this);
        source.start();
        worker = new HandlerThread("honda-range");
        worker.start();
        sampler = new Handler(worker.getLooper());
        sampler.post(poll);
    }

    @Override public IBinder onBind(Intent intent) {
        return api;
    }

    @Override public void onDestroy() {
        sampler.removeCallbacks(poll);
        worker.quit();
        source.stop();
        latest = null;
        super.onDestroy();
    }

    /**
     * The only gate: the caller must be Dashi, signed like this reader. No Android permission is used, because
     * Android would only grant one to a Dashi installed after the reader.
     */
    private void enforceDashiCaller() {
        PackageManager packages = getPackageManager();
        try {
            int dashiUid = packages.getApplicationInfo(RangeApi.DASHI_PACKAGE, 0).uid;
            if (Binder.getCallingUid() == dashiUid && packages.checkSignatures(
                    RangeApi.DASHI_PACKAGE, getPackageName()) == PackageManager.SIGNATURE_MATCH) {
                return;
            }
        } catch (PackageManager.NameNotFoundException missing) {
            throw new SecurityException("Dashi is unavailable");
        }
        throw new SecurityException("Range is available to the matching Dashi app only");
    }

    private RangeValue freshValue() {
        Sample sample = latest;
        if (sample == null || sample.connection != source.connection()
                || SystemClock.elapsedRealtime() - sample.sampledAt >= SAMPLE_MAX_AGE_MS) {
            return RangeValue.UNAVAILABLE;
        }
        return sample.value;
    }

    private static final class Sample {
        final HondaRangeSource.Connection connection;
        final RangeValue value;
        final long sampledAt;

        Sample(HondaRangeSource.Connection connection, RangeValue value, long sampledAt) {
            this.connection = connection;
            this.value = value;
            this.sampledAt = sampledAt;
        }
    }
}
