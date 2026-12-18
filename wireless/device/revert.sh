#!/system/bin/sh
# Puts the factory CarPlay receiver back. Run as root. Exits 0 only if the factory receiver is running without
# libwcp.so and the media service has restarted.
BB=/system/xbin/busybox
MCSV=com.mitsubishielectric.ada.framework.mcservice
$BB umount /system/bin/jmcs
LIB=/system/vendor/lib/libmedia_core_service_jni.so
# Lazily: the media service is using the file. It loads the original when mcreset below restarts it.
$BB grep -q " $LIB " /proc/mounts && $BB umount -l $LIB
OLD=$($BB pidof $MCSV)
# Stop the receiver through init. mcreset finds the receiver only by the name /system/bin/jmcs, and the test receiver
# runs as /data/local/crv-wcp/jmcs, so mcreset alone left it running (test 12).
stop jmcs
sleep 1
# The car's own recovery: kills the media service, restarts mdnsd, starts jmcs (now the factory file). Stopping only
# the receiver during a live wireless session (test 11) deadlocked the media service before it ran mcreset itself:
# the CarPlay icon stayed, the screen froze, and wired CarPlay could not start until mcreset ran.
/system/vendor/bin/mcreset
sleep 4
J=$($BB pidof jmcs)
NEW=$($BB pidof $MCSV)
CMD=""
WCP=""
for p in $J; do
    CMD="$CMD$($BB tr '\0' ' ' < /proc/$p/cmdline)"
    WCP="$WCP$($BB grep -l libwcp /proc/$p/maps 2>/dev/null)"
done
echo "receiver: pid $J ($CMD), libwcp loaded: ${WCP:-no}; media service $OLD -> $NEW"
case "$CMD" in /system/bin/jmcs*) ;; *) exit 1 ;; esac
[ -z "$WCP" ] && [ -n "$NEW" ] && [ "$NEW" != "$OLD" ]
