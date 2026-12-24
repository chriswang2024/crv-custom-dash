#!/bin/sh
# Run with sh wireless/test/channel-stall.sh. Load only the decision function.
set -eu
controller=$(dirname "$0")/../device/wireless.sh
eval "$(sed -n '/^channel_stalled() {/,/^}/p' "$controller")"
BB=tools
tools() { "$@"; }
CHANNEL=$(mktemp)
trap 'rm -f "$CHANNEL"' EXIT
seen=no
joined=no
live=no
session() { [ "$live" = yes ]; }

expect() {
    result=wait
    if channel_stalled; then result=retry; fi
    if [ "$result" != "$1" ]; then
        echo "$2: expected $1, got $result" >&2
        exit 1
    fi
}

expect wait "new attempt"
echo "request 1 result 10 in 25389 ms" > "$CHANNEL"
expect wait "only a slow result"
echo "request hung, not asking again" >> "$CHANNEL"
expect retry "December 24 ignition timeout"
live=yes
expect wait "socket opened during the check"
live=no
joined=yes
expect wait "phone joined Wi-Fi"
joined=no
seen=yes
expect wait "socket seen during activation"
seen=no
echo "receiver attached the phone" >> "$CHANNEL"
expect wait "late attach before Wi-Fi"
echo "request hung, not asking again" >> "$CHANNEL"
expect wait "attach before the timeout message"
echo "PASS: stalled channel and late connections"
