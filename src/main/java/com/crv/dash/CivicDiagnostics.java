package com.crv.dash;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.view.Display;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/** Runs one timed step at a time, including while the tester has another screen open. Main thread only. */
final class CivicDiagnostics {
    enum Step {
        CLUSTER("Cluster photo", "Select Navigation on the cluster. Start the demo and photograph the whole "
                + "instrument cluster, including the numbered marks. Send the photo with the report.", 20),
        DRIVER("Driver temperature", "Turn the driver temperature up by one setting.", 12),
        PASSENGER("Passenger temperature", "Turn the passenger temperature down by one setting. Skip this step "
                + "if you have only one temperature control.", 12),
        FAN("Fan speed", "Turn the fan up by one setting.", 12),
        CLIMATE("Factory climate screen", "Open Honda’s climate screen and leave it open for a few seconds. "
                + "Return to Dashi when the capture ends.", 20),
        PLAY("Music progress", "Open CarPlay or your usual media source and play a song. Let it play for at least "
                + "10 seconds, then return to Dashi.", 25),
        PAUSE("Pause and resume", "Pause the song for a few seconds, then resume it. Return to Dashi when done.", 20),
        NEXT("Next track", "Skip to the next track and let it play for a few seconds.", 15);

        final String title, instruction;
        final int seconds;

        Step(String title, String instruction, int seconds) {
            this.title = title;
            this.instruction = instruction;
            this.seconds = seconds;
        }

        boolean samplesMedia() {
            return this == PLAY || this == PAUSE || this == NEXT;
        }
    }

