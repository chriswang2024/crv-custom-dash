#!/bin/sh
# Installs Wireless CarPlay on a 2022 Honda CR-V MY16ADA head unit, from a computer with adb. See README.md.
#   sh install.sh [--keep-home-wifi] [head-unit-ip[:port]]
# Run it from this folder (or anywhere: it finds its own files). It changes nothing under /system.
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
wifi_mode=
if [ "${1:-}" = --keep-home-wifi ]; then
    wifi_mode=keep-home-wifi
    shift
fi
serial=${1:-}
case "$serial" in '') ;; *:*) ;; *) serial=$serial:5555;; esac

die() { echo "$*" >&2; exit 1; }
sum() { if command -v md5sum >/dev/null 2>&1; then md5sum "$1" | cut -d' ' -f1; else md5 -q "$1"; fi; }

command -v adb >/dev/null 2>&1 || die "adb was not found. Install Android Platform-Tools and put adb on your PATH."

# The bundle must be intact before anything is sent.
cd "$here"
for f in device/wireless.sh device/apply.sh device/revert.sh device/dispatch.sh device/wrapper.sh bin/libwcp.so bin/wifi-ap bin/helper.apk; do
    [ -f "$f" ] || die "Missing $f. Download the whole wireless folder again."
done
while read -r want name; do
    [ -n "$want" ] || continue
    case "$name" in libwcp.so|wifi-ap) file=bin/$name;; *) file=device/$name;; esac
    [ "$(sum "$file")" = "$want" ] || die "$file does not match MANIFEST. Download the wireless folder again."
done < MANIFEST
[ "$(sum bin/helper.apk)" = "$(cut -d' ' -f1 < bin/helper.apk.md5)" ] || die "bin/helper.apk does not match bin/helper.apk.md5."

[ -n "$serial" ] && adb connect "$serial" >/dev/null 2>&1 || true
if [ -z "$serial" ]; then
    serial=$(adb devices -l | awk '$2 == "device" && /device:vcm30t30([[:space:]]|$)/ { s = $1; n++ } END { if (n == 1) print s }')
fi
[ -n "$serial" ] || die "No head unit found. Run: adb connect <head-unit-ip>:5555   then retry, or pass the address to this script."
[ "$(adb -s "$serial" shell getprop ro.product.device </dev/null | tr -d '\r')" = vcm30t30 ] ||
    die "$serial is not a vcm30t30 head unit (the 2022 CR-V's). Nothing was changed."

# The head unit's old adb shell never reports a remote failure, so every step is judged by what it prints.
device() { adb -s "$serial" shell "su -c '$1'" </dev/null | tr -d '\r'; }
[ "$(device id | cut -c1-5)" = "uid=0" ] || die "No root access. Dashi's setup check can tell you why."
adb -s "$serial" shell pm path com.crv.dash </dev/null | grep -q package: ||
    die "Dashi is not installed on the head unit. Install it first (see the main README), open it once, then retry."

tmp=/data/local/tmp/crv-wireless
adb -s "$serial" shell "rm -r $tmp; mkdir $tmp" </dev/null >/dev/null 2>&1 || true
for f in device/wireless.sh device/apply.sh device/revert.sh device/dispatch.sh device/wrapper.sh device/setup.sh bin/libwcp.so bin/wifi-ap MANIFEST; do
    adb -s "$serial" push "$f" "$tmp/$(basename "$f")" >/dev/null
done

# The helper app first: the scripts only work with it, and a failure here leaves nothing half-installed.
adb -s "$serial" push bin/helper.apk "$tmp/helper.apk" >/dev/null
adb -s "$serial" install -r bin/helper.apk 2>&1 | tail -2
path=$(adb -s "$serial" shell pm path com.crv.wcp </dev/null | tr -d '\r' | sed 's/^package://')
if [ -z "$path" ] || [ "$(device "/system/xbin/busybox md5sum $path" | cut -d' ' -f1)" != "$(sum bin/helper.apk)" ]; then
    die "The helper app did not install. Honda's installer sometimes refuses adb installs of a new app. Copy bin/helper.apk to the head unit and open it with the preinstalled Honda Installer, then run this script again."
fi

result=$(device "sh $tmp/setup.sh install $tmp $wifi_mode")
echo "$result"
case "$result" in *"setup: ok"*) ;; *) die "Not installed.";; esac
adb -s "$serial" shell "rm -r $tmp" </dev/null >/dev/null 2>&1 || true

cat <<DONE

Wireless CarPlay is installed. Nothing is running yet.
Next, in the car: pair your iPhone with HandsFreeLink, leave Bluetooth and Wi-Fi on, unplug USB, open Dashi on
the head unit and switch Wireless CarPlay on. See README.md for what to expect and how to undo this.
DONE
