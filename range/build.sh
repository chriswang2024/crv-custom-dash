#!/bin/sh
# Builds the reader from reader/ and signs it. Only needed to change it: bin/ already holds a signed copy.
#   sh build.sh <keystore> <alias>          (asks for the passwords)
# Sign with the same key as the Dashi build it serves, or Android will not connect the two.
set -eu
here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
[ $# -eq 2 ] || { echo "Usage: sh build.sh <keystore> <alias>" >&2; exit 1; }
sdk=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

build() (
    manifest=$1; output=$2; shift 2
    stage=$(mktemp -d "$work/apk.XXXXXX")
    mkdir "$stage/classes" "$stage/dex"
    cp "$manifest" "$stage/AndroidManifest.xml" # aapt insists on this name
    javac --release 8 -Xlint:-options -classpath "$android" -d "$stage/classes" "$@"
    jar cf "$stage/classes.jar" -C "$stage/classes" .
    java -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --min-api 17 --lib "$android" \
        --output "$stage/dex" "$stage/classes.jar"
    "$tools/aapt" package -M "$stage/AndroidManifest.xml" -I "$android" -F "$stage/app.apk"
    (cd "$stage/dex" && zip -q "$stage/app.apk" classes.dex)
    "$tools/zipalign" -f 4 "$stage/app.apk" "$stage/aligned.apk"
    java -jar "$tools/lib/apksigner.jar" sign --ks "$keystore" --ks-key-alias "$alias" --min-sdk-version 17 \
        --v4-signing-enabled false --out "$here/bin/$output" "$stage/aligned.apk"
)

keystore=$1
alias=$2
r="$here/reader"
build "$r/AndroidManifest.xml" DashiRangeBridge.apk \
    "$r/RangeApi.java" "$r/RangeValue.java" "$r/RangeBridgeService.java" "$r/HondaRangeSource.java"
build "$r/AndroidManifest.check.xml" DashiRangeReaderCheck.apk \
    "$r/RangeApi.java" "$r/RangeValue.java" "$r/HondaRangeSource.java" "$r/RangeReaderCheck.java"

sum() { if command -v md5sum >/dev/null 2>&1; then md5sum "$1" | cut -d' ' -f1; else md5 -q "$1"; fi; }
for apk in DashiRangeBridge.apk DashiRangeReaderCheck.apk; do
    echo "$(sum "$here/bin/$apk")  $apk"
done > "$here/MANIFEST"
