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
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;
import android.view.Display;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Runs one timed step at a time, including while the tester has another screen open. Main thread only. */
final class CivicDiagnostics {
    enum Step {
        CLUSTER("Cluster photo", "Select Navigation on the cluster. Start the demo and photograph the whole "
                + "instrument cluster, including the numbered marks. Send the photo with the report.", 20),
        DRIVER("Driver temperature", "With climate on and SYNC off if available, turn the driver temperature up "
                + "by one setting.", 12),
        PASSENGER("Passenger temperature", "Turn the passenger temperature down by one setting. Skip this step "
                + "if you have only one temperature control.", 12),
        FAN("Fan speed", "Turn the fan up by one setting.", 12),
        VOLUME("Volume", "Turn the volume down one step. This checks whether the factory header responds.", 12),
        CLIMATE("Factory climate screen", "Open Honda’s climate screen. Change the fan speed once and leave "
                + "the screen open for a few seconds. Return to Dashi when the capture ends.", 20),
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
    private static final String TAG = "CrvDiagnostic";
    private static final String HEADER_SERVICE = "com.mitsubishielectric.ada.app.headerservice.";
    private static final String[] HEADER_ACTIONS = {
        "ACTION_INTERRUPT_FAN_CLIMATE", "ACTION_OVERWRITE_INTERRUPT_FAN_CLIMATE",
        "ACTION_HIDE_INTERRUPT_FAN_CLIMATE", "ACTION_INTERRUPT_FILTER_ENTER",
        "ACTION_INTERRUPT_FILTER_EXIT", "ACTION_LAYOUT_CHANGED"
    };
    private static final String AUDIO_PACKAGE = "com.mitsubishielectric.ada.appservice.avapservice";
    private static final String CLIMATE_PACKAGE = "com.mitsubishielectric.ada.app.aircon";
    private static final Step[] STEPS = Step.values();
    private static CivicDiagnostics instance;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder report = new StringBuilder();
    private int index, headerCount, headerStored, parsedCount, samples, cardSamples;
    private long started, deadline;
    private String lastActivity, lastCard, lastResult;
    private boolean saved, listening;
    private SongReader songs;
    private HandlerThread worker;
    private Handler sampler;
    private boolean sampling;
    private byte[] climateFrame;
    private final Runnable finish = this::finishStep;
    private final BroadcastReceiver header = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!running()) return;
            headerCount++;
            try {
                int[] function = intent.getIntArrayExtra(HeaderEvent.EXTRA_FUNCTION);
                String[] parts = intent.getStringArrayExtra(HeaderEvent.EXTRA_PARTS);
                if (HeaderEvent.ACTION.equals(intent.getAction()) && HeaderEvent.parse(function, parts) != null)
                    parsedCount++;
                if (headerStored >= 60) return;
                String action = intent.getAction();
                Bundle extras = intent.getExtras();
                String detail = extras == null ? "no extras" : DiagnosticHeader.describe(function, parts,
                        intent.getIntArrayExtra("dataPartsInt")) + " type=" + DiagnosticHeader.extra(extras.get("dataType"))
                        + " layout=" + DiagnosticHeader.extra(extras.get("dataLayout"));
                record("header " + action.substring(action.lastIndexOf('.') + 1) + " " + detail);
            } catch (RuntimeException invalid) {
                if (headerStored >= 60) return;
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

    /** Snapshot the live card too, so the factory timing can be compared with what Dashi renders. */
    static void captureCard(int ignition, ClusterPageReader page, ClusterView view, HeadUnitBubbles bubbles) {
        CivicDiagnostics session = instance;
        if (session == null || !session.running()) return;
        String state = "ignition=" + ignition + " " + page.diagnostic() + " " + bubbles.diagnostic()
                + " " + (view == null ? "view=absent" : view.diagnostic());
        if (!state.equals(session.lastCard) && session.cardSamples < 80) {
            session.record("card " + state);
            session.lastCard = state;
            session.cardSamples++;
        }
    }

    boolean begun() { return report.length() > 0; }
    boolean running() { return deadline != 0; }
    boolean completed() { return index == STEPS.length; }
    Step current() { return completed() ? null : STEPS[index]; }
    int stepNumber() { return index + 1; }
    int stepCount() { return STEPS.length; }
    boolean saved() { return saved; }
    String report() { return report.toString(); }
    String lastResult() { return lastResult; }
    int remaining() { return (int) Math.max(0, (deadline - SystemClock.uptimeMillis() + 999) / 1000); }

    static File file() {
        return new File(Environment.getExternalStorageDirectory(), "crv-dash/diagnostics/" + REPORT_NAME);
    }

    void begin(VehicleProfile vehicle) {
        if (running()) return;
        index = 0;
        lastResult = null;
        report.setLength(0);
        DisplayManager displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        report.append("Dashi Civic diagnostic report v2\n")
                .append("Dashi ").append(Updater.installedName(context)).append('\n')
                .append("Honda model=").append(vehicle.model).append(" API=").append(Build.VERSION.SDK_INT)
                .append(" firmware=").append(buildId(Build.DISPLAY)).append('\n')
                .append("Center ").append(VehicleProfile.dimensions(displays.getDisplay(Display.DEFAULT_DISPLAY))).append('\n')
                .append("Cluster ").append(VehicleProfile.dimensions(VehicleProfile.cluster(context)))
                .append(" layout=").append(CardSettings.compactCluster(context, vehicle) ? "compact" : "standard").append('\n')
                .append("Factory audio package version=").append(packageVersion(AUDIO_PACKAGE)).append('\n')
                .append("Factory climate package version=").append(packageVersion(CLIMATE_PACKAGE)).append('\n')
                .append("Climate screen enabled=").append(CardSettings.climate(context))
                .append(" bubbles enabled=").append(CardSettings.bubbles(context))
                .append(" cluster enabled=").append(CardSettings.isEnabled(context))
                .append(" rolling logs enabled=").append(CardSettings.diagnostics(context)).append('\n');
        mark("begin");
        save();
    }

    void startStep() {
        Step step = current();
        if (!begun() || step == null || running()) return;
        report.append("\n").append(stepNumber()).append(". ").append(step.title).append('\n');
        started = SystemClock.uptimeMillis();
        deadline = started + step.seconds * 1000L;
        headerCount = headerStored = parsedCount = samples = cardSamples = 0;
        lastActivity = lastCard = null;
        mark("start " + step);
        save();
        IntentFilter filter = new IntentFilter(HeaderEvent.ACTION);
        for (String action : HEADER_ACTIONS) filter.addAction(HEADER_SERVICE + action);
        try {
            context.registerReceiver(header, filter);
            listening = true;
        } catch (SecurityException denied) {
            record("header receiver registration denied");
        }
        if (step.samplesMedia() || step == Step.CLIMATE) {
            if (step == Step.CLIMATE) {
                climateFrame = new byte[12 + NavParser.FRAME_WIDTH * NavParser.FRAME_HEIGHT * 4];
            } else {
                songs = new SongReader(context);
                songs.start();
            }
            worker = new HandlerThread("civic-sampler");
            worker.start();
            sampler = new Handler(worker.getLooper());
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
            if (!sampling && sampler != null && (songs != null || activity.startsWith(CLIMATE_PACKAGE + "/"))) {
                sampleFactory();
            }
            main.postDelayed(this, 1000);
        }
    };

    private void sampleFactory() {
        sampling = true;
        Handler target = sampler;
        SongReader reader = songs;
        byte[] frame = climateFrame;
        long request = SystemClock.uptimeMillis();
        target.post(() -> {
            String result = reader == null ? climateDiagnostic(frame) : "media " + reader.timingDiagnostic();
            main.post(() -> {
                if (target != sampler) return;
                sampling = false;
                samples++;
                record(result + " readMs=" + (SystemClock.uptimeMillis() - request));
            });
        });
    }

    private String climateDiagnostic(byte[] frame) {
        try {
            if (!ClimateScreen.inFront(context)) return "climate screen closed";
            NavReader.capture(frame, main);
            if (!ClimateScreen.inFront(context)) return "climate screen closed during read";
            return "climate " + ClimateState.diagnostic(frame, 12);
        } catch (IOException | RuntimeException error) {
            return "climate capture failed " + error.getClass().getSimpleName();
        }
    }

    void previewResult(String result) {
        if (running() && current() == Step.CLUSTER) record("preview " + result);
    }

    void skipStep() {
        if (!begun() || completed() || running()) return;
        report.append("\n").append(stepNumber()).append(". ").append(current().title).append(" · skipped\n");
        mark("skip " + current());
        lastResult = null;
        index++;
        save();
    }

    private void finishStep() {
        main.removeCallbacks(sample);
        if (listening) context.unregisterReceiver(header);
        listening = false;
        if (worker != null) {
            record("factory samples=" + samples + " readPending=" + sampling);
            climateFrame = null;
            worker.quit();
            worker = null;
            sampler = null;
            sampling = false;
        }
        if (songs != null) {
            songs.stop();
            songs = null;
        }
        record("Honda header broadcasts seen=" + headerCount + " stored=" + headerStored
                + " parsedByDashi=" + parsedCount + " cardStates=" + cardSamples);
        if (current().samplesMedia() || current() == Step.CLIMATE) {
            lastResult = current().title + " · " + samples + " samples";
        } else if (current() == Step.CLUSTER) {
            lastResult = null;
        } else {
            lastResult = current().title + " · " + headerCount + " broadcasts, " + parsedCount + " recognized";
        }
        mark("finish " + current());
        deadline = 0;
        index++;
        save();
        context.stopService(new Intent(context, CivicCaptureService.class));
    }

    private void record(String line) {
        report.append('+').append(SystemClock.uptimeMillis() - started).append(" ms ").append(line).append('\n');
    }

    private void mark(String event) {
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(new Date());
        report.append(stamp).append(" ").append(event).append('\n');
        if (CardSettings.diagnostics(context)) Log.i(TAG, event);
    }

    private String foreground() {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return "unavailable";
        List<ActivityManager.RunningTaskInfo> tasks;
        try {
            tasks = manager.getRunningTasks(1);
        } catch (SecurityException denied) {
            return "access denied";
        }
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
