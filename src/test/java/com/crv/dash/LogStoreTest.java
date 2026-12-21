package com.crv.dash;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Plain Java checks for the rolling log folder. */
public final class LogStoreTest {
    public static void main(String[] args) throws IOException {
        File dir = java.nio.file.Files.createTempDirectory("logstore").toFile();
        try {
            run(dir);
        } finally {
            for (File f : dir.listFiles()) f.delete();
            dir.delete();
        }
        System.out.println("LogStore checks passed");
    }

    private static void run(File dir) throws IOException {
        // Rotation and the size cap: 10 KB total, 2 KB segments.
        LogStore s = new LogStore(dir, 10 * 1024, 2 * 1024);
        check(s.open("# header one"), "opens");
        String line = "12-18 01:00:00.000   1   2 I WCP : " + "x".repeat(90);
        for (int i = 0; i < 1000; i++) s.write(line);
        s.flush();
        long[] usage = s.usage();
        check(usage[0] <= 10 * 1024, "stays under the cap: " + usage[0]);
        check(usage[1] >= 4 && usage[1] <= 6, "keeps several segments: " + usage[1]);
        File[] files = s.files();
        check(files.length == usage[1], "files() matches usage");
        for (int i = 1; i < files.length; i++) {
            check(files[i - 1].getName().compareTo(files[i].getName()) < 0, "oldest first");
        }
        check(!files[0].getName().contains("-000001-"), "oldest segment was deleted");
        for (File f : files) check(f.length() <= 2 * 1024 + 200, "segment size " + f.length());
        check(s.lastTime() != null && s.lastTime().equals("12-18 01:00:00.000"), "lastTime: " + s.lastTime());

        // A restart continues the numbering, even when the clock went backwards.
        int before = number(files[files.length - 1]);
        LogStore again = new LogStore(dir, 10 * 1024, 2 * 1024);
        check(again.open("# header two"), "reopens");
        again.write("12-18 01:00:01.000   1   2 I WCP : after restart");
        again.flush();
        File[] after = again.files();
        check(number(after[after.length - 1]) == before + 1, "numbering continues");
        check("12-18 01:00:01.000".equals(again.lastTime()), "lastTime of newest file");
        again.write("2026-12-18 01:00:05.000     0     0 I CrvSample: STATE");
        again.flush();
        check("12-18 01:00:01.000".equals(again.lastTime()), "the sampler cannot advance logcat's timestamp");

        // A header on its own does not hide an older time.
        LogStore fresh = new LogStore(dir, 10 * 1024, 2 * 1024);
        fresh.open("# header three");
        fresh.flush();
        check("12-18 01:00:01.000".equals(fresh.lastTime()), "lastTime looks past files with no log lines");

        // Clear removes everything and keeps recording.
        fresh.clear("# after clear");
        fresh.write("12-18 02:00:00.000   1   2 I WCP : new");
        fresh.flush();
        check(fresh.files().length == 1, "one file after clear");
        check("12-18 02:00:00.000".equals(fresh.lastTime()), "recording continues after clear");
        fresh.clear("# UTF-8");
        String unicode = "Temp 72° • 日本語";
        fresh.write(unicode);
        fresh.flush();
        byte[] data = java.nio.file.Files.readAllBytes(fresh.files()[0].toPath());
        check(java.util.Arrays.equals(data, ("# UTF-8\n" + unicode + "\n").getBytes("UTF-8")), "exact UTF-8 bytes");
        fresh.close();
        check(!fresh.isOpen(), "closed");
        fresh.write("ignored");
        fresh.clear("# closed clear");
        check(fresh.files().length == 0 && !fresh.isOpen(), "clearing a closed store leaves it closed");

        // Odd files in the folder are left alone.
        File other = new File(dir, "notes.txt");
        try (FileOutputStream out = new FileOutputStream(other)) {
            out.write(1);
        }
        LogStore third = new LogStore(dir, 10 * 1024, 2 * 1024);
        third.open("# h");
        third.clear("# h");
        check(other.exists(), "other files untouched");
        other.delete();
        third.close();
    }

    private static int number(File f) {
        return Integer.parseInt(f.getName().substring(6, 12));
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
