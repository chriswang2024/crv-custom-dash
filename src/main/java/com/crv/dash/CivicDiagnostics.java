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
        CLIMATE("Climate bubbles", "Turn on Climate and volume bubbles and open CarPlay during the check. "
                + "Change the driver temperature by one setting, wait for the bubble to clear, then change the fan speed once.", 25),
        WHEEL_VOLUME("Steering wheel volume", "Play music and select Navigation on the cluster. "
                + "After the baseline, press a steering wheel volume button once.", 12),
        DASH_VOLUME("Head unit volume", "Keep music playing. After the baseline, change volume once using "
                + "the control on the head unit. Skip if your head unit has no volume control.", 12),
        PLAYBACK("CarPlay playback", "Start a song in CarPlay before recording. Keep this screen open and use "
                + "the parked iPhone's playback controls when prompted.", 28),
        LIVE_CLUSTER("Live cluster photo", "Select Navigation on the cluster. Play music and start a route in CarPlay. "
                + "Photograph the whole cluster during the capture and send the photo with the report.", 25);

        final String title, instruction;
        final int seconds;

        Step(String title, String instruction, int seconds) {
            this.title = title;
            this.instruction = instruction;
            this.seconds = seconds;
        }

        boolean volume() {
            return this == WHEEL_VOLUME || this == DASH_VOLUME;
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
    private static final Step[] STEPS = Step.values();
    private static final long VOLUME_BASELINE = 2500;
    private static final long PAUSE_AT = 5000, RESUME_AT = 12000, NEXT_AT = 19000;
    private static CivicDiagnostics instance;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final StringBuilder report = new StringBuilder();
    private int index, headerCount, headerStored, parsedCount, samples, cardSamples;
    private long started, deadline, baselineAt;
    private int baselineVolume, finalVolume, volumeSource, phase, playbackSource, previousTrack;
    private boolean driverEvent, fanEvent, driverBubble, fanBubble, wheelEvent, volumeShown,
            pauseSeen, resumeSeen, nextSeen, liveSplit;
    private String lastActivity, lastCard, lastResult, lastVolumeSample;
    private boolean saved, listening, awaitingReview;
    private DiagnosticLogWindow rolling;
    private SongReader songs;
    private HandlerThread worker;
    private Handler sampler;
    private boolean sampling;
    private final Runnable finish = this::finishStep;
    private final BroadcastReceiver header = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!running()) return;
            headerCount++;
            try {
                int[] function = intent.getIntArrayExtra(HeaderEvent.EXTRA_FUNCTION);
                String[] parts = intent.getStringArrayExtra(HeaderEvent.EXTRA_PARTS);
                if (HeaderEvent.ACTION.equals(intent.getAction())) {
                    HeaderEvent event = HeaderEvent.parse(function, parts);
                    if (event != null) {
                        parsedCount++;
                        if (event.kind == HeaderEvent.TEMPS && event.interrupt && event.driver != null) driverEvent = true;
                        if (event.kind == HeaderEvent.FAN) fanEvent = true;
                    }
                }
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
    static void captureCard(int ignition, ClusterPageReader page, ClusterView view, HeadUnitBubbles bubbles,
                            boolean feedbackEnabled, boolean buttonReader) {
        CivicDiagnostics session = instance;
        if (session == null || !session.running()) return;
        String state = "ignition=" + ignition + " " + page.diagnostic() + " " + bubbles.diagnostic()
                + " feedbackEnabled=" + feedbackEnabled + " wheelReader=" + buttonReader
                + " " + (view == null ? "view=absent" : view.diagnostic());
        if (view != null && page.isNavigation() && view.hasLiveSplit()) session.liveSplit = true;
        if (!state.equals(session.lastCard) && session.cardSamples < 80) {
            session.record("card " + state);
            session.lastCard = state;
            session.cardSamples++;
        }
    }

    static void captureWheelVolume(int level, boolean active, boolean shown) {
        CivicDiagnostics session = instance;
        if (session == null || !session.running() || !session.current().volume()) return;
        session.wheelEvent = true;
        session.volumeShown |= shown;
        session.record("wheel volume=" + level + " feedbackActive=" + active + " shown=" + shown);
    }

    static void captureBubble(String detail) {
        CivicDiagnostics session = instance;
        if (session == null || !session.running()) return;
        if (session.current() == Step.CLIMATE) {
            session.driverBubble |= detail.startsWith("temperature driver=true");
            session.fanBubble |= detail.startsWith("fan ");
        }
        session.record("bubble " + detail);
    }

    boolean begun() { return report.length() > 0; }
    boolean running() { return deadline != 0; }
    boolean completed() { return index == STEPS.length; }
    Step current() { return completed() ? null : STEPS[index]; }
    int stepNumber() { return index + 1; }
    int stepCount() { return STEPS.length; }
    boolean saved() { return saved; }
    boolean awaitingReview() { return awaitingReview; }
    String report() { return report.toString(); }
    String lastResult() { return lastResult; }
    int remaining() { return (int) Math.max(0, (deadline - SystemClock.uptimeMillis() + 999) / 1000); }

    static File file() {
        return new File(Environment.getExternalStorageDirectory(), "crv-dash/diagnostics/" + REPORT_NAME);
    }

    void begin(VehicleProfile vehicle) {
        if (running()) return;
        index = 0;
        awaitingReview = false;
        lastResult = null;
        report.setLength(0);
        DisplayManager displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        report.append("Dashi Civic diagnostic report v3\n")
                .append("Dashi ").append(Updater.installedName(context)).append('\n')
                .append("Honda model=").append(vehicle.model).append(" API=").append(Build.VERSION.SDK_INT)
                .append(" firmware=").append(buildId(Build.DISPLAY)).append('\n')
                .append("Center ").append(VehicleProfile.dimensions(displays.getDisplay(Display.DEFAULT_DISPLAY))).append('\n')
                .append("Instrument cluster ").append(VehicleProfile.dimensions(VehicleProfile.cluster(context)))
                .append(" layout=").append(vehicle.civicLayout ? "Civic" : "standard").append('\n')
                .append("Factory audio package version=").append(packageVersion(AUDIO_PACKAGE)).append('\n')
                .append("Bubbles enabled=").append(CardSettings.bubbles(context))
                .append(" instrument cluster enabled=").append(CardSettings.isEnabled(context))
                .append(" rolling logs enabled=").append(CardSettings.diagnostics(context)).append('\n');
        mark("begin");
        save();
    }

    void startStep() {
        Step step = current();
        if (!begun() || step == null || running()) return;
        if (awaitingReview) mark("retry " + step);
        awaitingReview = false;
        report.append("\n").append(stepNumber()).append(". ").append(step.title).append('\n');
        started = SystemClock.uptimeMillis();
        deadline = started + step.seconds * 1000L;
        headerCount = headerStored = parsedCount = samples = cardSamples = 0;
        phase = previousTrack = 0;
        baselineVolume = finalVolume = volumeSource = playbackSource = -1;
        baselineAt = 0;
        driverEvent = fanEvent = driverBubble = fanBubble = wheelEvent = volumeShown = false;
        pauseSeen = resumeSeen = nextSeen = liveSplit = false;
        lastActivity = lastCard = lastVolumeSample = null;
        mark("start " + step);
        if (step.volume() || step == Step.PLAYBACK) record("prompt " + prompt());
        rolling = CardSettings.diagnostics(context) ? DiagnosticLogWindow.start() : null;
        save();
        IntentFilter filter = new IntentFilter(HeaderEvent.ACTION);
        for (String action : HEADER_ACTIONS) filter.addAction(HEADER_SERVICE + action);
        try {
            context.registerReceiver(header, filter);
            listening = true;
        } catch (SecurityException denied) {
            record("header receiver registration denied");
        }
        if (step.volume() || step == Step.PLAYBACK) {
            songs = new SongReader(context);
            songs.start();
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
            if (!sampling && sampler != null) sampleMedia();
            int nextPhase = phaseAt(SystemClock.uptimeMillis() - started);
            if (nextPhase != phase) {
                phase = nextPhase;
                record("prompt " + prompt());
            }
            main.postDelayed(this, current().volume() ? 400 : 1000);
        }
    };

    private void sampleMedia() {
        sampling = true;
        Handler target = sampler;
        SongReader reader = songs;
        Step step = current();
        long request = SystemClock.uptimeMillis();
        target.post(() -> {
            SongReader.DiagnosticSample result = reader.diagnostic(step.volume());
            main.post(() -> {
                if (target != sampler) return;
                sampling = false;
                samples++;
                long elapsed = request - started;
                long readMs = SystemClock.uptimeMillis() - request;
                if (step.volume()) captureVolumeSample(result, elapsed, readMs);
                else {
                    record("media " + result.detail + " sampleAtMs=" + elapsed + " readMs=" + readMs);
                    capturePlayback(result, phaseAt(elapsed));
                }
            });
        });
    }

    private void captureVolumeSample(SongReader.DiagnosticSample result, long elapsed, long readMs) {
        if (result.volume >= 0 && elapsed < VOLUME_BASELINE) {
            baselineVolume = result.volume;
            volumeSource = result.source;
            baselineAt = elapsed;
        } else if (result.volume >= 0 && result.source == volumeSource) {
            finalVolume = result.volume;
        }
        if (!result.detail.equals(lastVolumeSample)) {
            record("volume " + result.detail + " sampleAtMs=" + elapsed + " readMs=" + readMs);
            lastVolumeSample = result.detail;
        }
    }

    private void capturePlayback(SongReader.DiagnosticSample sample, int samplePhase) {
        if (samplePhase == 0 && sample.playing() && sample.track > 0) {
            playbackSource = sample.source;
            previousTrack = sample.track;
        }
        if (playbackSource < 0 || sample.source != playbackSource) return;
        // Civic firmware can report stopped (3) during a user-initiated pause.
        if (samplePhase == 1 && (sample.status == 1 || sample.status == 3)) pauseSeen = true;
        if (samplePhase == 2 && sample.playing()) {
            resumeSeen |= pauseSeen;
            if (sample.track > 0) previousTrack = sample.track;
        }
        if (samplePhase == 3 && sample.playing() && sample.track > 0 && sample.track != previousTrack) nextSeen = true;
    }

    private int phaseAt(long elapsed) {
        if (current().volume()) return elapsed < VOLUME_BASELINE ? 0 : 1;
        if (current() != Step.PLAYBACK || elapsed < PAUSE_AT) return 0;
        if (elapsed < RESUME_AT) return 1;
        return elapsed < NEXT_AT ? 2 : 3;
    }

    String prompt() {
        Step step = current();
        if (step.volume()) {
            if (phase == 0) return "Keep the volume steady for the baseline.";
            return step == Step.WHEEL_VOLUME ? "Press a steering wheel volume button once now."
                    : "Change the volume once on the head unit now.";
        }
        if (step == Step.PLAYBACK) {
            switch (phase) {
                case 1: return "Pause now. Leave the song paused until the next prompt.";
                case 2: return "Resume the same song now.";
                case 3: return "Tap Next once now and let the new song play.";
                default: return "Let the song play while Dashi records the baseline.";
            }
        }
        return step.instruction;
    }

    void skipStep() {
        if (!begun() || completed() || running() || awaitingReview) return;
        report.append("\n").append(stepNumber()).append(". ").append(current().title).append(" · skipped\n");
        mark("skip " + current());
        lastResult = null;
        index++;
        save();
    }

    void continueStep() {
        if (!awaitingReview || running()) return;
        awaitingReview = false;
        index++;
        save();
    }

    private void finishStep() {
        main.removeCallbacks(sample);
        if (listening) context.unregisterReceiver(header);
        listening = false;
        if (worker != null) {
            record("factory samples=" + samples + " readPending=" + sampling);
            worker.quit();
            worker = null;
            sampler = null;
            sampling = false;
            songs.stop();
            songs = null;
        }
        record("Honda header broadcasts seen=" + headerCount + " stored=" + headerStored
                + " parsedByDashi=" + parsedCount + " cardStates=" + cardSamples);
        lastResult = result();
        record("result " + lastResult.replace('\n', ' '));
        if (rolling != null) {
            report.append(rolling.finish());
            rolling = null;
        }
        mark("finish " + current());
        deadline = 0;
        awaitingReview = true;
        save();
        context.stopService(new Intent(context, CivicCaptureService.class));
    }

    private String result() {
        switch (current()) {
            case CLIMATE:
                return "Driver temperature · " + climateResult(driverEvent, driverBubble)
                        + "\nFan speed · " + climateResult(fanEvent, fanBubble);
            case WHEEL_VOLUME:
            case DASH_VOLUME:
                if (baselineVolume >= 0) record("volume baseline=" + baselineVolume + " sampleAtMs=" + baselineAt);
                String reading = baselineVolume < 0 || finalVolume < 0 ? "unavailable"
                        : baselineVolume + " → " + finalVolume + (baselineVolume == finalVolume ? " (no change)" : "");
                return "Factory volume · " + reading + "\nWheel feedback · "
                        + (wheelEvent ? (volumeShown ? "overlay shown" : "received") : "none recorded");
            case PLAYBACK:
                return "Playing baseline · " + observed(playbackSource >= 0)
                        + "\nPause response · " + observed(pauseSeen) + "\nResume · " + observed(resumeSeen)
                        + "\nTrack change · " + observed(nextSeen);
            default:
                return "Live directions and music · " + observed(liveSplit)
                        + "\nIf you took a photo, send it with the report.";
        }
    }

    private static String climateResult(boolean event, boolean bubble) {
        return bubble ? "bubble shown" : event ? "signal received; bubble not seen" : "no signal captured";
    }

    private static String observed(boolean seen) {
        return seen ? "captured" : "not observed";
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
