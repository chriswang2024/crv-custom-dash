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
$BB cp /system/bin/jmcs $D/jmcs || exit 1
$BB cmp /system/bin/jmcs $D/jmcs || exit 1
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
first=""
stable=0
i=0
while [ "$i" -lt 28 ]; do
    $BB usleep 500000
    i=$((i+1))
    now=$($BB pidof jmcs)
    if [ -n "$now" ] && netstat -an | $BB grep -q ':7000 .*LISTEN'; then
        if [ "$now" = "$first" ]; then stable=$((stable+1)); else first=$now; stable=0; fi
        [ "$stable" -ge 10 ] && break
    else
        first=""
        stable=0
    fi
done
echo "receiver pid $first, stable for $stable half seconds, after $i"
if [ "$stable" -ge 10 ]; then
    echo "receiver is up with the library"
else
    echo "receiver did not stay up: reverting"
    /system/bin/sh $D/revert.sh
fi
