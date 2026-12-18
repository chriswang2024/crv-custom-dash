#!/bin/sh
# Builds helper-rebuilt.apk next to this script, signed with the key build.ps1 makes (build/custom-dash-test.jks). Run from Git Bash or on a Mac.
# The helper.apk in ../bin was built this way; a rebuild has the same code but different bytes (signing time).
set -e
cd "$(dirname "$0")"
if [ "$(uname)" = Darwin ]; then
    SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
    JDK="${HELPER_JDK:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
    EXE=
else
    SDK="$LOCALAPPDATA/Android/Sdk"
    JDK="${JAVA_HOME:-$PROGRAMFILES/Android/Android Studio/jbr}"
    EXE=.exe
fi
TOOLS="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-34/android.jar"
[ -f "$JAR" ] || JAR="$SDK/platforms/android-35/android.jar"
rm -rf out
mkdir -p out/classes
"$JDK/bin/javac$EXE" --release 8 -Xlint:-options -classpath "$JAR" -d out/classes src/com/crv/wcp/*.java
"$JDK/bin/jar$EXE" cf out/classes.jar -C out/classes .
"$JDK/bin/java$EXE" -cp "$TOOLS/lib/d8.jar" com.android.tools.r8.D8 --min-api 17 --lib "$JAR" --output out out/classes.jar
"$TOOLS/aapt$EXE" package -f -M AndroidManifest.xml -I "$JAR" -F out/unsigned.apk
"$JDK/bin/jar$EXE" uf out/unsigned.apk -C out classes.dex
"$TOOLS/zipalign$EXE" -f 4 out/unsigned.apk out/aligned.apk
"$JDK/bin/java$EXE" -jar "$TOOLS/lib/apksigner.jar" sign --ks ../../build/custom-dash-test.jks \
    --ks-key-alias custom-dash-test --ks-pass pass:android --key-pass pass:android --min-sdk-version 17 \
    --v2-signing-enabled false --v3-signing-enabled false --v4-signing-enabled false --out helper-rebuilt.apk out/aligned.apk
rm -rf out
if [ "$(uname)" = Darwin ]; then md5 -r helper-rebuilt.apk; else md5sum helper-rebuilt.apk; fi
