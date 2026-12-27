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
        check(info.channel == UpdateChannel.BETA, "legacy releases are beta");
        String alphaText = good.replace("0.1.12", "0.1.12-civic-alpha") + "channel=civic-alpha\n";
        UpdateInfo alpha = UpdateInfo.parse(alphaText);
        check(alpha != null && alpha.channel == UpdateChannel.CIVIC_ALPHA, "Civic release");
        check(UpdateInfo.parse(alphaText.replace("channel=civic-alpha", "channel=beta")) == null,
                "name and channel must agree");
        check(!UpdateChannel.CIVIC_ALPHA.shouldInstall(alpha, 10, UpdateChannel.BETA, false),
                "normal updates stay on their channel");
        check(UpdateChannel.CIVIC_ALPHA.shouldInstall(alpha, 13, UpdateChannel.BETA, true),
                "explicit switch can use an older release");
        check(UpdateChannel.BETA.shouldInstall(info, 12, UpdateChannel.CIVIC_ALPHA, true),
                "explicit switch can use an equal version code");
        check(!UpdateChannel.CIVIC_ALPHA.shouldInstall(alpha, 13, UpdateChannel.CIVIC_ALPHA, false),
                "routine updates cannot downgrade");
        check(!UpdateChannel.BETA.shouldInstall(alpha, 10, UpdateChannel.BETA, false),
                "release from the wrong channel is rejected");
        System.out.println("UpdateInfo checks passed");
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
