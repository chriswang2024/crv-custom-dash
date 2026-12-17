package com.crv.dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.crv.dash.LauncherPlatform.HONDA_APP;

/** The standalone Dashi Home workspace. */
public final class LauncherActivity extends Activity {
    private static final String PAGE = "page";
    // Honda omits these from its drawer even when they advertise an Android launcher activity.
    private static final List<String> HONDA_HIDDEN_APPS = Arrays.asList(LauncherPlatform.FACTORY_HOME,
            "com.aha.android.app", "com.honda.hondaappstore", "com.honda.telematics.core",
            "com.honda.displayaudio.navi", "com.yesway.ycarstore.acura", "com.android.browser",
            "com.android.gallery3d", "com.android.quicksearchbox");
    private final Handler main = new Handler();
    private LauncherWorkspace workspace;
    private LauncherHeaderStatus headerStatus;
    private LauncherPlatform platform;
    private SongReader songs;
    private HandlerThread phoneThread, songThread;
    private Handler phoneReader, songReader;
    private AlertDialog appList;
    private volatile int generation;
    private boolean active, openingProjection, openingSource;

    static void showOptions(Activity activity) {
        PackageManager packages = activity.getPackageManager();
        ComponentName home = new ComponentName(activity, activity.getPackageName() + ".DashiHome");
        boolean enabled = packages.getComponentEnabledSetting(home) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        ResolveInfo current = packages.resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY);
        boolean isDefault = current != null && home.getPackageName().equals(current.activityInfo.packageName)
                && home.getClassName().equals(current.activityInfo.name);
        List<String> options = new ArrayList<>();
        options.add(isDefault ? "Open Dashi Home" : "Preview Dashi Home");
        if (!isDefault) options.add("Set Dashi as Home");
        if (enabled) options.add("Restore factory Home");
        new AlertDialog.Builder(activity).setTitle("Dashi Home (experimental)")
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        activity.startActivity(isDefault ? homeIntent() : new Intent(activity, LauncherActivity.class)
                                .setAction(Intent.ACTION_VIEW));
                    } else if (which == 1 && !isDefault) {
                        packages.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                                PackageManager.DONT_KILL_APP);
                        activity.startActivity(homeIntent());
                    } else {
                        packages.clearPackagePreferredActivities(activity.getPackageName());
                        packages.setComponentEnabledSetting(home, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                                PackageManager.DONT_KILL_APP);
                        activity.startActivity(homeIntent());
                    }
                }).show();
    }

    private static Intent homeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Fullscreen hides Android's idle StatusBar for this window. Honda's InterruptHeader has its own window.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        headerStatus = ((DashiApplication) getApplication()).header;
        platform = new LauncherPlatform(this);
        songs = new SongReader(this);
        phoneThread = new HandlerThread("launcher-phone");
        phoneThread.start();
        phoneReader = new Handler(phoneThread.getLooper());
        songThread = new HandlerThread("launcher-song");
        songThread.start();
        songReader = new Handler(songThread.getLooper());
        workspace = new LauncherWorkspace(this, this::open);
        if (saved != null) workspace.setPage(saved.getInt(PAGE, HomeLayout.LAST_PAGE));
        setContentView(workspace);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt(PAGE, workspace.page());
        super.onSaveInstanceState(state);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (appList != null) appList.dismiss();
        if (intent.hasCategory(Intent.CATEGORY_HOME)) workspace.setPage(HomeLayout.LAST_PAGE);
    }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        headerStatus.setListener(workspace);
        platform.start();
        songs.start();
        int current = ++generation;
        pollPhone(phoneReader, current);
        pollSong(songReader, current);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && active) platform.showHeader();
    }

    @Override protected void onPause() {
        active = false;
        openingProjection = openingSource = false;
        headerStatus.setListener(null);
        workspace.clearBubbles();
        generation++;
        phoneReader.removeCallbacksAndMessages(null);
        songReader.removeCallbacksAndMessages(null);
        platform.stop();
        songs.stop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        phoneThread.quit();
        songThread.quit();
        if (appList != null) appList.dismiss();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (workspace.page() != HomeLayout.LAST_PAGE) {
            workspace.setPage(HomeLayout.LAST_PAGE);
        } else if (!getIntent().hasCategory(Intent.CATEGORY_HOME)) {
            finish();
        }
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode != KeyEvent.KEYCODE_MENU) return super.onKeyUp(keyCode, event);
        showApps();
        return true;
    }

    private void pollPhone(Handler reader, int current) {
        reader.post(new Runnable() {
            @Override public void run() {
                if (generation != current) return;
                int type = platform.projection();
                main.post(() -> {
                    if (generation == current) workspace.setProjection(type);
                });
                if (generation == current) reader.postDelayed(this, 1500);
            }
        });
    }

    private void pollSong(Handler reader, int current) {
        reader.post(new Runnable() {
            @Override public void run() {
                if (generation != current) return;
                SongReader.Song song = songs.readWithPaused();
                main.post(() -> {
                    if (generation == current) workspace.setSong(song);
                });
                if (generation == current) reader.postDelayed(this, 2000);
            }
        });
    }

    private void open(int control) {
        switch (control) {
            case HomeLayout.AUDIO:
                startFactory(HONDA_APP + "avplayer", ".activity.AvPlayerMainActivity", "Audio");
                break;
            case HomeLayout.PHONE:
                startFactory(HONDA_APP + "hft", ".HftActivity", "Phone");
                break;
            case HomeLayout.INFO:
                Intent info = LauncherPlatform.factoryActivity(HONDA_APP + "ecotripcomputer", ".EcoTripComputerActivity")
                        .setAction(HONDA_APP + "ecotripcomputer.action.INFO_TOP_SCREEN_DISP");
                launch(info, "Info");
                break;
            case HomeLayout.SETTINGS:
                startFactory(HONDA_APP + "dasettings", ".GroundSettingActivity", "Settings");
                break;
            case HomeLayout.HONDALINK:
                startFactory("com.honda.telematics.core", ".browser.BrowserActivity", "HondaLink");
                break;
            case HomeLayout.CARPLAY:
                openProjection();
                break;
            case HomeLayout.DASHI:
                launch(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Dashi settings");
                break;
            case HomeLayout.APPS:
                showApps();
                break;
            case LauncherWorkspace.INSTRUMENTS:
                startFactory(HONDA_APP + "externaldisplay", ".CustomizeChangePreset", "Instrument Panel");
                break;
            case LauncherWorkspace.MENU:
                showApps();
                break;
            case LauncherWorkspace.SOURCE:
                openSource();
                break;
            default:
                throw new IllegalArgumentException("Unknown home control " + control);
        }
    }

    private void openProjection() {
        if (!active || openingProjection) return;
        openingProjection = true;
        int current = generation;
        phoneReader.post(() -> {
            if (current != generation) return;
            boolean opened = platform.launchProjection();
            main.post(() -> {
                if (generation != current) return;
                openingProjection = false;
                if (!opened) message("CarPlay or Android Auto is unavailable");
            });
        });
    }

    private void openSource() {
        if (!active || openingSource || !hasWindowFocus()) return;
        openingSource = true;
        int current = generation;
        phoneReader.post(() -> {
            if (current != generation) return;
            boolean opened = platform.openSource();
            main.post(() -> {
                if (generation != current) return;
                openingSource = false;
                if (!opened) message("Honda audio sources are unavailable");
            });
        });
    }

    private void startFactory(String pkg, String activity, String name) {
        launch(LauncherPlatform.factoryActivity(pkg, activity), name);
    }

    private void launch(Intent intent, String name) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            message(name + " is unavailable");
        }
    }

    private void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void showApps() {
        if (appList != null && appList.isShowing()) return;
        PackageManager packages = getPackageManager();
        List<ResolveInfo> apps = packages.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        Collections.sort(apps, new ResolveInfo.DisplayNameComparator(packages));
        List<CharSequence> names = new ArrayList<>();
        List<Intent> destinations = new ArrayList<>();
        Intent factory = LauncherPlatform.factoryHome();
        boolean hasFactoryHome = factory.resolveActivity(packages) != null;
        for (ResolveInfo app : apps) {
            String pkg = app.activityInfo.packageName;
            if (getPackageName().equals(pkg) || hasFactoryHome && HONDA_HIDDEN_APPS.contains(pkg)) continue;
            names.add(app.loadLabel(packages));
            destinations.add(LauncherPlatform.factoryActivity(pkg, app.activityInfo.name));
        }
        names.add("Dashi settings");
        destinations.add(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if (hasFactoryHome) {
            names.add("Factory Home");
            destinations.add(factory);
        }
        appList = new AlertDialog.Builder(this).setTitle("Apps")
                .setItems(names.toArray(new CharSequence[0]),
                        (dialog, index) -> launch(destinations.get(index), names.get(index).toString()))
                .create();
        appList.setOnDismissListener(dialog -> appList = null);
        appList.show();
    }
}
