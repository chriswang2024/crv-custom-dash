#!/system/bin/sh
# Wireless CarPlay controller for the 2022 CR-V MY16ADA head unit (see wireless/README.md). Dashi invokes "start"
# once per ignition and "stop" at switch-off. Nothing under /system is written: the receiver and one media
# library are replaced by temporary bind mounts, and a reboot undoes them.
# Starting Wi-Fi AP mode disconnects hotspot ADB. Everything runs on the unit.
D=/data/local/crv-wcp
BB=/system/xbin/busybox
SELF=$D/wireless.sh
DASH=/data/data/com.crv.dash
ACTIVE=$DASH/files/wireless.active
READY=/data/data/com.crv.wcp/files/wireless.phone
R=$D/session
STATUS=$D/wireless.status
CHANNEL=/data/data/com.crv.wcp/files/wireless.channel
RECORDER=$D/trial-18.sh
CONF=/data/misc/wifi/crv_hostapd.conf
LIB=/system/vendor/lib/libmedia_core_service_jni.so
MEDIA=com.mitsubishielectric.ada.framework.mcservice
MODULES=/system/lib/modules/compat
PASSENGER_USB=/sys/devices/platform/tegra-ehci.1
USB_HUB_DRIVER=/sys/bus/usb/drivers/hub
BOOT=$(cat /proc/sys/kernel/random/boot_id)
umask 077
cd "$D" || exit 1
case "$1" in
    start|stop|recover)
        # A fresh, disabled install needs no connection or recovery.
        if [ "$1" = stop ] && [ ! -f "$R/boot" ] && [ ! -f "$R/wanted" ] && [ ! -f "$D/wifi.pending" ]; then
            if [ ! -f "$STATUS" ]; then echo idle > "$STATUS"; chmod 644 "$STATUS"; fi
            exit 0
        fi
        if ! $BB grep -q ' /system .*shared:' /proc/self/mountinfo; then
            exec /system/bin/sh "$D/dispatch.sh" "$1"
        fi
        ;;
esac
mkdir -p "$R" || exit 1

