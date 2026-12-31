package com.crv.dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

/**
 * Observes the factory cluster page and interruptions. Uses only status notifications. The head
 * unit sends an initial status on registration. Start and stop on the main thread each ignition.
 */
final class ClusterPageReader {
    private static final String TAG = "ClusterPage";
    private static final String PACKAGE = "com.mitsubishielectric.ada.appservice.strgsw";
    private static final String SERVICE = PACKAGE + ".IStrgSwApService";
    private static final String CALLBACK = PACKAGE + ".IStrgSwStatusApServiceListener";
    // MY16ADA StrgSWLib: registerStrgSwStatusCallback, unregisterStrgSwStatusCallback and
    // onNotifyStrgSwStatus. The other listeners in this service handle actual button routing.
    private static final int REGISTER = 3, UNREGISTER = 4, NOTIFY = 1;
    private static final int NAVIGATION = 67, NONE = 63;
    private static final long RETRY_MS = 15_000;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable onChange;
    private Connection connection;
    private long retryAt;
    private volatile Status status;

    ClusterPageReader(Context context, Runnable onChange) {
        this.context = context.getApplicationContext();
        this.onChange = onChange;
    }

    /** Called every tick while the card is on. Retries a refused connection or registration after a while. */
    void start() {
        if (connection != null && (connection.service == null || connection.listener != null)) return;
        long now = SystemClock.elapsedRealtime();
        if (now < retryAt) return;
        retryAt = now + RETRY_MS;
        if (connection != null) {
            connection.register();
            return;
        }
        Connection next = new Connection();
        Intent intent = new Intent(SERVICE).setClassName(PACKAGE, PACKAGE + ".StrgSwApService");
        try {
            if (context.bindService(intent, next, Context.BIND_AUTO_CREATE)) connection = next;
            else {
                context.unbindService(next);
                Log.w(TAG, "Instrument cluster status service unavailable");
            }
        } catch (SecurityException error) {
            Log.w(TAG, "Instrument cluster status service denied access", error);
        }
    }

    void stop() {
        Connection previous = connection;
        connection = null;
        status = null;
        retryAt = 0;
        if (previous == null) return;
        if (previous.listener != null) previous.listener.subscribe(UNREGISTER);
        context.unbindService(previous);
    }

    boolean isPageKnown() {
        Status s = status;
        return s != null && s.page > 0 && s.page != NONE && s.service.isBinderAlive();
    }

    // The service is still healthy during the transient NONE page between two pages.
    boolean hasStatusConnection() {
        Status s = status;
        return s != null && s.service.isBinderAlive();
    }

    boolean isNavigation() {
        Status s = status;
        return s != null && s.isNavigation();
    }

    /** Also wait out a factory popup before restarting the display service. */
    boolean isClear() {
        Status s = status;
        return s != null && s.info == 0 && s.isNavigation();
    }

    private static final class Status {
        final IBinder service;
        final int page, interrupt, info;

        Status(IBinder service, Parcel data) {
            this.service = service;
            // StrgSwStatusData.writeToParcel writes twelve ints. Only three are relevant here.
            data.readInt(); // source feedback
            page = data.readInt();
            interrupt = data.readInt();
            data.readInt(); // default content request
            data.readInt(); // icon request
            info = data.readInt();
        }

        boolean isNavigation() {
            return page == NAVIGATION && interrupt == 0 && service.isBinderAlive();
        }
    }

    private void update(Status next) {
        Status last = status;
        if (next == null && last == null) return;
        if (last != null && next != null && last.service == next.service && last.page == next.page
                && last.interrupt == next.interrupt && last.info == next.info) return;
        status = next;
        Log.i(TAG, next == null ? "Page unknown" : "page=" + next.page
                + " interrupt=" + next.interrupt + " info=" + next.info);
        onChange.run();
    }

    private final class Connection implements ServiceConnection {
        IBinder service;
        Listener listener;

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (this != connection) return;
            service = binder;
            register();
        }

        void register() {
            listener = new Listener(service);
            if (!listener.subscribe(REGISTER)) listener = null;
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            if (this != connection) return;
            service = null;
            listener = null;
            update(null);
        }
    }

    private final class Listener extends Binder {
        private final IBinder service;

        Listener(IBinder service) {
            this.service = service;
            attachInterface(null, CALLBACK);
        }

        boolean subscribe(int code) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SERVICE);
                data.writeStrongBinder(this);
                if (!service.transact(code, data, reply, 0)) return false;
                reply.readException();
                Log.i(TAG, "Status transaction " + code + " returned " + reply.readInt());
                return true; // Eligibility still requires an actual status callback.
            } catch (RemoteException | RuntimeException error) {
                Log.w(TAG, "Status transaction " + code + " failed", error);
                return false;
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code != NOTIFY) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(CALLBACK);
            // A null or unfamiliar status packet must invalidate a previously clear page.
            Status next = data.dataAvail() == 13 * 4 && data.readInt() == 1
                    ? new Status(service, data) : null;
            main.post(() -> {
                // A one-way notification may outlive its ignition cycle or binder connection.
                if (connection != null && connection.listener == this) update(next);
            });
            return true;
        }
    }
}
