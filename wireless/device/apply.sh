#!/system/bin/sh
# Restarts the CarPlay receiver (jmcs) with libwcp.so loaded, by mounting a small wrapper over /system/bin/jmcs.
# /system itself is not written. Undone by revert.sh or by rebooting the head unit (turning the car off only
# puts the unit to sleep). Reverts by itself if the receiver does not stay up. Run as root.
D=/data/local/crv-wcp
BB=/system/xbin/busybox
exec > $D/apply.log 2>&1

if $BB grep -q ' /system/bin/jmcs ' /proc/mounts; then
    echo "already applied"
    exit 1
fi
# Reuse the previous copy only if it still matches the factory receiver.
if ! $BB cmp /system/bin/jmcs $D/jmcs >/dev/null 2>&1; then
    $BB cp /system/bin/jmcs $D/jmcs || exit 1
    $BB cmp /system/bin/jmcs $D/jmcs || exit 1
fi
chmod 755 $D/jmcs $D/wrapper.sh $D/libwcp.so
$BB mount -o bind $D/wrapper.sh /system/bin/jmcs || exit 1
echo "mounted"
# The media library with one byte changed, so that "start authentication" succeeds with no iPhone on USB. The media
# service loads it when it restarts along with the receiver.
LIB=/system/vendor/lib/libmedia_core_service_jni.so
chmod 644 $D/libmedia_core_service_jni.so
if ! $BB mount -o bind $D/libmedia_core_service_jni.so $LIB; then
    echo "could not mount the media library"
    $BB umount /system/bin/jmcs
    exit 1
fi
# The receiver restart that worked on every run before: stop, wait, start. (A version that restarted both services with
# mcreset here left no receiver at all on December 18: it was gone within a second of starting and never came back.)
stop jmcs
sleep 2
start jmcs
# Up once the same receiver has listened on port 7000 for 5 s, which spans Honda's own media restart about 3-4 s after
# the receiver starts. The fixed 5 s + 7 s checks that were here took 12 s. The controller keeps watching afterwards.
# Use boot time so the cost of checking sockets counts toward the five
# seconds and a dashboard clock adjustment cannot shorten the check.
listener_time() {
    # Local port 7000 (1B58), TCP_LISTEN (0A), IPv4 or IPv6.
    $BB awk 'NR == 1 {time=$1; next}
        $2 ~ /:1B58$/ && $4 == "0A" {printf "%.0f\n", time * 100; exit}' /proc/uptime /proc/net/tcp /proc/net/tcp6
}
first=""
stable=0
i=0
while [ "$i" -lt 28 ]; do
    i=$((i+1))
    now=$($BB pidof jmcs)
    tick=$(listener_time)
    if [ -n "$now" ] && [ -n "$tick" ]; then
        if [ "$now" != "$first" ]; then first=$now; since=$tick; fi
        stable=$((tick-since))
        [ "$stable" -ge 500 ] && break
    else
        first=""
        stable=0
    fi
    if [ "$stable" -gt 450 ]; then
        $BB usleep $(((500-stable)*10000))
    else
        $BB usleep 500000
    fi
done
echo "receiver pid $first, stable for $stable centiseconds after $i checks"
if [ "$stable" -ge 500 ]; then
    echo "receiver is up with the library"
else
    echo "receiver did not stay up: reverting"
    /system/bin/sh $D/revert.sh
fi