# Persistent state lives under a root-owned directory, never on shared storage.
record() { echo "$2" > "$R/$1.tmp.$$" && $BB mv -f "$R/$1.tmp.$$" "$R/$1"; }
read_state() { cat "$R/$1" 2>/dev/null; }
trace() { echo "$($BB date '+%Y-%m-%d %H:%M:%S') $*" >> "$R/session.log"; }
publish() {
    echo "$1" > "$STATUS.$$" && chmod 644 "$STATUS.$$" && $BB mv -f "$STATUS.$$" "$STATUS"
    trace "$@"
}
hash() { [ "$($BB md5sum "$1" | $BB cut -d' ' -f1)" = "$2" ]; }
mounted() { $BB grep -qE ' (/system/bin/jmcs|/system/vendor/lib/libmedia_core_service_jni.so) ' /proc/mounts; }
factory() {
    ! mounted &&
        hash /system/bin/jmcs e0fcd24263738804ee29702e61924896 &&
        hash "$LIB" 2470d8b83c1a157278d9ed1f61db622e
}
checked_files() {
    factory &&
        hash apply.sh 73cd1a380353ab42b6b5f156ce80c400 &&
        hash revert.sh 47d71927d9180ef5e0293d7693bd2be3 &&
        hash wrapper.sh 581c0cb53167513f020badeb52adb8de &&
        hash libwcp.so c16bfda052ac3969cb823ae1f6f4bc1a &&
        hash libmedia_core_service_jni.so 39c7a4ba84575332fe4aec5b591fdf61
}
passenger_hub() {
    local bus hub
    for bus in "$PASSENGER_USB"/usb*; do
        hub="$bus/${bus##*/usb}-0:1.0"
        [ -d "$hub" ] || continue
        echo "$hub"
        return 0
    done
    return 1
}
passenger_charge_only() {
    local hub
    hub=$(passenger_hub) || return 1
    [ -L "$hub/driver" ] || return 1
    # Leave the host controller and its power supply up. With the root hub
    # driver detached, Honda's receiver never sees a passenger USB attach.
    record passenger_usb yes || return 1
    echo "${hub##*/}" > "$USB_HUB_DRIVER/unbind" || return 1
    [ ! -L "$hub/driver" ] || return 1
    trace "passenger USB set to charge only"
}
restore_passenger_usb() {
    local hub
    [ -f "$R/passenger_usb" ] || return 0
    # Honda can remove the controller at key-off. Its newly enumerated hub
    # binds to the driver automatically on wake.
    hub=$(passenger_hub) || return 0
    [ ! -L "$hub/driver" ] || return 0
    echo "${hub##*/}" > "$USB_HUB_DRIVER/bind" || return 1
    [ -L "$hub/driver" ] || return 1
    trace "passenger USB data restored"
}
cable() {
    local bus port id_vendor
    # The driver-side CarPlay port uses tegra-ehci.0 in host mode. The
    # passenger port is on a different controller. Match the physical path
    # so an Apple device on the passenger port does not claim wired priority.
    for bus in /sys/devices/platform/tegra-ehci.0/usb*; do
        [ -d "$bus" ] || continue
        port="/sys/bus/usb/devices/${bus##*/usb}-1"
        for id_vendor in "$port/idVendor" "$port".*/idVendor; do
            [ -r "$id_vendor" ] || continue
            case "$($BB cat "$id_vendor" 2>/dev/null)" in 05ac|05AC) return 0;; esac
        done
    done
    # The driver port switches to gadget mode for CarPlay. Its host entry
    # can disappear between polls, so check for a live USB network link
    # before CarPlay opens its wired socket. usb0 exists even when unplugged.
    if [ "$($BB cat /sys/class/net/usb0/carrier 2>/dev/null)" = 1 ]; then
        return 0
    fi
    $BB awk '$2 ~ /:1B58$/ && $2 !~ /^012BA8C0:/ && $4=="01" {found=1}
        END {exit !found}' /proc/net/tcp /proc/net/tcp6 2>/dev/null
}
# IP 192.168.43.1, TCP 7000. A DHCP lease is not a CarPlay session.
session() { $BB grep -qE ' 012BA8C0:1B58 [0-9A-F]{2}2BA8C0:[0-9A-F]{4} 01 ' /proc/net/tcp; }
lease() {
    [ "$(read_state wanted)" = "$ticket" ] && [ -f "$ACTIVE" ] || return 1
    stamp=$($BB stat -c %Y "$ACTIVE") || return 1
    age=$(($($BB date +%s) - stamp))
    [ "$age" -ge -2 ] && [ "$age" -le 20 ]
}
check() {
    record pulse "$($BB cut -d. -f1 /proc/uptime)"
    lease || { reason="disabled or dashboard stopped"; exit 0; }
    cable && { reason="USB present"; exit 0; }
    return 0
}
pause() {
    until_tick=$1
    while [ "$until_tick" -gt 0 ]; do
        sleep 1
        check
        until_tick=$((until_tick - 1))
    done
}
# Terminate only processes launched here. Do not touch unrelated APs on
# reboot or a different service that has since reused one of the PIDs.
terminate() {
    pid=$(read_state "$1")
    case "$pid" in ''|*[!0-9]*) return;; esac
    if [ -r "/proc/$pid/cmdline" ] && $BB tr '\0' ' ' < "/proc/$pid/cmdline" | $BB grep -Fq "$2"; then
        kill "$pid" 2>/dev/null
    fi
}
# This firmware ships am, svc and settings as shell text without a shebang.
helper() { $BB timeout -t 8 /system/bin/sh /system/bin/am startservice --user 0 -n com.crv.wcp/.AuthStart "$@"; }
stop_helper() { $BB timeout -t 6 /system/bin/sh /system/bin/am force-stop com.crv.wcp; }
ap_ready() {
    [ "$(cat /sys/class/net/wlan0/operstate 2>/dev/null)" = up ] &&
        [ "$(cat /sys/class/net/wlan0/carrier 2>/dev/null)" = 1 ]
}
client_down() {
    # Android reports DriverUnloadedState even when wlcore and wlan0 stay
    # registered. IFF_UP clears when the client interface is actually down.
    [ -e /sys/class/net/wlan0 ] || return 0
    read -r flags < /sys/class/net/wlan0/flags || return 1
    case "$flags" in 0x[0-9a-fA-F]*) ;; *) return 1;; esac
    [ $((flags & 1)) = 0 ]
}
request_channel() {
    check
    # Test switch (December 18): with the phone already on Bluetooth, our own request gave sound but no CarPlay
    # screen while Honda's service kept asking and failing. Touch $D/no-own-request to leave the asking to Honda.
    if [ -f "$D/no-own-request" ]; then trace "own channel request switched off, waiting for Honda"; return 0; fi
    if ! session; then
        trace "requesting channel"
        helper --ez connect true --es prepared "$ticket"
    fi
}
# The helper's own account of the channel request, kept here because the Android log is gone after a reboot.
trace_helper() {
    [ -f "$CHANNEL" ] || return 0
    total=$($BB wc -l < "$CHANNEL")
    total=$((total))
    [ "$total" -gt "$helper_lines" ] || return 0
    $BB sed -n "$((helper_lines+1)),${total}p" "$CHANNEL" | $BB tr -cd 'a-zA-Z0-9 ,\n-' | while read -r line; do
        trace "helper: $line"
    done
    helper_lines=$total
}
# Wi-Fi joined without a CarPlay connection is a different failure from never joining.
trace_station() {
    [ "$joined" = no ] || return 0
    if $BB awk '$1 ~ /^192\.168\.43\./ && $3 == "0x2" && $6 == "wlan0" {found=1} END {exit !found}' /proc/net/arp; then
        trace "phone on the car's Wi-Fi"
        joined=yes
    fi
}
# Honda's own key-off power-down cuts USB and Wi-Fi about 8 s after key-off, and logs "USBn VBUS OFF" for it. Wake
# logs "USBn VBUS ON". The Wi-Fi driver must not be brought back between the two: it receives packets about ten
# times a second, each one holds a wake lock, the unit cannot suspend, and it reset itself when the ignition came
# on (December 18, /proc/last_kmsg). Before the power-down, enabling Wi-Fi is harmless: Honda takes it down itself.
powered_down() {
    last=$($BB timeout -t 5 dmesg 2>/dev/null | $BB grep -E 'USB[0-9] VBUS O(N|FF)$' | $BB tail -n 1)
    case "$last" in *'VBUS OFF') return 0;; esac
    return 1
}
# Wi-Fi was left off for the key-off. Enable it once the unit has woken, whether this process or a later run gets
# there first. A cold boot clears the dmesg history, so the next run finds nothing powered down and enables it.
wifi_pending() {
    [ -f "$D/wifi.pending" ] || return 0
    if powered_down; then return 0; fi
    if $BB timeout -t 8 /system/bin/sh /system/bin/svc wifi enable; then
        $BB rm -f "$D/wifi.pending"
        trace "Wi-Fi switched on after wake"
    else
        trace "Wi-Fi did not switch on after wake"
    fi
}
wait_for_wake() {
    $BB setsid /system/bin/sh "$SELF" wifi-wake 9>&- </dev/null >/dev/null 2>&1 &
}
# True when a media service process maps our patched library. The recorder uses the same inode comparison.
media_patched() {
    patched=$($BB stat -c %i "$D/${LIB##*/}")
    for pid in $($BB pidof "$MEDIA"); do
        inode=$($BB awk -v lib="/${LIB##*/}" 'index($6, lib) { print $5; exit }' "/proc/$pid/maps" 2>/dev/null)
        [ "$inode" = "$patched" ] && return 0
    done
    return 1
}
# After a resume from suspend, Honda's media service can survive the receiver restart still holding the factory
# library (December 18: pid unchanged for two minutes). Honda's own channel requests then fail at once, because
# only the patched library lets authentication start with no iPhone on USB. The same stop-then-mcreset that
# revert.sh uses restarts the media service, which now loads the library mounted over the factory one.
ensure_patched_media() {
    j=0
    while [ -z "$($BB pidof "$MEDIA")" ] && [ "$j" -lt 20 ]; do $BB usleep 500000; j=$((j+1)); done
    media_patched && return 0
    trace "media service still holds the factory library, restarting it"
    stop jmcs
    sleep 1
    $BB timeout -t 20 /system/vendor/bin/mcreset >/dev/null 2>&1 || trace "mcreset reported an error"
    j=0
    while [ "$j" -lt 40 ]; do
        $BB usleep 500000; j=$((j+1))
        if media_patched && [ -n "$($BB pidof jmcs)" ]; then trace "media service restarted with the wireless library"; return 0; fi
    done
    trace "media service did not pick up the wireless library"
    return 1
}
# Anything of ours still mounted or running. Only then is there something to revert.
ours_loaded() {
    if mounted; then why="files still mounted"; return 0; fi
    for pid in $($BB pidof jmcs); do
        if $BB grep -qE 'libwcp.so|crv-wcp/jmcs' "/proc/$pid/maps" 2>/dev/null; then why="wireless receiver still running"; return 0; fi
    done
    # By device and inode: once it is lazily unmounted, the mapped library no longer shows its name.
    patched=$($BB stat -c %D:%i "$D/${LIB##*/}")
    for pid in $($BB pidof "$MEDIA"); do
        if $BB awk -v patched="$patched" '{sub(":", "", $4)} $4 ":" $5 == patched {found=1} END {exit !found}' \
                "/proc/$pid/maps" 2>/dev/null; then
            why="wireless media library still loaded"
            return 0
        fi
    done
    return 1
}
# Honda restarts the receiver and the media service itself about 11 s after key-off, wireless or not. A single
# look can land between the two, so give them time to be back before calling the cleanup failed.
wait_factory() {
    i=0
    while :; do
        if ! ours_loaded; then
            if [ -z "$($BB pidof jmcs)" ]; then why="no receiver running"
            elif [ -z "$($BB pidof "$MEDIA")" ]; then why="no media service running"
            else return 0; fi
        fi
        [ "$i" -lt 40 ] || return 1
        $BB usleep 500000
        i=$((i+1))
    done
}
# Once per cleanup. Called as soon as the access point is down, so that Wi-Fi is back before Honda's power-down
# and Honda takes it down again itself. If the power-down already ran, leave it off until wake.
wifi_restored=no
restore_wifi() {
    [ "$wifi_restored" = no ] || return 0
    [ -f "$R/wifi" ] || return 0
    wifi_restored=yes
    [ "$(read_state wifi)" = on ] || return 0
    if powered_down; then
        trace "Honda's key-off power-down already ran, Wi-Fi stays off until wake"
        echo on > "$D/wifi.pending" && wait_for_wake
        return 0
    fi
    $BB timeout -t 8 /system/bin/sh /system/bin/svc wifi enable || { ok=no; trace "Wi-Fi did not switch on"; }
}
# This also runs when the owner process died or power failed. A cold boot
# already removed temporary mounts, so skip media resets across boot IDs.
restore() {
    [ -f "$R/boot" ] || return 0
    publish stopping "$reason"
    ok=yes
    wifi_restored=no
    if [ "$(read_state boot)" = "$BOOT" ]; then
        terminate dhcp "$R/udhcpd.conf"
        terminate ap "$CONF"
        terminate logger "$R/events"
        if [ -f "$R/wifi" ]; then
            $BB ifconfig wlan0 0.0.0.0
            $BB ifconfig wlan0 down
            for mod in $(read_state modules); do rmmod "$mod"; done
        fi
        restore_wifi
        if [ -f "$R/applied" ]; then
            # A second revert is not harmless. After trial 18 it killed a media service that was still
            # starting, Android dropped it, and Honda's apps were left without one until a reboot.
            if ours_loaded; then
                # Test 11 deadlocked mcservice when only jmcs was stopped.
                $BB timeout -t 20 /system/bin/sh "$D/revert.sh" || trace "revert did not confirm, checking again"
                # Test 13 left a stale CarPlay icon and a frozen activity.
                # During a USB handoff the factory receiver can already have
                # opened the wired screen, so leave the CarPlay UI alone.
                if [ "$reason" != "USB present" ] && ! cable; then
                    helper --ez stop true
                    sleep 3
                    if ! cable && $BB timeout -t 4 dumpsys window windows |
                            $BB grep -i 'mCurrentFocus=.*carplay' >/dev/null; then
                        $BB timeout -t 5 /system/bin/sh /system/bin/am start -a android.intent.action.MAIN -c android.intent.category.HOME
                    fi
                fi
            fi
        fi
        if [ -f "$R/helper" ]; then stop_helper; fi
        if [ -f "$R/applied" ] && ! wait_factory; then ok=no; trace "$why"; fi
        restore_passenger_usb || { ok=no; trace "passenger USB data could not be restored"; }
    fi
    if [ -f "$R/wifi" ]; then
        $BB rm -f "$CONF" "$D/wcp.conf"
        restore_wifi
    fi
    $BB rm -f "$R/udhcpd.leases" "$R/udhcpd.conf" "$R/udhcpd.pid" "$R/events" "$R/events.1"
    if [ -f "$R/applied" ]; then factory || { ok=no; trace "factory files not back"; }; fi
    if [ "$ok" != yes ]; then
        publish failed "factory restoration needs inspection"
        return 1
    fi
    $BB rm -f "$R/ap" "$R/dhcp" "$R/modules" "$R/logger" "$R/wifi" "$R/helper" "$R/live" "$R/applied" \
        "$R/passenger_usb" "$R/boot"
    publish wired "$reason"
}
finish() {
    trap - EXIT
    trap '' INT TERM HUP
    trace_helper
    # Never unmount while the bounded activation script is still running.
    if [ -n "$activation" ]; then wait "$activation"; fi
    rm -f "$R/owner"
    restore
}
# Watchdog is detached with no lock descriptor. All normal cleanup is done
# in the owner process. A stale owner must release the lock before recovery.
watch() {
    while [ "$(read_state owner)" = "$ticket" ]; do
        sleep 5
        [ "$(read_state owner)" = "$ticket" ] || return
        [ -d "/proc/$parent" ] || break
        pulse=$(read_state pulse)
        [ -n "$pulse" ] || break
        [ "$(($($BB cut -d. -f1 /proc/uptime) - pulse))" -lt 50 ] && continue
        if $BB tr '\0' ' ' < "/proc/$parent/cmdline" | $BB grep -Fq "$SELF run $ticket"; then
            kill -TERM "$parent"
            sleep 8
            if [ "$(read_state owner)" = "$ticket" ] && [ -d "/proc/$parent" ]; then
                kill -KILL "$parent"
            fi
        fi
        break
    done
    [ "$(read_state owner)" = "$ticket" ] && /system/bin/sh "$SELF" recover
}

