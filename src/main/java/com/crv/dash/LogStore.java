package com.crv.dash;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/**
 * A folder of log files that never grows past a size. Lines go to the newest file; when it reaches the segment size
 * a new one starts, and when the folder is over its total the oldest files are deleted. The files are numbered, not
 * dated, so the order survives the head unit's clock being wrong or stepping back at start-up. Pure Java, so it
 * runs in the tests.
 */
final class LogStore {
    static final String PREFIX = "dashi-", SUFFIX = ".log";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    // A card that is nearly full gets no logs rather than less room for the owner's own files.
    private static final long MIN_FREE_BYTES = 64L * 1024 * 1024;

    private final File folder;
    private final long totalBytes, segmentBytes;
    private BufferedOutputStream writer;
    private long currentBytes;
    private int next;
    private boolean wanted, dropping;
    private String header;
    private long retryAt;

    LogStore(File folder, long totalBytes, long segmentBytes) {
        this.folder = folder;
        this.totalBytes = totalBytes;
        this.segmentBytes = segmentBytes;
    }

    /** Starts a new file with this header, after trimming the folder to its limit. False when it cannot be written. */
    synchronized boolean open(String header) {
        close();
        wanted = true;
        this.header = header;
        if (!folder.isDirectory() && !folder.mkdirs()) return false;
        File[] files = segments();
        next = files.length == 0 ? 1 : number(files[files.length - 1]) + 1;
        return rollOver(header);
    }

    synchronized void write(String line) {
        if (writer == null && !reopen()) return;
        try {
            // Write the same UTF-8 bytes we counted for rotation.
            byte[] bytes = line.getBytes(UTF8);
            if (currentBytes + bytes.length + 1 > segmentBytes && !rollOver(null)) return;
            writer.write(bytes);
            writer.write('\n');
            currentBytes += bytes.length + 1;
        } catch (IOException failed) {
            closeQuietly();
        }
    }

    synchronized void flush() {
        if (writer == null) return;
        try {
            writer.flush();
        } catch (IOException failed) {
            closeQuietly();
        }
    }

    synchronized boolean isOpen() {
        return writer != null;
    }

    /** After a failure or a full card, tries again once a minute. */
    private boolean reopen() {
        long now = System.currentTimeMillis();
        if (!wanted || now < retryAt) return false;
        retryAt = now + 60_000;
        if (!folder.isDirectory() && !folder.mkdirs()) return false;
        File[] files = segments();
        next = files.length == 0 ? 1 : Math.max(next, number(files[files.length - 1]) + 1);
        return rollOver(header == null ? null : header + " (resumed)");
    }

    synchronized void close() {
        wanted = false;
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ignored) {
                // Nothing more can be done with this file.
            }
        }
        writer = null;
    }

    /** Deletes every log file. A file being written is reopened empty, so recording carries on. */
    synchronized void clear(String header) {
        boolean wasOpen = wanted;
        close();
        for (File file : segments()) file.delete();
        if (wasOpen) open(header);
        else this.header = header;
    }

    /** The time of the last logcat line in the newest file, or null. Lets a restart skip what it already stored. */
    synchronized String lastTime() {
        File[] files = segments();
        for (int i = files.length - 1; i >= 0; i--) {
            String time = lastTimeIn(files[i]);
            if (time != null) return time;
        }
        return null;
    }

    /** Size in bytes and number of files now in the folder. */
    long[] usage() {
        long total = 0;
        // Settings polls this every second. It only needs the count and sizes.
        File[] files = listSegments();
        for (File file : files) total += file.length();
        return new long[] {total, files.length};
    }

    File[] files() {
        return segments();
    }

    private boolean rollOver(String header) {
        closeQuietly();
        dropping = folder.getUsableSpace() < MIN_FREE_BYTES;
        if (dropping) return false;
        trim();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File file = new File(folder, String.format(Locale.US, "%s%06d-%s%s", PREFIX, next++, stamp, SUFFIX));
        try {
            writer = new BufferedOutputStream(new FileOutputStream(file, true), 16 * 1024);
            currentBytes = file.length();
            if (header != null) {
                byte[] bytes = header.getBytes(UTF8);
                writer.write(bytes);
                writer.write('\n');
                currentBytes += bytes.length + 1;
            }
            return true;
        } catch (IOException failed) {
            closeQuietly();
            return false;
        }
    }

    /** Leaves room for the file about to start: the older files together stay under the total less one segment. */
    private void trim() {
        File[] files = segments();
        long total = 0;
        for (File file : files) total += file.length();
        long limit = Math.max(segmentBytes, totalBytes - segmentBytes);
        for (File file : files) {
            if (total <= limit) break;
            long size = file.length();
            if (file.delete()) total -= size;
        }
    }

    private void closeQuietly() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ignored) {
                // Already failing; the next roll-over tries a new file.
            }
        }
        writer = null;
    }

    private File[] listSegments() {
        File[] files = folder.listFiles((dir, name) -> name.startsWith(PREFIX) && name.endsWith(SUFFIX));
        return files == null ? new File[0] : files;
    }

    private File[] segments() {
        File[] files = listSegments();
        Arrays.sort(files, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                int left = number(a), right = number(b);
                return left < right ? -1 : left == right ? 0 : 1;
            }
        });
        return files;
    }

    private static int number(File file) {
        String name = file.getName();
        try {
            return Integer.parseInt(name.substring(PREFIX.length(), PREFIX.length() + 6));
        } catch (RuntimeException odd) {
            return 0;
        }
    }

    private static String lastTimeIn(File file) {
        try (RandomAccessFile reader = new RandomAccessFile(file, "r")) {
            long length = reader.length();
            int size = (int) Math.min(length, 16 * 1024);
            byte[] tail = new byte[size];
            reader.seek(length - size);
            reader.readFully(tail);
            String[] lines = new String(tail, UTF8).split("\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                LogFilter.Entry entry = LogFilter.parse(lines[i]);
                // The independent sampler can be ahead of logcat and always includes a year.
                if (entry != null && !"CrvSample".equals(entry.tag)) return entry.time;
            }
        } catch (IOException unreadable) {
            // No usable time from this file.
        }
        return null;
    }
}
