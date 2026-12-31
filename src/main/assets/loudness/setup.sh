#!/system/bin/sh
# Called by Dashi with its existing root permission. Only the receiver path is bind-mounted.
B=/system/xbin/busybox
D=/data/local/crv-loudness
ASSETS=/data/data/com.crv.dash/files/loudness
CONTROL=/data/data/com.crv.dash/files/loudness.control
RECEIVER=/system/bin/jmcs
EXPECTED=304432a07bb61291c5e7bebd9b69befe68a477cd94a714a39db5c55f671f065a

case "$1" in enable|disable) ;; *) exit 2;; esac
if ! $B grep -q ' /system .*shared:' /proc/self/mountinfo; then
    # This kernel predates mount namespace handles. Use the existing on-device ADB
    # transport, as Dashi does for the other receiver supervisor.
    if [ "$2" = shared ]; then echo error; exit 1; fi
    $B mkdir -p "$D" || exit 1
    exec 8>>"$D/dispatch.lock"
    $B flock -x 7 7>&8 || exit 1
    export ANDROID_ADB_SERVER_PORT=5062
    client() {
        local seconds=$1
        shift
        $B timeout -t "$seconds" /system/bin/adb "$@" 8>&-
    }
    trap 'client 5 kill-server >/dev/null 2>&1' EXIT
    client 10 connect 127.0.0.1:5555 >/dev/null || exit 1
    [ "$(client 5 -s 127.0.0.1:5555 get-state)" = device ] || exit 1
    client 20 -s 127.0.0.1:5555 shell su -c "/system/bin/sh $ASSETS/setup.sh $1 shared"
    exit $?
fi

umask 077
$B mkdir -p "$D" || exit 1
exec 9>>"$D/lock"
$B flock -x 8 8>&9 || exit 1

bound_to() {
    [ -f "$1" ] &&
        [ "$($B stat -c %d:%i "$RECEIVER")" = "$($B stat -c %d:%i "$1")" ]
}

ours() {
    bound_to "$D/launcher" || bound_to "$D/wrapper.sh"
}

mounted() {
    $B grep -qE ' (/system/bin/jmcs|/system/vendor/lib/libmedia_core_service_jni.so) ' /proc/mounts
}

carplay_connected() {
    local bus
    # During USB negotiation the iPhone can be present before usb0 comes up.
    for bus in /sys/devices/platform/tegra-ehci.0/usb*; do
        [ -d "$bus" ] || continue
        $B grep -qix 05ac "/sys/bus/usb/devices/${bus##*/usb}-1/idVendor" 2>/dev/null && return 0
    done
    [ "$($B cat /sys/class/net/usb0/carrier 2>/dev/null)" = 1 ] ||
        $B awk '$2 ~ /:1B58$/ && $4 == "01" {found=1} END {exit !found}' /proc/net/tcp /proc/net/tcp6
}

defer_if_busy() {
    if [ "$(getprop sys.hmi_service_keyoff)" = 1 ]; then echo off; exit 0; fi
    if carplay_connected; then echo unplug; exit 0; fi
}

receiver_ready() {
    local pid inode
    inode=$($B stat -c %i "$D/libcrv_loudness.so") || return 1
    for pid in $($B pidof jmcs); do
        # The old shell wrapper can still be running after an app upgrade.
        [ "$($B tr '\000' '\n' < "/proc/$pid/cmdline" | $B head -n 1)" = "$RECEIVER" ] || continue
        $B awk -v inode="$inode" '$5 == inode && $6 ~ /\/libcrv_loudness\.so$/ {found=1}
                END {exit !found}' "/proc/$pid/maps" || continue
        # AirPlay can advertise a different port. Require a wildcard TCP listener owned by jmcs.
        $B ls -l "/proc/$pid/fd" | $B awk '
            FILENAME == "-" && $NF ~ /^socket:\[[0-9]+\]$/ {
                owned[substr($NF, 9, length($NF) - 9)] = 1
            }
            FILENAME != "-" && $4 == "0A" && $2 ~ /^0+:[0-9A-F]+$/ && ($10 in owned) {found=1}
            END {exit !found}' - /proc/net/tcp /proc/net/tcp6 && return 0
    done
    return 1
}

# Leaving the running receiver alone lets the control file switch it to stock during playback.
# Removing the mount makes its next start wholly factory.
if [ "$1" = disable ]; then
    if ours && ! $B umount "$RECEIVER"; then echo error; exit 1; fi
    echo off
    exit 0
fi

if [ ! -f "$CONTROL" ]; then echo off; exit 0; fi
if ! ours && mounted; then echo busy; exit 0; fi
if ! bound_to "$D/wrapper.sh" && $B cmp "$ASSETS/launcher" "$D/launcher" >/dev/null 2>&1 &&
        $B cmp "$ASSETS/libcrv_loudness.so" "$D/libcrv_loudness.so" >/dev/null 2>&1 && receiver_ready; then
    # Turning the switch off removes the mount, but the running receiver can still be reused.
    if ! ours; then
        if mounted; then echo busy; exit 0; fi
        $B mount -o bind "$D/launcher" "$RECEIVER" || exit 1
    fi
    echo ready
    exit 0
fi
defer_if_busy

# Unmount our previous version before replacing its inode. A bind mount keeps
# pointing at the old file even after a rename.
if ours; then
    if ! bound_to "$D/launcher" || ! $B cmp "$ASSETS/launcher" "$D/launcher"; then
        $B umount "$RECEIVER" || exit 1
    fi
fi
if ! ours; then
    if mounted; then echo busy; exit 0; fi
    actual=$($B sha256sum "$RECEIVER")
    if [ "${actual%% *}" != "$EXPECTED" ]; then echo unsupported; exit 0; fi
    # The old receiver may still be executing the copy during migration.
    $B cp "$RECEIVER" "$D/jmcs.next" && $B cmp "$RECEIVER" "$D/jmcs.next" &&
        chmod 755 "$D/jmcs.next" && $B mv -f "$D/jmcs.next" "$D/jmcs" || exit 1
    $B cp "$ASSETS/launcher" "$D/launcher.next" &&
        chmod 755 "$D/launcher.next" && $B mv -f "$D/launcher.next" "$D/launcher" || exit 1
fi
$B cp "$ASSETS/libcrv_loudness.so" "$D/libcrv_loudness.next" &&
    $B mv -f "$D/libcrv_loudness.next" "$D/libcrv_loudness.so" &&
    chmod 755 "$D/libcrv_loudness.so" || exit 1
if [ ! -f "$CONTROL" ]; then echo off; exit 0; fi
defer_if_busy
if ! ours; then
    if mounted; then echo busy; exit 0; fi
    $B mount -o bind "$D/launcher" "$RECEIVER" || exit 1
fi
if receiver_ready; then echo ready; exit 0; fi

stop jmcs
sleep 2
start jmcs
for attempt in 1 2 3 4 5 6 7 8 9 10; do
    if receiver_ready; then echo ready; exit 0; fi
    sleep 1
done

# An unsupported or failed receiver must not strand CarPlay on the launcher.
if ours && $B umount "$RECEIVER"; then
    stop jmcs
    sleep 1
    start jmcs
fi
echo error
exit 1