run() {
    exec 9>>"$D/wireless.lock"
    if [ "$ticket" = recover ]; then
        $BB flock -n 8 8>&9 || return 0
    else
        $BB flock -x 8 8>&9 || return 1
    fi
    # Everything from recovery through final verification is serialized.
    # Detach the daemons without fd 9 so a crashed controller frees the lock.
    exec > "$R/console.log" 2>&1
    reason="previous run interrupted"
    restore || return 1
    wifi_pending
    rm -f "$R/owner"
    if [ "$ticket" = recover ]; then
        if [ "$(read_state wanted)" = off ]; then publish idle; fi
        return
    fi
    [ "$(read_state wanted)" = "$ticket" ] || return 0
    # The last three attempts, so that one after a reboot cannot erase the one before it.
    [ ! -f "$R/session.1.log" ] || $BB mv -f "$R/session.1.log" "$R/session.2.log"
    [ ! -f "$R/session.log" ] || $BB mv -f "$R/session.log" "$R/session.1.log"
    : > "$R/session.log"
    helper_lines=0
    joined=no
    publish starting
    trace "boot $BOOT"
    # Only after a trial was armed, to carry its recording across a reboot.
    if [ -f "$D/trial18-armed" ] && [ -f "$RECORDER" ]; then
        $BB setsid /system/bin/sh "$RECORDER" resume 9>&- </dev/null >/dev/null 2>&1 &
    fi
    if ! lease || cable; then publish wired "dashboard inactive or USB present"; return; fi
    if [ -e "$DASH/files/wifi_test_running" ] || [ -e "$D/running" ] ||
            [ -z "$BOOT" ] || ! checked_files; then
        publish wired "incompatible files or another test"
        return 1
    fi
    password=$($BB sed -n 's/.*name="password">\([^<]*\)<.*/\1/p' "$DASH/shared_prefs/wifi_test.xml")
    case "$password" in ''|*[!a-z0-9]*) publish wired "no saved AP key"; return 1;; esac
    if [ "${#password}" -lt 8 ] || [ "${#password}" -gt 63 ]; then publish wired "invalid AP key"; return 1; fi
    reason="wireless unavailable"
    activation=""
    record boot "$BOOT" || return 1
    trap finish EXIT
    trap 'exit 1' INT TERM HUP
    check
    record owner "$ticket" || exit 1
    $BB setsid /system/bin/sh "$SELF" watch "$ticket" "$$" 9>&- </dev/null >/dev/null 2>&1 &
    passenger_charge_only || { reason="could not set passenger USB to charge only"; exit 1; }
    record helper yes || exit 1
    if $BB pidof com.crv.wcp >/dev/null; then stop_helper || exit 1; fi
    $BB rm -f "$CHANNEL"
    helper --es prepare "$ticket" || exit 1
    # Read the original setting while the helper waits for hands-free.
    wifi=$($BB timeout -t 5 /system/bin/sh /system/bin/settings get global wifi_on)
    case "$wifi" in
        1|2) original=on;;
        0|3) original=off;;
        *) reason="could not read Wi-Fi state"; exit 1;;
    esac
    i=0
    while [ "$(cat "$READY" 2>/dev/null)" != "$ticket" ]; do
        [ "$i" -lt 168 ] || { reason="no ready hands-free phone"; exit 1; }
        $BB usleep 250000
        i=$((i+1))
        if [ $((i % 4)) = 0 ]; then check; fi
    done
    check
    trace "phone ready"
    # Same AP configuration and password as the successful parked test.
    record wifi "$original" || exit 1
    $BB timeout -t 8 /system/bin/sh /system/bin/svc wifi disable || exit 1
    i=0
    while [ "$(getprop init.svc.wpa_supplicant)" = running ] ||
          [ "$(getprop init.svc.p2p_supplicant)" = running ]; do
        [ "$i" -lt 20 ] || exit 1
        pause 1
        i=$((i+1))
    done
    # Only check interface state after both supplicants have stopped.
    # Keep the old grace period if the driver leaves the interface up.
    i=0
    while [ "$i" -lt 6 ]; do
        if client_down; then trace "client interface down"; break; fi
        $BB usleep 500000
        i=$((i+1))
    done
    # Give the last SDIO module time to unload after the interface vanishes.
    if [ "$i" -lt 6 ] && [ "$original" = on ]; then $BB usleep 500000; fi
    check
    trace "client Wi-Fi stopped"
    loaded=""
    for mod in compat cfg80211 mac80211 wlcore wl18xx wlcore_sdio; do
        if [ ! -d "/sys/module/$mod" ] && insmod "$MODULES/$mod.ko"; then
            loaded="$mod $loaded"
            record modules "$loaded" || exit 1
        fi
    done
    i=0
    while [ ! -e /sys/class/net/wlan0 ]; do
        [ "$i" -lt 10 ] || exit 1
        pause 1
        i=$((i+1))
    done
    $BB printf 'ssid=CRV-Test\npassphrase=%s\nchannel=149\n' "$password" > "$D/wcp.conf" || exit 1
    # mksh here-documents try to write under /sqlite_stmt_journals, absent on this unit.
    $BB printf '%s\n' interface=wlan0 driver=nl80211 ssid=CRV-Test country_code=US \
        ieee80211n=1 wmm_enabled=1 auth_algs=1 wpa=2 wpa_key_mgmt=WPA-PSK rsn_pairwise=CCMP \
        "wpa_passphrase=$password" hw_mode=a channel=149 > "$CONF" || exit 1
    unset password
    chown wifi.wifi "$CONF" && chmod 660 "$CONF" || exit 1
    /system/bin/hostapd "$CONF" 9>&- >/dev/null 2>&1 &
    ap=$!
    record ap "$ap" || exit 1
    trace "access point starting"
    i=0
    while [ "$i" -lt 16 ]; do
        $BB usleep 500000
        [ -d "/proc/$ap" ] || { reason="access point ended"; exit 1; }
        if ap_ready; then trace "access point up"; break; fi
        i=$((i+1))
        if [ $((i % 2)) = 0 ]; then check; fi
    done
    # Some drivers only report carrier once the first station joins.
    if [ "$i" = 16 ]; then trace "access point using legacy wait"; fi
    [ -d "/proc/$ap" ] || exit 1
    $BB ifconfig wlan0 192.168.43.1 netmask 255.255.255.0 up || exit 1
    $BB printf '%s\n' 'start 192.168.43.10' 'end 192.168.43.50' 'interface wlan0' \
        "lease_file $R/udhcpd.leases" "pidfile $R/udhcpd.pid" 'option subnet 255.255.255.0' \
        'option lease 600' > "$R/udhcpd.conf" || exit 1
    : > "$R/udhcpd.leases"
    $BB udhcpd -f "$R/udhcpd.conf" 9>&- >/dev/null 2>&1 &
    dhcp=$!
    record dhcp "$dhcp" || exit 1
    check
    record applied yes || exit 1
    reason="receiver activation failed"
    trace "receiver starting"
    $BB timeout -t 25 /system/bin/sh "$D/apply.sh" &
    activation=$!
    seen=no
    i=0
    # Honda opens the phone's channel itself about 4 s after many receiver restarts. Its
    # bluetoothConnect first halts a channel that is already coming up, so asking during
    # apply.sh's 5 s and 12 s health checks could leave the phone with neither. Only watch here.
    # A cancelled attempt always joins apply.sh before rolling back.
    while [ "$i" -lt 30 ] && kill -0 "$activation" 2>/dev/null; do
        $BB usleep 500000
        i=$((i+1))
        if [ $((i % 2)) = 0 ]; then check; trace_helper; trace_station; fi
        if [ "$seen" = no ] && session; then trace "wireless socket up"; seen=yes; fi
    done
    wait "$activation"
    applied=$?
    activation=""
    [ "$applied" = 0 ] || exit 1
    mounted || exit 1
    record live yes || exit 1
    check
    # A phone that is already connected must not lose its session to a media restart.
    if [ "$seen" = no ] && ! session; then ensure_patched_media || true; fi
    receiver=$($BB pidof jmcs)
    reason="receiver process not found"
    case "$receiver" in ''|*[!0-9]*) exit 1;; esac
    # A working phone can already have connected during apply.sh's 12-second
    # observation. A missing buffered log line must never tear down that session.
    if ! $BB grep -q libwcp.so "/proc/$receiver/maps"; then
        reason="wireless library not mapped"
        session || exit 1
    fi
    echo "receiver $receiver running"
    trace "receiver verified"
    # The helper does nothing if the phone has attached, and asks again only if it has not.
    if [ "$seen" = no ]; then
        request_channel || echo "channel request failed, waiting for automatic attach"
    fi
    ready=0
    i=0
    lost=0
    quiet=0
    last_rx=""
    while :; do
        check
        for pid in "$ap" "$dhcp" "$receiver"; do
            [ -d "/proc/$pid" ] || { reason="receiver or network process ended"; exit 1; }
        done
        trace_helper
        trace_station
        if [ "$ready" = 0 ]; then
            # The receiver port on the AP, plus live traffic, distinguishes a
            # wireless session from a USB connection or an idle DHCP lease.
            if session; then
                publish connected
                ready=1
            elif [ "$i" -ge 80 ]; then
                reason="wireless negotiation timed out"
                exit 1
            fi
        else
            if session; then lost=0; else lost=$((lost+2)); fi
            # A missing phone can leave the control socket established.
            read -r rx < /sys/class/net/wlan0/statistics/rx_packets || { reason="no Wi-Fi interface"; exit 1; }
            if [ "$rx" = "$last_rx" ]; then quiet=$((quiet+2)); else quiet=0; fi
            last_rx=$rx
            if [ "$lost" -ge 6 ] || [ "$quiet" -ge 20 ]; then reason="wireless link ended"; exit 0; fi
        fi
        sleep 2
        i=$((i+2))
    done
}

case "$1" in
    status) cat "$STATUS" 2>/dev/null || echo idle; exit 0;;
    run) ticket=$2; run; exit $?;;
    watch) ticket=$2; parent=$3; watch; exit $?;;
    wifi-wake)
        # Frozen while the unit sleeps. Whichever run sees the wake first switches Wi-Fi on.
        while [ -f "$D/wifi.pending" ] && powered_down; do sleep 5; done
        wifi_pending
        exit 0;;
    recover) next=recover;;
    stop) record wanted off || exit 1; next=recover;;
    start)
        next="$$-$($BB date +%s)"
        record wanted "$next" || exit 1
        ;;
    *) echo "expected start, stop, recover or status"; exit 2;;
esac
$BB setsid /system/bin/sh "$SELF" run "$next" </dev/null >/dev/null 2>&1 &
sleep 1
