package com.crv.dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/** Factory entry points available to an ordinary app on the Honda head unit. */
final class LauncherPlatform implements ServiceConnection {
    static final String HONDA_APP = "com.mitsubishielectric.ada.app.";
    static final String FACTORY_HOME = HONDA_APP + "dalauncher";
    static final int UNKNOWN = -1, DISCONNECTED = 0, CARPLAY = 1, ANDROID_AUTO = 2;

    private static final String TAG = "DashiHome";
    private static final String AV_PLAYER = HONDA_APP + "avplayer";
    private static final String AV_CONTROL = AV_PLAYER + ".service.AvPlayerControlService";
    private static final String SOURCE_POPUP = AV_PLAYER + ".SOURCE_POPUP";
    private static final String PHONE_PACKAGE = "com.mitsubishielectric.ada.appservice.phonecoordination";
    private static final String PHONE_INTERFACE = PHONE_PACKAGE + ".IPhoneCoordinationApService";

    private final Context context;
    private boolean bound;
    private volatile PhoneService phone;

    LauncherPlatform(Context context) {
        this.context = context;
    }

    static String projectionLabel(int type) {
        if (type == CARPLAY) return "CarPlay";
        if (type == ANDROID_AUTO) return "Android Auto";
        return "Smartphone Connection";
    }

    static Intent factoryActivity(String pkg, String activity) {
        String name = activity.startsWith(".") ? pkg + activity : activity;
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(pkg, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static Intent factoryHome() {
        return new Intent(Intent.ACTION_MAIN).setClassName(FACTORY_HOME, FACTORY_HOME + ".Launcher")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    void showHeader() {
        // The Home header type also gives SystemUI the context it needs for native interrupts.
        try {
            Class<?> type = Class.forName(HONDA_APP + "headerservice.HeaderControlApService");
            Object header = type.getConstructor(Context.class).newInstance(context);
            type.getMethod("setHeaderType", int.class).invoke(header, 1); // TYPE_FUNCTIONTOP_NONAUDIO
            type.getMethod("setHeaderLayout", int.class).invoke(header, 0); // LAYOUT_SCREEN_NAME
            type.getMethod("setHeaderPartsInt", int[].class, int[].class)
                    .invoke(header, new int[] {0}, new int[] {7}); // ICON_FUNCTION_HOME
            type.getMethod("showHeader").invoke(header);
        } catch (ClassNotFoundException absent) {
            // The preview also runs on Android devices without Honda SystemUI.
        } catch (Exception | LinkageError error) {
            Log.w(TAG, "Could not request the Honda home header", error);
        }
    }

    boolean openSource() {
        Intent intent = new Intent(SOURCE_POPUP).setClassName(AV_PLAYER, AV_CONTROL);
        if (context.getPackageManager().resolveService(intent, 0) == null) return false;
        try {
            return context.startService(intent) != null;
        } catch (SecurityException protectedService) {
            // On Honda this entry point is reserved for system callers. The rooted head unit can send
            // the same fixed service request as the factory Source button.
            return openSourceAsRoot();
        }
    }

    private static boolean openSourceAsRoot() {
        Process request = null;
        try {
            request = new ProcessBuilder("/system/xbin/su", "-c",
                    "/system/bin/am startservice -a " + SOURCE_POPUP + " -n " + AV_PLAYER + "/" + AV_CONTROL)
                    .redirectErrorStream(true).start();
            boolean failed = false;
            try (BufferedReader output = new BufferedReader(new InputStreamReader(request.getInputStream()))) {
                String line;
                while ((line = output.readLine()) != null) {
                    failed |= line.contains("Error:") || line.contains("Exception") || line.contains("denied");
                }
            }
            return request.waitFor() == 0 && !failed;
        } catch (IOException error) {
            Log.w(TAG, "Could not request the Honda audio source popup", error);
            return false;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (request != null) request.destroy();
        }
    }

    void start() {
        if (bound) return;
        Intent intent = new Intent(PHONE_INTERFACE);
        intent.setClassName(PHONE_PACKAGE, PHONE_PACKAGE + ".PhoneCoordinationApService");
        try {
            bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE);
        } catch (SecurityException error) {
            Log.w(TAG, "Honda phone service refused the connection", error);
        }
    }

    void stop() {
        phone = null;
        if (bound) {
            bound = false;
            context.unbindService(this);
        }
    }

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (!bound) return;
        try {
            phone = new PhoneService(binder);
        } catch (Exception | LinkageError error) {
            Log.w(TAG, "Honda phone library unavailable", error);
        }
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        phone = null;
    }

    int projection() {
        PhoneService service = phone;
        if (service == null) return UNKNOWN;
        try {
            return service.projection();
        } catch (Exception error) {
            Log.w(TAG, "Could not read phone projection state", error);
            return UNKNOWN;
        }
    }

    boolean launchProjection() {
        PhoneService service = phone;
        if (service == null) return false;
        try {
            int type = service.projection();
            return type > 0 && (Integer) service.canLaunch.invoke(service.remote, type) == 1
                    && phone == service && (Integer) service.launch.invoke(service.remote, type) == 0;
        } catch (Exception error) {
            Log.w(TAG, "Could not open phone projection", error);
            return false;
        }
    }

    private static final class PhoneService {
        final Object remote;
        final Method state, type, connection, extra, canLaunch, launch;

        PhoneService(IBinder binder) throws Exception {
            Class<?> api = Class.forName(PHONE_INTERFACE);
            Class<?> stub = Class.forName(PHONE_INTERFACE + "$Stub");
            remote = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
            state = api.getMethod("getSmartPhoneState");
            Class<?> info = state.getReturnType();
            type = info.getMethod("getType");
            connection = info.getMethod("getState");
            extra = info.getMethod("getAddInfo");
            canLaunch = api.getMethod("canLaunchSmartphoneFunction", int.class);
            launch = api.getMethod("launchSmartphoneFunction", int.class);
        }

        int projection() throws Exception {
            Object info = state.invoke(remote);
            if (info == null) return DISCONNECTED;
            int kind = (Integer) type.invoke(info);
            int status = (Integer) connection.invoke(info);
            // The launcher shows Android Auto during its wireless reconnect state as well.
            if (kind == ANDROID_AUTO && (status == 7 || status == 2 && (Integer) extra.invoke(info) == 2)) {
                return ANDROID_AUTO;
            }
            return kind == CARPLAY && status == 7 ? CARPLAY : DISCONNECTED;
        }
    }
}
