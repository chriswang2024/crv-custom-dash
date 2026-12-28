package com.crv.dash;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Keeps a rolling record of what the head unit, the CarPlay stack and the wireless receiver are doing, in
 * /sdcard/crv-dash/logs, whether or not anyone is developing. When something goes wrong the record already holds
 * the minutes before it, and a bug report can include it.
 *
 * Two readers feed it. One follows the head unit's log as root: logcat keeps only a few minutes, so this keeps what
 * matters before it is overwritten (see {@link LogFilter}). The other is a small root shell loop that watches what
 * never reaches the log: the wireless controller's own trace, the sockets and Wi-Fi clients on the receiver's
 * network, whether the receiver has the wireless library loaded, and the Wi-Fi driver's kernel messages. Every line
 * passes through {@link LogRedactor} and {@link LogThrottle} on its way into the {@link LogStore}.
 */
final class LogRecorder {
    /** The folder holds at most this much. Change it here; nothing else depends on it. */
    static final long TOTAL_BYTES = 20L * 1024 * 1024;
    static final long SEGMENT_BYTES = 1024 * 1024;
    static final File FOLDER = new File("/sdcard/crv-dash/logs");

    private static final String SU = "/system/xbin/su";
    private static final String TAG = "CrvLog";
    private static final long RETRY_MS = 15_000;
    private static final long TICK_MS = 2_000;

    private final Context context;
    private final Object lock = new Object();
    private final LogStore store = new LogStore(FOLDER, TOTAL_BYTES, SEGMENT_BYTES);
    private final LogThrottle throttle = new LogThrottle();
    private final List<String> pendingLines = new ArrayList<>();
    private final LogRedactor redactor;
    private volatile boolean running;
    private Thread follower, sampler, ticker;
    private Process logcat, shell;
    private String lastTime;

    LogRecorder(Context context) {
        this.context = context.getApplicationContext();
        this.redactor = new LogRedactor(CardSettings.logSalt(this.context));
    }

    synchronized void start() {
        if (running) return;
        running = true;
        follower = new Thread(this::openAndFollow, "log-follower");
        follower.start();
    }

    private void openAndFollow() {
        // Scanning old segments and opening the SD card can be slow at boot. Keep it off the service thread.
        synchronized (lock) {
            if (!running) return;
            lastTime = store.lastTime();
            store.open(header());
        }
        synchronized (this) {
            if (!running || follower != Thread.currentThread()) return;
            sampler = new Thread(this::followSampler, "log-sampler");
            ticker = new Thread(this::tick, "log-ticker");
            sampler.start();
            ticker.start();
        }
        followLogcat();
    }

    synchronized void stop() {
        if (!running) return;
        running = false;
        destroy(logcat);
        destroy(shell);
        if (follower != null) follower.interrupt();
        if (sampler != null) sampler.interrupt();
        if (ticker != null) ticker.interrupt();
        synchronized (lock) {
            throttle.flushAll(pendingLines);
            writePending();
            store.flush();
            store.close();
        }
    }

    /** Deletes every stored log. Recording carries on into a fresh file. */
    void clear() {
        synchronized (lock) {
            throttle.clear();
            store.clear(header());
        }
    }

    /** What the folder holds now, for the settings screen. */
    static String summary() {
        long[] used = new LogStore(FOLDER, TOTAL_BYTES, SEGMENT_BYTES).usage();
        if (used[1] == 0) return "No logs yet";
        return String.format(Locale.US, "%.1f MB in %d file%s, up to %d MB kept", used[0] / 1048576.0, used[1],
                used[1] == 1 ? "" : "s", TOTAL_BYTES / 1048576);
    }

    /** Deletes the logs when no recorder is running (the switch is off). */
    static void clearFiles() {
        new LogStore(FOLDER, TOTAL_BYTES, SEGMENT_BYTES).clear(null);
    }

