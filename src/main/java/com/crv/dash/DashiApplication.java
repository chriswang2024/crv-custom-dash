package com.crv.dash;

import android.app.Application;

/** Keeps the latest Honda header values while Dashi's process is running. */
public final class DashiApplication extends Application {
    LauncherHeaderStatus header;

    @Override public void onCreate() {
        super.onCreate();
        header = new LauncherHeaderStatus(this);
    }
}
