#!/system/bin/sh
# Installs a checked download over the running app, then opens the new version. Run as root, detached from the
# app, because Android ends the app while it is being replaced (see Updater.java).
#
# usage: sh install.sh UPDATE_FOLDER auto|manual [downgrade]
#
# "auto" is an update nobody asked for just now: it restarts the card service but leaves the screen closed.

FOLDER=$1
MODE=$2
# Android's installer reads the APK as another user, so it needs a copy outside the app's folder.
STAGED=/data/local/tmp/crv-dash-update.apk
# An app's environment can keep pm and am from finding the system libraries.
export LD_LIBRARY_PATH=/vendor/lib:/system/lib

if cat "$FOLDER/update.apk" > "$STAGED" && chmod 644 "$STAGED"; then
  if [ "$MODE" = manual ] && [ "$3" = downgrade ]; then
    RESULT=$(pm install -r -d "$STAGED" 2>&1)
  else
    RESULT=$(pm install -r "$STAGED" 2>&1)
  fi
else
  RESULT="Could not stage APK"
fi
rm -f $STAGED "$FOLDER/update.apk"
echo "$RESULT" > "$FOLDER/result.part"
chmod 644 "$FOLDER/result.part"
mv "$FOLDER/result.part" "$FOLDER/result.txt"
if [ "$MODE" = auto ]; then
  am startservice -n com.crv.dash/.CardService
else
  # Opening the screen also starts the card again.
  am start -n com.crv.dash/.MainActivity --ez updated true
fi
