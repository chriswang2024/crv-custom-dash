package com.crv.dash;

enum UpdateChannel {
    BETA("beta", "", "latest/download/update.txt", "build-"),
    CIVIC_ALPHA("civic-alpha", "-civic-alpha", "download/civic-alpha/update.txt", "civic-alpha-build-");

    final String id, suffix, manifestPath, releasePrefix;

    UpdateChannel(String id, String suffix, String manifestPath, String releasePrefix) {
        this.id = id;
        this.suffix = suffix;
        this.manifestPath = manifestPath;
        this.releasePrefix = releasePrefix;
    }

    static UpdateChannel installed(String versionName) {
        return versionName != null && versionName.endsWith(CIVIC_ALPHA.suffix) ? CIVIC_ALPHA : BETA;
    }

    UpdateChannel other() {
        return this == BETA ? CIVIC_ALPHA : BETA;
    }

    boolean shouldInstall(UpdateInfo release, int installedVersion, UpdateChannel installed, boolean switching) {
        if (release.channel != this) return false;
        if (switching) return this != installed;
        return this == installed && release.version > installedVersion;
    }
}
