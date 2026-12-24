#!/system/bin/sh
# Wireless CarPlay controller for the 2022 CR-V MY16ADA head unit (see wireless/README.md). Dashi invokes "start"
# once per ignition and "stop" at switch-off. Nothing under /system is written: the receiver and one media
# library are replaced by temporary bind mounts, and a reboot undoes them.
# The optional second AP interface keeps the connected Wi-Fi client up.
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
AP_VIF=dashiap0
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
hash() {
    local result
    result=$($BB md5sum "$1") && [ "${result%% *}" = "$2" ]
}
mounted() { $BB grep -qE ' (/system/bin/jmcs|/system/vendor/lib/libmedia_core_service_jni.so) ' /proc/mounts; }
factory() {
    ! mounted &&
        hash /system/bin/jmcs e0fcd24263738804ee29702e61924896 &&
        hash "$LIB" 2470d8b83c1a157278d9ed1f61db622e
}
checked_files() {
    factory &&
        hash wifi-ap 0cd10272d1ab9566f74cfbf7011ad379 &&
        hash apply.sh 6675bcaf66d2495f331ede0ae5cd3962 &&
        hash revert.sh 47d71927d9180ef5e0293d7693bd2be3 &&
        hash wrapper.sh 581c0cb53167513f020badeb52adb8de &&
        hash libwcp.so a9ee5eeb37d2eebd8b41cd15cb0e4447 &&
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
    carplay_socket wired
}
# A DHCP lease is not a CarPlay session. Match the AP's IPv4 address
# (including mapped IPv4), or the link-local IPv6 address on the second AP.
carplay_socket() {
    local current_ap_ipv6
    if [ -e "$R/ap_virtual" ] && [ -e "/sys/class/net/$AP_VIF" ]; then
        current_ap_ipv6=$($BB awk -v dev="$AP_VIF" '$4 == "20" && $6 == dev {
            for (i=1; i<=32; i+=8)
                printf "%s", toupper(substr($1,i+6,2) substr($1,i+4,2) substr($1,i+2,2) substr($1,i,2))
            exit
        }' /proc/net/if_inet6)
        # The socket can linger after the AP loses its address. Keep the last
        # address until the next attempt so that socket never claims USB priority.
        if [ -n "$current_ap_ipv6" ]; then ap_ipv6=$current_ap_ipv6; fi
    fi
    $BB awk -v mode="$1" -v ap6="$ap_ipv6" '
        $4 == "01" && $2 ~ /:1B58$/ {
            addr = substr($2, 1, length($2)-5)
            ap4 = addr == "012BA8C0" || addr == "0000000000000000FFFF0000012BA8C0"
            ap6_match = ap6 != "" && addr == ap6
            if (mode == "wired" && !ap4 && !ap6_match) found=1
            if (mode == "wireless" && (ap6_match || (ap4 && $3 ~ /2BA8C0:[0-9A-F]+$/))) found=1
        }
        END {exit !found}' /proc/net/tcp /proc/net/tcp6 2>/dev/null
}
session() { carplay_socket wireless; }
lease() {
    [ "$(read_state wanted)" = "$ticket" ] && [ -f "$ACTIVE" ] || return 1
    stamp=$($BB stat -c %Y "$ACTIVE") || return 1
    age=$(($($BB date +%s) - stamp))
    [ "$age" -ge -2 ] && [ "$age" -le 20 ]
}
# Dashi renews the lease before submitting start, even when Android just
# recreated the service. Keep the live owner's ticket in that case. The
# original controller still owns the lock, retries, and key-off cleanup.
can_resume() {
    local ticket owner pulse uptime rest age
    [ -n "$BOOT" ] && [ "$(cat "$STATUS" 2>/dev/null)" = connected ] || return 1
    ticket=$(read_state wanted)
    case "$ticket" in ''|off|*[!0-9-]*) return 1;; esac
    [ "$(read_state boot)" = "$BOOT" ] && [ -f "$R/live" ] && lease || return 1
    [ "$(getprop sys.hmi_service_keyoff)" != 1 ] && ! cable && session || return 1
    owner=$(read_state owner)
    case "$owner" in "$ticket"-[1-9]*) ;; *) return 1;; esac
    pulse=$(read_state pulse)
    case "$pulse" in ''|*[!0-9]*) return 1;; esac
    read -r uptime rest < /proc/uptime || return 1
    age=$((${uptime%%.*}-pulse))
    [ "$age" -ge 0 ] && [ "$age" -le 6 ] || return 1
    # A leftover status file and socket cannot stand in for a live owner.
    $BB ps | $BB awk -v script="$SELF" -v id="$ticket" '
        NF >= 3 && $(NF-2) == script && $(NF-1) == "run" && $NF == id {found=1}
        END {exit !found}' || return 1
    [ "$(read_state owner)" = "$owner" ] && [ "$(read_state wanted)" = "$ticket" ]
}
check() {
    record pulse "$($BB cut -d. -f1 /proc/uptime)"
    if ! lease; then
        reason="disabled or dashboard stopped"
    elif [ "$(getprop sys.hmi_service_keyoff)" = 1 ]; then
        reason="ignition off"
    elif cable; then
        reason="USB present"
    else
        return 0
    fi
    # A retry waiting between attempts has already restored the factory receiver.
    [ -f "$R/boot" ] || publish wired "$reason"
    exit 0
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
    [ "$(cat "/sys/class/net/$ap_interface/operstate" 2>/dev/null)" = up ] &&
        [ "$(cat "/sys/class/net/$ap_interface/carrier" 2>/dev/null)" = 1 ]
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
        # The prepared helper watches for this ticket. Keep the intent
        # path for older installations and for a failed marker write.
        if [ "$staged" = yes ] && $BB touch "$D/connect-$attempt_id"; then return 0; fi
        helper --ez connect true --es prepared "$attempt_id"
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
# This attempt starts with a fresh helper event file. A slow request result alone
# is inconclusive. Wait for the helper to abandon it, and let a late attach win.
channel_stalled() {
    [ "$seen" = no ] && [ "$joined" = no ] && [ -s "$CHANNEL" ] || return 1
    $BB awk '
        $0 == "request hung, not asking again" {hung=1}
        $0 == "receiver attached the phone" || $0 == "channel attached" {attached=1}
        END {exit !(hung && !attached)}' "$CHANNEL" || return 1
    # The socket can come up while we read the helper events.
    ! session
}
# Wi-Fi joined without a CarPlay connection is a different failure from never joining.
trace_station() {
    [ "$joined" = no ] || return 0
    if $BB awk -v dev="$ap_interface" '$1 ~ /^192\.168\.43\./ && $3 == "0x2" && $6 == dev {found=1}
            END {exit !found}' /proc/net/arp; then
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
    # The usual media process is ready by the end of the listener check.
    # Its mapping already identifies the PID, so skip the extra pidof.
    media_patched && return 0
    check
    j=0
    while [ -z "$($BB pidof "$MEDIA")" ] && [ "$j" -lt 20 ]; do $BB usleep 500000; j=$((j+1)); done
    media_patched && return 0
    check
    session && return 0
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
        if [ -f "$R/ap_virtual" ] && [ -e "/sys/class/net/$AP_VIF" ]; then
            $BB timeout -t 5 "$D/wifi-ap" remove || { ok=no; trace "could not remove the CarPlay AP interface"; }
        fi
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
        if [ -f "$R/helper" ]; then
            stop_helper
            prepared=$(read_state helper)
            case "$prepared" in
                ''|*[!0-9a-z-]*) ;;
                *) $BB rm -f "$D/prepare-$prepared" "$D/connect-$prepared";;
            esac
        fi
        if [ -f "$R/applied" ] && ! wait_factory; then ok=no; trace "$why"; fi
        restore_passenger_usb || { ok=no; trace "passenger USB data could not be restored"; }
    fi
    if [ -f "$R/wifi" ] || [ -f "$R/ap_virtual" ]; then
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
        "$R/passenger_usb" "$R/ap_virtual" "$R/boot" || { publish failed "could not clear session state"; return 1; }
    publish "${1:-wired}" "$reason"
}
finish() {
    trap - EXIT
    trap '' INT TERM HUP
    [ -f "$R/boot" ] || return 0
    trace_helper
    # Never unmount while the bounded activation script is still running.
    if [ -n "$activation" ]; then wait "$activation"; fi
    if [ -n "$starter" ]; then wait "$starter"; fi
    rm -f "$R/owner"
    restore "$1"
}
# Watchdog is detached with no lock descriptor. All normal cleanup is done
# in the owner process. A stale owner must release the lock before recovery.
watch() {
    while [ "$(read_state owner)" = "$attempt_id" ]; do
        sleep 5
        [ "$(read_state owner)" = "$attempt_id" ] || return
        [ -d "/proc/$parent" ] || break
        pulse=$(read_state pulse)
        [ -n "$pulse" ] || break
        [ "$(($($BB cut -d. -f1 /proc/uptime) - pulse))" -lt 50 ] && continue
        if $BB tr '\0' ' ' < "/proc/$parent/cmdline" | $BB grep -Fq "$SELF run $ticket"; then
            kill -TERM "$parent"
            sleep 8
            if [ "$(read_state owner)" = "$attempt_id" ] && [ -d "/proc/$parent" ]; then
                kill -KILL "$parent"
            fi
        fi
        break
    done
    [ "$(read_state owner)" = "$attempt_id" ] && /system/bin/sh "$SELF" recover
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
    attempt_number=1
    retries=0
    while :; do
        check
        retry=no
        attempt_id="$ticket-$attempt_number"
        attempt
        result=$?
        delay=
        if [ "$retry" = yes ]; then
            case "$retries" in
                0) delay=5;;
                1) delay=15;;
                2) delay=30;;
                *) trace "automatic retries exhausted";;
            esac
        fi
        if [ -z "$delay" ]; then
            finish || return 1
            return "$result"
        fi
        finish starting || return 1
        trap 'publish wired "retry interrupted"; exit 1' INT TERM HUP
        check
        publish starting "retrying in $delay s: $reason"
        pause "$delay"
        retries=$((retries+1))
        attempt_number=$((attempt_number+1))
    done
}