    static final String REPORT_NAME = "civic-report.txt";
    private static final String AUDIO_PACKAGE = "com.mitsubishielectric.ada.appservice.avapservice";
    private static final String CLIMATE_PACKAGE = "com.mitsubishielectric.ada.app.aircon";
    private static final Step[] STEPS = Step.values();
    private static CivicDiagnostics instance;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder report = new StringBuilder();
    private int index, headerCount, headerStored;
    private long started, deadline;
    private String lastActivity;
    private boolean saved;
    private SongReader songs;
    private SongReader sampling;
    private HandlerThread mediaThread;
    private final Runnable finish = this::finishStep;
    private final BroadcastReceiver header = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!running() || !HeaderEvent.ACTION.equals(intent.getAction())) return;
            headerCount++;
            if (headerStored >= 60) return;
            try {
                record("header " + DiagnosticHeader.describe(intent.getIntArrayExtra(HeaderEvent.EXTRA_FUNCTION),
                        intent.getStringArrayExtra(HeaderEvent.EXTRA_PARTS),
                        intent.getIntArrayExtra("dataPartsInt")));
            } catch (RuntimeException invalid) {
                record("header extras unreadable");
            }
            headerStored++;
        }
    };

    static CivicDiagnostics get(Context context) {
        if (instance == null) instance = new CivicDiagnostics(context.getApplicationContext());
        return instance;
    }

    private CivicDiagnostics(Context context) {
        this.context = context;
    }

    boolean begun() { return report.length() > 0; }
    boolean running() { return deadline != 0; }
    boolean completed() { return index == STEPS.length; }
    Step current() { return completed() ? null : STEPS[index]; }
    int stepNumber() { return index + 1; }
    int stepCount() { return STEPS.length; }
    boolean saved() { return saved; }
    String report() { return report.toString(); }
    int remaining() { return (int) Math.max(0, (deadline - SystemClock.uptimeMillis() + 999) / 1000); }

    static File file() {
        return new File(Environment.getExternalStorageDirectory(), "crv-dash/diagnostics/" + REPORT_NAME);
    }

    void begin(VehicleProfile vehicle) {
        if (running()) return;
        index = 0;
        report.setLength(0);
        DisplayManager displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        report.append("Dashi Civic diagnostic report v1\n")
                .append("Dashi ").append(Updater.installedName(context)).append('\n')
                .append("Honda model=").append(vehicle.model).append(" API=").append(Build.VERSION.SDK_INT)
                .append(" firmware=").append(buildId(Build.DISPLAY)).append('\n')
                .append("Center ").append(VehicleProfile.dimensions(displays.getDisplay(Display.DEFAULT_DISPLAY))).append('\n')
                .append("Cluster ").append(VehicleProfile.dimensions(VehicleProfile.cluster(context)))
                .append(" layout=").append(CardSettings.compactCluster(context, vehicle) ? "compact" : "standard").append('\n')
                .append("Factory audio package version=").append(packageVersion(AUDIO_PACKAGE)).append('\n')
                .append("Factory climate package version=").append(packageVersion(CLIMATE_PACKAGE)).append('\n')
                .append("Climate screen enabled=").append(CardSettings.climate(context))
                .append(" bubbles enabled=").append(CardSettings.bubbles(context)).append('\n');
        save();
    }

    void startStep() {
        Step step = current();
        if (!begun() || step == null || running()) return;
        report.append("\n").append(stepNumber()).append(". ").append(step.title).append('\n');
        started = SystemClock.uptimeMillis();
        deadline = started + step.seconds * 1000L;
        headerCount = headerStored = 0;
        lastActivity = null;
        context.registerReceiver(header, new IntentFilter(HeaderEvent.ACTION));
        if (step.samplesMedia()) {
            songs = new SongReader(context);
            songs.start();
            mediaThread = new HandlerThread("civic-media");
            mediaThread.start();
        }
        context.startService(new Intent(context, CivicCaptureService.class));
        main.post(sample);
        main.postAtTime(finish, deadline);
    }

    private final Runnable sample = new Runnable() {
        @Override public void run() {
            if (!running()) return;
            String activity = foreground();
            if (!activity.equals(lastActivity)) {
                record("foreground=" + activity);
                lastActivity = activity;
            }
            if (songs != null && sampling == null) {
                SongReader reader = songs;
                sampling = reader;
                new Handler(mediaThread.getLooper()).post(() -> {
                    String timing = reader.timingDiagnostic();
                    main.post(() -> {
                        if (sampling == reader) sampling = null;
                        if (running() && songs == reader) record("media " + timing);
                    });
                });
            }
            main.postDelayed(this, 1000);
        }
    };

    void previewResult(String result) {
        if (running() && current() == Step.CLUSTER) record("preview " + result);
    }

    void skipStep() {
        if (!begun() || completed() || running()) return;
        report.append("\n").append(stepNumber()).append(". ").append(current().title).append(" · skipped\n");
        index++;
        save();
    }

    private void finishStep() {
        main.removeCallbacks(sample);
        context.unregisterReceiver(header);
        if (songs != null) {
            songs.stop();
            songs = null;
            sampling = null;
            mediaThread.quit();
            mediaThread = null;
        }
        record("Honda header broadcasts seen=" + headerCount + " stored=" + headerStored);
        deadline = 0;
        index++;
        save();
        context.stopService(new Intent(context, CivicCaptureService.class));
    }

    private void record(String line) {
        report.append('+').append(SystemClock.uptimeMillis() - started).append(" ms ").append(line).append('\n');
    }

    private String foreground() {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return "unavailable";
        List<ActivityManager.RunningTaskInfo> tasks = manager.getRunningTasks(1);
        if (tasks == null || tasks.isEmpty() || tasks.get(0).topActivity == null) return "unavailable";
        ComponentName top = tasks.get(0).topActivity;
        if (context.getPackageName().equals(top.getPackageName())) return "Dashi";
        String name = top.flattenToShortString();
        return name.matches("com\\.(mitsubishielectric|honda)\\.[a-zA-Z0-9_.$/]{1,180}") ? name : "other";
    }

    private String packageVersion(String name) {
        try {
            return String.valueOf(context.getPackageManager().getPackageInfo(name, 0).versionCode);
        } catch (PackageManager.NameNotFoundException missing) {
            return "unavailable";
        }
    }

    private static String buildId(String value) {
        return value != null && value.matches("[a-zA-Z0-9._-]{1,64}") ? value : "unknown";
    }

    private void save() {
        File path = file();
        AtomicFile file = new AtomicFile(path);
        FileOutputStream out = null;
        saved = false;
        try {
            File parent = path.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) return;
            out = file.startWrite();
            out.write(report.toString().getBytes("UTF-8"));
            file.finishWrite(out);
            saved = true;
        } catch (IOException | SecurityException error) {
            if (out != null) file.failWrite(out);
        }
    }
}
