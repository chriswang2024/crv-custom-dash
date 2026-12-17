#!/system/bin/sh
# Safety net for the head unit's climate and volume bar. While Dashi draws its own bubbles it switches the factory
# bar off and refreshes a lease file every couple of seconds. This script watches that file as root and switches
# the bar back on if Dashi stops refreshing it, for example because the app crashed or was killed.
# It changes nothing else, and sends the same broadcast the app sends to switch the bar back on.
#
# usage: sh bar_guard.sh LEASE_FILE

LEASE=$1
BB=/system/xbin/busybox
PIDFILE=$LEASE.guard
STALE=8

[ -n "$LEASE" ] || exit 1

# One guard is enough. Check the process really is one of ours, since a pid can be reused after a restart.
OLD=$($BB cat "$PIDFILE" 2>/dev/null)
if [ -n "$OLD" ] && [ "$OLD" != "$$" ] && $BB cat "/proc/$OLD/cmdline" 2>/dev/null | $BB grep -q bar_guard; then
    exit 0
fi
echo $$ > "$PIDFILE"

restore() {
    am broadcast -a com.mitsubishielectric.ada.header.UPDATE --eia dataFunc 7 --es key.token dashi >/dev/null 2>&1
}

while :; do
    # The app removes the lease when it hands the bar back itself.
    [ -f "$LEASE" ] || break
    NOW=$($BB date +%s)
    THEN=$($BB stat -c %Y "$LEASE" 2>/dev/null)
    [ -n "$THEN" ] || THEN=0
    if [ $((NOW - THEN)) -gt $STALE ]; then
        restore
        $BB rm -f "$LEASE"
        break
    fi
    $BB sleep 2
done

$BB rm -f "$PIDFILE"