    private String header() {
        String version = "?";
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            version = info.versionName + " (" + info.versionCode + ")";
        } catch (Exception unknown) {
            // The record is still useful without it.
        }
        return "# dashi-log 1 | app " + version + " | opened " + stamp(System.currentTimeMillis()) + " | zone "
                + TimeZone.getDefault().getID() + " | boot " + bootId() + " | uptime "
                + SystemClock.elapsedRealtime() / 1000 + " s | lines are logcat threadtime; a line starting with # "
                + "marks repeats that were not stored; KMSG times are seconds since boot";
    }

    private static String bootId() {
        try (BufferedReader reader = new BufferedReader(new java.io.FileReader("/proc/sys/kernel/random/boot_id"))) {
            String id = reader.readLine();
            return id == null ? "?" : id.trim();
        } catch (IOException unreadable) {
            return "?";
        }
    }

    private static String stamp(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date(millis));
    }

    // ---- The head unit's log ----

    private void followLogcat() {
        while (running) {
            try {
                readLogcat();
            } catch (IOException failed) {
                note("logcat reader stopped: " + failed.getMessage());
            }
            if (!pause()) return;
        }
    }

    private void readLogcat() throws IOException {
        StringBuilder command = new StringBuilder("logcat -b main -b system -b events -v threadtime -s");
        for (String tag : LogFilter.TAGS) command.append(' ').append(tag).append(":V");
        ProcessBuilder builder = new ProcessBuilder(SU, "-c", command.toString());
        builder.redirectErrorStream(true);
        Process started = builder.start();
        synchronized (this) {
            logcat = started;
            if (!running) started.destroy();
        }
        // The log starts with what it already holds, which fills the gap since this recorder last ran. Lines up to
        // our own marker are that history: they are kept only if they are newer than what is already stored.
        String marker = "reader-ready-" + System.nanoTime();
        android.util.Log.i(TAG, marker);
        // Compare the entire backlog with the previous run. Several distinct events can share a millisecond.
        String cutoff = lastTime;
        boolean history = true;
        try {
            BufferedReader lines = new BufferedReader(new InputStreamReader(started.getInputStream(), "UTF-8"));
            String line;
            while (running && (line = lines.readLine()) != null) {
                if (history && line.contains(marker)) {
                    history = false;
                    continue;
                }
                ingest(line, history ? cutoff : null, history);
            }
        } finally {
            started.destroy();
        }
    }

    private void ingest(String line, String cutoff, boolean history) {
        LogFilter.Entry entry = LogFilter.parse(line);
        if (entry == null || !LogFilter.keep(entry)) return;
        if (cutoff != null && cutoff.length() == entry.time.length() && entry.time.compareTo(cutoff) <= 0) return;
        synchronized (lock) {
            if (!running) return;
            String clean = redactor.clean(line);
            if (clean == null) return;
            if (!history) DiagnosticLogWindow.offer(clean);
            throttle.offer(LogFilter.key(entry), clean, SystemClock.elapsedRealtime(), pendingLines);
            writePending();
            lastTime = entry.time;
        }
    }

    // ---- What the log does not carry ----

    private void followSampler() {
        while (running) {
            try {
                readSampler();
            } catch (IOException failed) {
                note("sampler stopped: " + failed.getMessage());
            }
            if (!pause()) return;
        }
    }

    private void readSampler() throws IOException {
        ProcessBuilder builder = new ProcessBuilder(SU, "-c", SAMPLER);
        builder.redirectErrorStream(true);
        Process started = builder.start();
        synchronized (this) {
            shell = started;
            if (!running) started.destroy();
        }
        try {
            BufferedReader lines = new BufferedReader(new InputStreamReader(started.getInputStream(), "UTF-8"));
            String line;
            while (running && (line = lines.readLine()) != null) {
                if (line.isEmpty()) continue;
                sample(line);
            }
        } finally {
            started.destroy();
        }
    }

    /** A line from the sampler, written in the log's own format so that it sorts in among the log lines. */
    private void sample(String text) {
        String line = stamp(System.currentTimeMillis()) + "     0     0 I CrvSample: " + text;
        synchronized (lock) {
            String clean = redactor.clean(line);
            if (clean == null) return;
            store.write(clean);
        }
    }

    /** The recorder's own remark, such as a reader that stopped. */
    private void note(String text) {
        if (running) sample("NOTE " + text);
    }

    // ---- Writing ----

    private void tick() {
        while (running) {
            try {
                Thread.sleep(TICK_MS);
            } catch (InterruptedException stopped) {
                return;
            }
            synchronized (lock) {
                throttle.flush(SystemClock.elapsedRealtime(), pendingLines);
                writePending();
                store.flush();
            }
        }
    }

    /** Only called under lock, immediately after updating the throttle. */
    private void writePending() {
        for (int i = 0; i < pendingLines.size(); i++) store.write(pendingLines.get(i));
        pendingLines.clear();
    }

    private boolean pause() {
        try {
            Thread.sleep(RETRY_MS);
            return running;
        } catch (InterruptedException stopped) {
            return false;
        }
    }

    private static void destroy(Process process) {
        if (process != null) process.destroy();
    }

    /**
     * A root shell loop. It prints one line when the state it watches changes, a line of counters now and then, new
     * lines of the wireless controller's trace, and new Wi-Fi driver messages from the kernel. It ends by itself
     * when this app stops reading it, because the next line it prints finds the pipe closed.
     */
    private static final String SAMPLER = script(
        "exec 2>/dev/null",
        "B=/system/xbin/busybox; D=/data/local/crv-wcp; N=/proc/net; W=/sys/class/net/wlan0",
        "bid=$($B cat /proc/sys/kernel/random/boot_id)",
        "echo \"BOOT id=$bid up=$($B cut -d. -f1 /proc/uptime) kernel=$($B uname -r)\"",
        "echo \"FILES $($B md5sum $D/libwcp.so $D/wireless.sh $D/apply.sh | $B tr '\\n' ' ')\"",
        // After a restart of the head unit, keep the end of the previous run's kernel log: it shows how it ended.
        "if [ \"$($B cat /sdcard/crv-dash/logs/.boot)\" != \"$bid\" ]; then",
        "  echo \"$bid\" > /sdcard/crv-dash/logs/.boot",
        "  $B tail -n 60 /proc/last_kmsg | while IFS= read -r l; do echo \"LASTKMSG $l\"; done",
        "fi",
        "for f in session.2.log session.1.log; do",
        "  $B cat $D/session/$f | while IFS= read -r l; do echo \"WIRELESS-EARLIER $l\"; done",
        "done",
        "prev=; beat=0; sl=0; kl=0; lines=60; loop=0",
        "while :; do",
        "  st=$($B cat $D/wireless.status)",
        "  ap=$($B cat $W/operstate)/$($B cat $W/carrier)",
        "  ip=$($B ifconfig wlan0 | $B awk '/inet addr/ { sub(\"addr:\", \"\", $2); print $2 }')",
        // Connections to the receiver's port 7000 (hex 1B58), other than the listener: address:port and TCP state.
        "  tcp=$($B awk 'function d(h,  v, i) { v = 0; for (i = 1; i <= length(h); i++) v = v * 16 + index(\"0123456789ABCDEF\", toupper(substr(h, i, 1))) - 1; return v }",
        "    $2 ~ /:1B58$/ && $4 != \"0A\" { a = substr($3, 1, 8); printf \"%d.%d.%d.%d:%d/%s \", d(substr(a, 7, 2)), d(substr(a, 5, 2)), d(substr(a, 3, 2)), d(substr(a, 1, 2)), d(substr($3, 10)), $4 }' $N/tcp)",
        "  arp=$($B awk '$6 == \"wlan0\" { printf \"%s=%s \", $1, $3 }' $N/arp)",
        "  lease=$($B wc -c < $D/session/udhcpd.leases)",
        "  jp=$($B pidof jmcs); wcp=0",
        "  [ -n \"$jp\" ] && $B grep -q libwcp.so /proc/${jp%% *}/maps && wcp=1",
        "  mp=$($B pidof com.mitsubishielectric.ada.framework.mcservice)",
        "  cur=\"status=$st wlan0=$ap ip=$ip tcp7000=[$tcp] arp=[$arp] lease=${lease:-0} jmcs=$jp wcp=$wcp mcsv=$mp\"",
        "  if [ \"$cur\" != \"$prev\" ]; then echo \"STATE $cur\"; prev=$cur; beat=0; fi",
        "  beat=$((beat + 1))",
        "  case \"$st\" in connected|starting|stopping) every=3;; *) every=15;; esac",
        "  if [ $beat -ge $every ]; then",
        "    beat=0",
        "    echo \"COUNTERS up=$($B cut -d. -f1 /proc/uptime) rx=$($B cat $W/statistics/rx_packets) tx=$($B cat $W/statistics/tx_packets)\"",
        "  fi",
        "  n=$($B wc -l < $D/session/session.log); n=${n:-0}",
        "  [ $n -lt $sl ] && sl=0",
        "  if [ $n -gt $sl ]; then",
        "    $B sed -n \"$((sl + 1)),${n}p\" $D/session/session.log | while IFS= read -r l; do echo \"WIRELESS $l\"; done",
        "    sl=$n",
        "  fi",
        // The Wi-Fi driver's own account of the access point and its stations. Times are seconds since boot.
        "  loop=$((loop + 1))",
        "  if [ $((loop % 3)) = 1 ]; then",
        "    new=$($B dmesg | $B grep -E 'wlcore|wlan0|deauth|VBUS|[Oo]ut of memory|panic|Unable to handle' | $B tail -n $lines | $B awk -v last=$kl -F'[][]' '$2 + 0 > last { print }')",
        "    if [ -n \"$new\" ]; then",
        "      echo \"$new\" | while IFS= read -r l; do echo \"KMSG $l\"; done",
        "      kl=$(echo \"$new\" | $B tail -n 1 | $B awk -F'[][]' '{ print $2 + 0 }')",
        "    fi",
        "    lines=400",
        "  fi",
        "  $B sleep 2",
        "done");

    /** Joins the lines of the script. String.join needs a newer Android than the head unit has. */
    private static String script(String... lines) {
        StringBuilder text = new StringBuilder();
        for (String line : lines) text.append(line).append('\n');
        return text.toString();
    }
}
