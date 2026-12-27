package com.crv.dash;

/** The short description published beside each release's APK (update.txt): one "key=value" on each line. */
final class UpdateInfo {
    private static final int MAX_BYTES = 64 * 1024 * 1024;

    final int version;
    final String name;
    final int size;
    final String sha256;
    final UpdateChannel channel;

    private UpdateInfo(int version, String name, int size, String sha256, UpdateChannel channel) {
        this.version = version;
        this.name = name;
        this.size = size;
        this.sha256 = sha256;
        this.channel = channel;
    }

    /** Returns null unless every field is present and sensible. */
    static UpdateInfo parse(String text) {
        int version = 0, size = 0;
        String name = "", sha256 = "", channelId = UpdateChannel.BETA.id;
        try {
            for (String line : text.split("\n")) {
                int equals = line.indexOf('=');
                if (equals < 0) continue;
                String value = line.substring(equals + 1).trim();
                switch (line.substring(0, equals).trim()) {
                    case "version": version = Integer.parseInt(value); break;
                    case "name": name = value; break;
                    case "size": size = Integer.parseInt(value); break;
                    case "sha256": sha256 = value.toLowerCase(java.util.Locale.US); break;
                    case "channel": channelId = value; break;
                    default: break;
                }
            }
        } catch (NumberFormatException broken) {
            return null;
        }
        UpdateChannel channel = UpdateChannel.installed(name);
        boolean valid = channel.id.equals(channelId) && version > 0 && size > 0 && size <= MAX_BYTES
                && name.matches("[0-9.]{1,20}" + channel.suffix)
                && sha256.matches("[0-9a-f]{64}");
        return valid ? new UpdateInfo(version, name, size, sha256, channel) : null;
    }
}
