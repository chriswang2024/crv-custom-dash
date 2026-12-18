#!/bin/sh
# Saves what Wireless CarPlay logged on the head unit, for a bug report. It holds no passwords, but it does name your
# phone's Bluetooth address in places: read it before posting.
#   sh collect.sh [head-unit-ip[:port]]   ->  wireless-log-<time>.txt in the current folder
set -eu
serial=${1:-}
case "$serial" in '') ;; *:*) ;; *) serial=$serial:5555;; esac
[ -n "$serial" ] && adb connect "$serial" >/dev/null 2>&1 || true
if [ -z "$serial" ]; then
    serial=$(adb devices -l | awk '$2 == "device" && /device:vcm30t30([[:space:]]|$)/ { s = $1; n++ } END { if (n == 1) print s }')
fi
[ -n "$serial" ] || { echo "No head unit found. Run: adb connect <head-unit-ip>:5555" >&2; exit 1; }
device() { adb -s "$serial" shell "su -c '$1'" </dev/null | tr -d '\r'; }
out=wireless-log-$(date +%Y%m%d-%H%M%S).txt
{
    echo "== status"; device "cat /data/local/crv-wcp/wireless.status"
    echo "== file checksums"; device "/system/xbin/busybox md5sum /data/local/crv-wcp/wireless.sh /data/local/crv-wcp/apply.sh /data/local/crv-wcp/libwcp.so /system/bin/jmcs /system/vendor/lib/libmedia_core_service_jni.so"
    for f in session.2.log session.1.log session.log; do
        echo "== $f"; device "cat /data/local/crv-wcp/session/$f"
    done
    echo "== apply.log"; device "cat /data/local/crv-wcp/apply.log"
    echo "== helper events"; device "cat /data/data/com.crv.wcp/files/wireless.channel"
} > "$out"
echo "Saved $out"
