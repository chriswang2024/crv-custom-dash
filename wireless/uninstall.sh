#!/bin/sh
# Removes Wireless CarPlay from the head unit. Switch it off in Dashi first and wait for the status to settle.
#   sh uninstall.sh [head-unit-ip[:port]]
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
serial=${1:-}
case "$serial" in '') ;; *:*) ;; *) serial=$serial:5555;; esac
die() { echo "$*" >&2; exit 1; }
command -v adb >/dev/null 2>&1 || die "adb was not found."
[ -n "$serial" ] && adb connect "$serial" >/dev/null 2>&1 || true
if [ -z "$serial" ]; then
    serial=$(adb devices -l | awk '$2 == "device" && /device:vcm30t30([[:space:]]|$)/ { s = $1; n++ } END { if (n == 1) print s }')
fi
[ -n "$serial" ] || die "No head unit found. Run: adb connect <head-unit-ip>:5555   then retry."
[ "$(adb -s "$serial" shell getprop ro.product.device </dev/null | tr -d '\r')" = vcm30t30 ] || die "$serial is not a vcm30t30 head unit."
device() { adb -s "$serial" shell "su -c '$1'" </dev/null | tr -d '\r'; }

tmp=/data/local/tmp/crv-wireless
adb -s "$serial" shell "rm -r $tmp; mkdir $tmp" </dev/null >/dev/null 2>&1 || true
adb -s "$serial" push "$here/device/setup.sh" "$tmp/setup.sh" >/dev/null
result=$(device "sh $tmp/setup.sh uninstall")
echo "$result"
case "$result" in *"setup: ok"*) ;; *) die "Not uninstalled.";; esac
adb -s "$serial" uninstall com.crv.wcp </dev/null | tail -1
adb -s "$serial" shell "rm -r $tmp" </dev/null >/dev/null 2>&1 || true
echo "Wireless CarPlay is removed. CarPlay over USB is unchanged."
