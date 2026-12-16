package com.crv.dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Listens for ignition-state changes from the factory vehicle-info service and appends each change
 * to a log file, so states can be correlated with the car's ignition position after a power-down.
 */
final class IgnitionReader {
    private static final String TAG = "ClusterIgnition";
    private static final String SERVICE_PACKAGE = "com.mitsubishielectric.ada.appservice.vehicleinfomanager";
    private static final String SERVICE_DESCRIPTOR = SERVICE_PACKAGE + ".IVehicleInfoManagerApService";
    private static final String LISTENER_DESCRIPTOR = SERVICE_PACKAGE + ".IVehicleIgnitionStatusListener";
    // Transaction codes from the unit's IVehicleInfoManagerApService and listener stubs.
    private static final int TRANSACTION_REGISTER_IGNITION = 14;
    private static final int TRANSACTION_UNREGISTER_IGNITION = 15;
    private static final int TRANSACTION_ON_NOTIFY_IGNITION = 1;
    static final File LOG_FILE = new File("/sdcard/crv-dash/ignition.log");

    private final Context context;
    private final Runnable onChange;
    private final Method readProperty = findPropertyReader();
    private final Listener listener = new Listener();
    private boolean bound;
    private volatile IBinder service;
    private volatile int state = -1;
    private int lastFallback = -1;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound) return;
            service = binder;
            register(binder, TRANSACTION_REGISTER_IGNITION);
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            service = null;
            record(-1);
        }
    };

    IgnitionReader(Context context, Runnable onChange) {
        this.context = context.getApplicationContext();
        this.onChange = onChange;
    }

    void start() {
        if (bound) return;
        Intent intent = new Intent(SERVICE_DESCRIPTOR);
        intent.setPackage(SERVICE_PACKAGE);
        try {
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
        } catch (SecurityException error) {
            Log.w(TAG, "Vehicle info service denied access", error);
        }
    }

    void stop() {
        IBinder binder = service;
        service = null;
        if (binder != null) register(binder, TRANSACTION_UNREGISTER_IGNITION);
        if (bound) {
            bound = false;
            context.unbindService(connection);
        }
        state = -1;
    }

    /** Latest ignition value, with the factory power manager as a fallback when callbacks are missing. */
    int state() {
        int notified = state;
        if (notified >= 0) {
            lastFallback = -1;
            return notified;
        }
        String keyOff = property("sys.hmi_service_keyoff");
        int fallback = "1".equals(keyOff) ? 0 : -1;
        if ("0".equals(keyOff) && "1".equals(property("sys.hmi_service_started"))) {
            fallback = 1;
        }
        if (fallback != lastFallback) {
            lastFallback = fallback;
            String message = "ignition power-manager fallback " + fallback;
            Log.i(TAG, message);
            append(System.currentTimeMillis() + " " + message);
        }
        // A Binder notification may have arrived while reading the properties.
        notified = state;
        return notified >= 0 ? notified : fallback;
    }

    private static Method findPropertyReader() {
        try {
            return Class.forName("android.os.SystemProperties").getMethod("get", String.class);
        } catch (ClassNotFoundException | NoSuchMethodException | SecurityException unavailable) {
            return null;
        }
    }

    private String property(String key) {
        if (readProperty == null) return "";
        try {
            return (String) readProperty.invoke(null, key);
        } catch (IllegalAccessException | InvocationTargetException | SecurityException unavailable) {
            return "";
        }
    }

    private void register(IBinder binder, int transaction) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE_DESCRIPTOR);
            data.writeStrongBinder(listener);
            if (binder.transact(transaction, data, reply, 0)) {
                reply.readException();
                Log.i(TAG, "Ignition listener transaction " + transaction + " returned " + reply.readInt());
            }
        } catch (RemoteException | RuntimeException error) {
            Log.w(TAG, "Ignition listener transaction " + transaction + " error", error);
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private void record(int value) {
        if (value == state) return;
        int previous = state;
        state = value;
        onChange.run();
        Log.i(TAG, "ignition " + previous + " -> " + value);
        append(System.currentTimeMillis() + " ignition " + previous + " -> " + value);
    }

    /** Appends one line to the ignition log file on the head unit's shared storage. */
    static void append(String line) {
        try {
            LOG_FILE.getParentFile().mkdirs();
            PrintWriter out = new PrintWriter(new FileWriter(LOG_FILE, true));
            try {
                out.println(line);
            } finally {
                out.close();
            }
        } catch (IOException error) {
            Log.w(TAG, "Could not write ignition log", error);
        }
    }

    /** Server side of IVehicleIgnitionStatusListener, implemented locally so no vendor jar is needed. */
    private final class Listener extends Binder {
        Listener() {
            attachInterface(null, LISTENER_DESCRIPTOR);
        }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(LISTENER_DESCRIPTOR);
                return true;
            }
            if (code != TRANSACTION_ON_NOTIFY_IGNITION) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(LISTENER_DESCRIPTOR);
            record(data.readInt());
            if (reply != null) reply.writeNoException();
            return true;
        }
    }
}
