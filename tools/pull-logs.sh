#!/bin/sh
# Pulls Dashi's rolling diagnostic logs from the head unit and joins them, oldest first, into one file.
# Dashi keeps up to 20 MB in /sdcard/crv-dash/logs whether or not anything is being debugged, so there is nothing to
# arm: reproduce the problem, then run this.
#   sh tools/pull-logs.sh [head-unit-ip[:port]] [output-folder]   ->  dashi-logs-<time>.log in the folder (default .)
set -eu
serial=${1:-}
dest=${2:-.}
case "$serial" in '') ;; *:*) ;; *) serial=$serial:5555;; esac
[ -n "$serial" ] && adb connect "$serial" >/dev/null 2>&1 || true
if [ -z "$serial" ]; then
    serial=$(adb devices -l | awk '$2 == "device" && /device:vcm30t30([[:space:]]|$)/ { s = $1; n++ } END { if (n == 1) print s }')
fi
[ -n "$serial" ] || { echo "No head unit found. Run: adb connect <head-unit-ip>:5555" >&2; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
adb -s "$serial" pull /sdcard/crv-dash/logs "$work/logs" >/dev/null </dev/null 2>&1 \
    || { echo "No logs on the head unit. Is 'Keep diagnostic logs' on in Dashi?" >&2; exit 1; }
mkdir -p "$dest"
out=$dest/dashi-logs-$(date +%Y%m%d-%H%M%S).log
# File names start with a six-digit sequence number, so the shell's sort is the order they were written in.
for f in "$work"/logs/dashi-*.log; do
    [ -f "$f" ] || continue
    echo "##### $(basename "$f")"
    cat "$f"
done > "$out"
[ -s "$out" ] || { rm -f "$out"; echo "The log folder is empty." >&2; exit 1; }
echo "Saved $out ($(wc -l < "$out" | tr -d ' ') lines, $(wc -c < "$out" | tr -d ' ') bytes)"