carplay_subnet_in_use() {
    local dev network gateway flags refs use metric mask rest
    while read -r dev network gateway flags refs use metric mask rest; do
        [ "$gateway" = 00000000 ] && [ "$mask" != 00000000 ] || continue
        # /proc/net/route stores IPv4 in little-endian order. Compare the
        # common bits of each on-link route and 192.168.43.0/24.
        if [ "$(((0x$network ^ 0x002BA8C0) & 0x$mask & 0x00FFFFFF))" = 0 ]; then
            return 0
        fi
    done < /proc/net/route
    return 1
}

setup_wifi() {
    ap_interface=wlan0
    ap_mode=a
    ap_channel=149
    if [ -f "$D/keep-home-wifi" ] && ip -4 addr show wlan0 2>/dev/null | $BB grep -q 'inet '; then
        client_channel=$($BB awk '/^channel = / { print $3; exit }' /sys/kernel/debug/ieee80211/phy0/wlcore/vifs_state)
        case "$client_channel" in
            1|2|3|4|5|6|7|8|9|10|11) ap_mode=g;;
            149|153|157|161|165) ap_mode=a;;
            *) reason="home Wi-Fi channel does not support the CarPlay hotspot"; return 1;;
        esac
        if carplay_subnet_in_use; then
            reason="an existing network overlaps the CarPlay hotspot subnet"
            return 1
        fi
        [ ! -e "/sys/class/net/$AP_VIF" ] || { reason="CarPlay AP interface already exists"; return 1; }
        record ap_virtual yes || return 1
        $BB timeout -t 5 "$D/wifi-ap" add || { reason="driver did not create the CarPlay AP interface"; return 1; }
        ap_interface=$AP_VIF
        ap_channel=$client_channel
        trace "keeping client Wi-Fi, starting $ap_interface on channel $ap_channel"
        return 0
    fi
    # Away from home, the original standalone AP can use a fixed 5 GHz channel.
    record wifi "$original" || return 1
    $BB timeout -t 8 /system/bin/sh /system/bin/svc wifi disable || return 1
    i=0
    while [ "$(getprop init.svc.wpa_supplicant)" = running ] ||
          [ "$(getprop init.svc.p2p_supplicant)" = running ]; do
        [ "$i" -lt 20 ] || return 1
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
            record modules "$loaded" || return 1
        fi
    done
    i=0
    while [ ! -e /sys/class/net/wlan0 ]; do
        [ "$i" -lt 10 ] || return 1
        pause 1
        i=$((i+1))
    done
}

