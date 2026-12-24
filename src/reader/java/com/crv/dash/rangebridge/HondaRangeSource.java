package com.crv.dash.rangebridge;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

final class HondaRangeSource {
    private static final String TAG = "DashiRangeBridge";
    private static final String PACKAGE = "com.mitsubishielectric.ada.appservice.vehiclecoordination";
    private static final String ECO_ACTION = PACKAGE + ".IEcoAndTripInformationManager";
    static final String VEHICLE_PERMISSION = "com.mitsubishielectric.ada.permission.VEHICLE_RW";

    private final Context context;
    private boolean bound;
    private volatile Connection current;
    private final ServiceConnection service = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound) return;
            try {
                current = new Connection(binder);
            } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException |
                    InvocationTargetException | RuntimeException | LinkageError error) {
                Log.w(TAG, "Honda range interface unavailable", error);
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            current = null;
        }
    };

    HondaRangeSource(Context context) {
        this.context = context;
    }

    void start() {
        if (context.checkPermission(VEHICLE_PERMISSION, Process.myPid(), Process.myUid())
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Honda has not granted VEHICLE_RW to the range reader");
            return;
        }
        try {
            // The action selects the Eco binder on Honda's multiplexed service.
            bound = context.bindService(new Intent(ECO_ACTION).setPackage(PACKAGE), service,
                    Context.BIND_AUTO_CREATE);
            if (!bound) Log.w(TAG, "Honda Eco service unavailable");
        } catch (SecurityException error) {
            Log.w(TAG, "Honda Eco service denied the range reader", error);
        }
    }

    void stop() {
        current = null;
        if (bound) {
            bound = false;
            context.unbindService(service);
        }
    }

    Connection connection() {
        return current;
    }

    static final class Connection {
        private final Object remote;
        private final Method readRange;
        private final Method readConnection;
        private final Method readDistance;
        private final Method readUnit;
        private boolean failureLogged;

        Connection(IBinder binder) throws ClassNotFoundException, NoSuchMethodException,
                IllegalAccessException, InvocationTargetException {
            Class<?> stub = Class.forName(ECO_ACTION + "$Stub");
            remote = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            readRange = Class.forName(ECO_ACTION).getMethod("getDistanceToEmpty");
            Class<?> value = readRange.getReturnType();
            readConnection = value.getMethod("getConnectionStatus");
            readDistance = value.getMethod("getDistanceToEmpty");
            readUnit = value.getMethod("getUnit");
        }

        RangeValue read() {
            try {
                Object value = readRange.invoke(remote);
                if (value == null) return RangeValue.UNAVAILABLE;
                return RangeValue.fromHonda(((Number) readConnection.invoke(value)).intValue(),
                        ((Number) readDistance.invoke(value)).intValue(),
                        ((Number) readUnit.invoke(value)).intValue());
            } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
                if (!failureLogged) {
                    failureLogged = true;
                    Log.w(TAG, "Honda did not return a range reading", error);
                }
                return RangeValue.UNAVAILABLE;
            }
        }
    }
}
