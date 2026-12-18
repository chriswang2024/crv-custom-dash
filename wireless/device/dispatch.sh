#!/system/bin/sh
# On this Android 4.2 build, app processes have private /system mounts, even under su.
# Use the unit's own loopback ADB client only for the fixed, detached launchers.
# No remote host, init changes or ADB configuration changes.
D=/data/local/crv-wcp
B=/system/xbin/busybox
A=/system/bin/adb
case "$1" in
    popup_start|popup_stop) job="$D/$1.sh";;
    start|stop|recover) job="$D/wireless.sh $1";;
    check) job="$D/dispatch.sh confirm";;
    confirm) $B grep -q ' /system .*shared:' /proc/self/mountinfo && echo shared-ok; exit;;
    *) exit 2;;
esac
umask 077
exec 9>>"$D/dispatch.lock"
$B flock -x 8 8>&9 || exit 1
# Dedicated local client port, distinct from any normal developer client.
export ANDROID_ADB_SERVER_PORT=5061
client() { $B timeout -t 7 "$A" "$@" 9>&-; }
quit() { client kill-server >/dev/null 2>&1; }
trap quit EXIT
trap 'exit 1' INT TERM
i=0
while [ "$i" -lt 4 ]; do
    client connect 127.0.0.1:5555 >/dev/null
    if [ "$(client -s 127.0.0.1:5555 get-state)" = device ]; then
        client -s 127.0.0.1:5555 shell su -c "sh $job"
        exit $?
    fi
    sleep 2
    i=$((i+1))
done
exit 1