attempt() {
    # The last three attempts, so that one after a reboot cannot erase the one before it.
    [ ! -f "$R/session.1.log" ] || $BB mv -f "$R/session.1.log" "$R/session.2.log"
    [ ! -f "$R/session.log" ] || $BB mv -f "$R/session.log" "$R/session.1.log"
    : > "$R/session.log"
    helper_lines=0
    ap_ipv6=
    joined=no
    publish starting
    trace "boot $BOOT"
    # Only after a trial was armed, to carry its recording across a reboot.
    if [ -f "$D/trial18-armed" ] && [ -f "$RECORDER" ]; then
        $BB setsid /system/bin/sh "$RECORDER" resume 9>&- </dev/null >/dev/null 2>&1 &
    fi
    check
    if [ -z "$BOOT" ] || [ -e "$DASH/files/wifi_test_running" ] || [ -e "$D/running" ]; then
        publish wired "missing boot ID or another test"
        return 1
    fi
    reason="wireless unavailable"
    activation=""
    starter=""
    record boot "$BOOT" || return 1
    trap finish EXIT
    trap 'exit 1' INT TERM HUP
    check
    record owner "$attempt_id" || return 1
    $BB setsid /system/bin/sh "$SELF" watch "$ticket" "$$" "$attempt_id" 9>&- </dev/null >/dev/null 2>&1 &
    record helper "$attempt_id" || return 1
    if $BB pidof com.crv.wcp >/dev/null; then stop_helper || return 1; fi
    $BB rm -f "$CHANNEL" "$READY" "$D/prepare-$attempt_id" "$D/connect-$attempt_id" || return 1
    # Bind the Android services while verifying the bundle. The staged
    # helper waits for our prepare marker before changing Bluetooth.
    trace "warming Bluetooth helper"
    helper --es stage "$attempt_id" 9>&- &
    starter=$!
    checked_files 9>&- &
    verifier=$!
    check
    password=$($BB sed -n 's/.*name="password">\([^<]*\)<.*/\1/p' "$DASH/shared_prefs/wifi_test.xml")
    if ! wait "$verifier" || [ -e "$DASH/files/wifi_test_running" ] ||
            [ -e "$D/running" ] || [ -z "$BOOT" ]; then
        reason="incompatible files or another test"
        return 1
    fi
    wait "$starter" || return 1
    starter=""
    case "$password" in ''|*[!a-z0-9]*) reason="no saved AP key"; return 1;; esac
    if [ "${#password}" -lt 8 ] || [ "${#password}" -gt 63 ]; then reason="invalid AP key"; return 1; fi
    check
    trace "preparing Bluetooth"
    $BB touch "$D/prepare-$attempt_id" || return 1
    # Read the original setting while the helper waits for hands-free.
    wifi=$($BB timeout -t 5 /system/bin/sh /system/bin/settings get global wifi_on)
    case "$wifi" in
        1|2) original=on;;
        0|3) original=off;;
        *) reason="could not read Wi-Fi state"; return 1;;
    esac
    i=0
    staged=no
    while :; do
        case "$(cat "$READY" 2>/dev/null)" in
            "staged-$attempt_id") staged=yes; break;;
            "$attempt_id") break;;
            "warming-$attempt_id") ;;
            *) # A previous helper APK ignores the stage extra.
                if [ "$i" = 20 ]; then helper --es prepare "$attempt_id" || return 1; fi;;
        esac
        if [ "$i" -ge 420 ]; then
            reason="no ready hands-free phone"
            retry=yes
            return 1
        fi
        $BB usleep 100000
        i=$((i+1))
        if [ $((i % 10)) = 0 ]; then check; fi
    done
    check
    trace "phone ready"
    passenger_charge_only || { reason="could not set passenger USB to charge only"; return 1; }
    reason="Wi-Fi access point setup failed"
    setup_wifi || return 1
    $BB printf 'ssid=CRV-Test\npassphrase=%s\nchannel=%s\ninterface=%s\n' "$password" "$ap_channel" \
        "$ap_interface" > "$D/wcp.conf" || return 1
    # mksh here-documents try to write under /sqlite_stmt_journals, absent on this unit.
    country=country_code=US
    [ "$ap_interface" != "$AP_VIF" ] || country=
    $BB printf '%s\n' "interface=$ap_interface" "$country" driver=nl80211 ssid=CRV-Test \
        ieee80211n=1 wmm_enabled=1 auth_algs=1 wpa=2 wpa_key_mgmt=WPA-PSK rsn_pairwise=CCMP \
        "wpa_passphrase=$password" "hw_mode=$ap_mode" "channel=$ap_channel" > "$CONF" || return 1
    unset password
    chown wifi.wifi "$CONF" && chmod 660 "$CONF" || return 1
    /system/bin/hostapd "$CONF" 9>&- >/dev/null 2>&1 &
    ap=$!
    record ap "$ap" || return 1
    trace "access point starting"
    i=0
    while [ "$i" -lt 16 ]; do
        # Usually up on the first check with a concurrent Wi-Fi client.
        $BB usleep 100000
        [ -d "/proc/$ap" ] || { reason="access point ended"; return 1; }
        if ap_ready; then trace "access point up"; break; fi
        $BB usleep 400000
        i=$((i+1))
        if [ $((i % 2)) = 0 ]; then check; fi
    done
    # Some drivers only report carrier once the first station joins.
    if [ "$i" = 16 ]; then trace "access point using legacy wait"; fi
    [ -d "/proc/$ap" ] || return 1
    $BB ifconfig "$ap_interface" 192.168.43.1 netmask 255.255.255.0 up || return 1
    $BB printf '%s\n' 'start 192.168.43.10' 'end 192.168.43.50' "interface $ap_interface" \
        "lease_file $R/udhcpd.leases" "pidfile $R/udhcpd.pid" 'option subnet 255.255.255.0' \
        'option lease 600' > "$R/udhcpd.conf" || return 1
    : > "$R/udhcpd.leases"
    $BB udhcpd -f "$R/udhcpd.conf" 9>&- >/dev/null 2>&1 &
    dhcp=$!
    record dhcp "$dhcp" || return 1
    check
    record applied yes || return 1
    reason="receiver activation failed"
    trace "receiver starting"
    $BB timeout -t 25 /system/bin/sh "$D/apply.sh" &
    activation=$!
    seen=no
    i=0
    # Honda opens the phone's channel itself about 4 s after many receiver restarts. Its
    # bluetoothConnect first halts a channel that is already coming up, so asking during
    # the receiver stability check could leave the phone with neither. Only watch here.
    # A cancelled attempt always joins apply.sh before rolling back.
    while [ "$i" -lt 30 ] && kill -0 "$activation" 2>/dev/null; do
        # Notice completion promptly without running the more expensive
        # cancellation and session checks five times as often.
        for step in 1 2 3 4 5; do
            $BB usleep 100000
            kill -0 "$activation" 2>/dev/null || break 2
        done
        i=$((i+1))
        if [ $((i % 2)) = 0 ]; then check; trace_helper; trace_station; fi
        if [ "$seen" = no ] && session; then trace "wireless socket up"; seen=yes; fi
    done
    wait "$activation"
    applied=$?
    activation=""
    [ "$applied" = 0 ] || return 1
    mounted || return 1
    record live yes || return 1
    # Check the lease and USB again just before any disruptive operation
    # (media restart or channel request), instead of twice on the fast path.
    if [ "$seen" = no ] && ! session; then ensure_patched_media || true; fi
    receiver=$($BB pidof jmcs)
    reason="receiver process not found"
    case "$receiver" in ''|*[!0-9]*) return 1;; esac
    # A working phone can already have connected during apply.sh's
    # observation. A missing buffered log line must never tear down that session.
    if ! $BB grep -q libwcp.so "/proc/$receiver/maps"; then
        reason="wireless library not mapped"
        session || return 1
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
    healthy=0
    last_rx=""
    while :; do
        check
        if [ ! -d "/proc/$receiver" ] || [ ! -d "/proc/$ap" ] || [ ! -d "/proc/$dhcp" ]; then
            reason="receiver or network process ended"
            retry=yes
            return 1
        fi
        trace_helper
        trace_station
        if [ "$ready" = 0 ]; then
            # The receiver port on the AP, plus live traffic, distinguishes a
            # wireless session from a USB connection or an idle DHCP lease.
            if session; then
                publish connected
                ready=1
            elif channel_stalled; then
                reason="Bluetooth channel request stalled"
                retry=yes
                return 1
            elif [ "$i" -ge 80 ]; then
                reason="wireless negotiation timed out"
                retry=yes
                return 1
            fi
        else
            if session; then lost=0; else lost=$((lost+2)); fi
            # A missing phone can leave the control socket established.
            read -r rx < "/sys/class/net/$ap_interface/statistics/rx_packets" || { reason="no Wi-Fi interface"; return 1; }
            if [ "$rx" = "$last_rx" ]; then quiet=$((quiet+2)); else quiet=0; fi
            last_rx=$rx
            if [ "$lost" -ge 6 ] || [ "$quiet" -ge 20 ]; then
                reason="wireless link ended"
                retry=yes
                return 0
            fi
            # A briefly opened socket should not keep replenishing retries.
            if [ "$retries" -gt 0 ]; then
                if [ "$lost" = 0 ]; then healthy=$((healthy+2)); else healthy=0; fi
                if [ "$healthy" -ge 30 ]; then retries=0; fi
            fi
        fi
        sleep 2
        i=$((i+2))
    done
}

case "$1" in
    status) cat "$STATUS" 2>/dev/null || echo idle; exit 0;;
    run) ticket=$2; run; exit $?;;
    watch) ticket=$2; parent=$3; attempt_id=$4; watch; exit $?;;
    wifi-wake)
        # Frozen while the unit sleeps. Whichever run sees the wake first switches Wi-Fi on.
        while [ -f "$D/wifi.pending" ] && powered_down; do sleep 5; done
        wifi_pending
        exit 0;;
    recover) next=recover;;
    stop) record wanted off || exit 1; next=recover;;
    start)
        if can_resume; then trace "dashboard resumed existing session"; exit 0; fi
        next="$$-$($BB date +%s)"
        record wanted "$next" || exit 1
        ;;
    *) echo "expected start, stop, recover or status"; exit 2;;
esac
$BB setsid /system/bin/sh "$SELF" run "$next" </dev/null >/dev/null 2>&1 &
sleep 1
