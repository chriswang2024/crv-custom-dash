package com.crv.dash;

/** Plain Java checks for the release description. Run as NavParserTest is. */
public final class UpdateInfoTest {
    private static final String SUM = "551ae4e301c571760d1791e647db6ed1dcb10d34dcae7aa12b67f220f2ce98d1";

    public static void main(String[] args) {
        String good = "version=12\nname=0.1.12\nsize=5000000\nsha256=" + SUM + "\n";
        UpdateInfo info = UpdateInfo.parse(good);
        check(info != null && info.version == 12 && info.name.equals("0.1.12") && info.size == 5000000
                && info.sha256.equals(SUM), "complete description");
        check(UpdateInfo.parse(good.replace("\n", "\r\n") + "later=1\n") != null, "line endings and unknown fields");
        check(UpdateInfo.parse("") == null, "empty");
        check(UpdateInfo.parse("<html>Not found</html>") == null, "some other page");
        check(UpdateInfo.parse(good.replace("version=12", "version=x")) == null, "broken version");
        check(UpdateInfo.parse(good.replace("version=12", "version=-1")) == null, "negative version");
        check(UpdateInfo.parse(good.replace(SUM, SUM.substring(1))) == null, "short checksum");
        check(UpdateInfo.parse(good.replace("size=5000000", "size=999999999")) == null, "oversized download");
        check(UpdateInfo.parse(good.replace("0.1.12", "../x")) == null, "odd name");
        System.out.println("UpdateInfo checks passed");
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
