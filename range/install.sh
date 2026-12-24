#!/bin/sh
# Installs Dashi's range reader on a 2022 Honda CR-V MY16ADA head unit, from a computer with adb. See README.md.
#   sh install.sh [head-unit-ip[:port]]
# It adds one file to /system/app. Running it again is safe.
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
. "$here/common.sh"

sum() { if command -v md5sum >/dev/null 2>&1; then md5sum "$1" | cut -d' ' -f1; else md5 -q "$1"; fi; }
while read -r want name; do
    [ -f "$here/bin/$name" ] && [ "$(sum "$here/bin/$name")" = "$want" ] ||
        die "bin/$name is missing or damaged. Download the whole range folder again."
done < "$here/MANIFEST"
apk_sum=$(awk '$2 == "DashiRangeBridge.apk" { print $1 }' "$here/MANIFEST")

# Everything is checked before /system is touched.
installed com.crv.dash || die "Dashi is not installed on the head unit. Install it first (see the main README), open it once, then retry."
version=$(sh_ dumpsys package com.crv.dash | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1)
[ "${version:-0}" -ge 29 ] || die "Dashi is too old for range. Tap Update in Dashi (0.1.29 or newer), then retry."
sh_ pm list libraries | grep -q com.mitsubishielectric.ada.appservice.vehiclecoordination.lib ||
    die "This head unit's firmware has no vehicle coordination library. Nothing was changed."

push_setup
adb -s "$serial" push "$here/bin/DashiRangeBridge.apk" "$tmp/reader.apk" >/dev/null
result=$(device "sh $tmp/setup.sh install $tmp/reader.apk $apk_sum")
echo "$result"
case "$result" in *"setup: ok"*) ;; *) die "Not installed.";; esac

echo "Waiting for Android to register the reader..."
wait_for installed $BRIDGE ||
    die "Android has not registered the reader yet. Restart the head unit, then run this script again."
wait_for granted $BRIDGE com.mitsubishielectric.ada.permission.VEHICLE_RW ||
    die "Honda's vehicle permission was not granted. Restart the head unit and run this script again, or run uninstall.sh."

# Android may only give Dashi access when Dashi is installed again, over itself. Its settings are kept.
if ! granted com.crv.dash com.crv.dash.permission.READ_VEHICLE_RANGE; then
    echo "Reinstalling Dashi over itself so that it gets access..."
    path=$(sh_ pm path com.crv.dash | sed 's/^package://')
    device "cat $path > $tmp/dashi.apk"
    device "pm install -r $tmp/dashi.apk"
    # Installing stops Dashi. Start its card again without bringing it in front of CarPlay.
    device "am startservice -n com.crv.dash/.CardService" >/dev/null
    wait_for granted com.crv.dash com.crv.dash.permission.READ_VEHICLE_RANGE ||
        die "Dashi did not get access. The reader only works with Dashi from this repository's releases."
fi

# A live reading, if Honda's installer lets this temporary app on. The install is already complete.
if adb -s "$serial" install -r "$here/bin/DashiRangeReaderCheck.apk" </dev/null 2>&1 | grep -q Success; then
    sh_ am instrument -w com.crv.dash.rangereadercheck/com.crv.dash.rangebridge.RangeReaderCheck |
        sed -n 's/^INSTRUMENTATION_RESULT: range=/Range reported by the car: /p'
    adb -s "$serial" uninstall com.crv.dash.rangereadercheck </dev/null >/dev/null 2>&1 || true
fi
device "rm -r $tmp" >/dev/null 2>&1 || true

cat <<DONE

The range reader is installed.
Next, on the head unit: open Dashi, turn on Cluster > Show vehicle range, then select the cluster's Navigation page.
DONE
