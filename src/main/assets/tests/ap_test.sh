#!/system/bin/sh
# Access point test for wireless CarPlay: turns the head unit into a Wi-Fi network for a few minutes, records
# whether a phone can join it, then puts Wi-Fi back. Run as root, detached from the app (see WifiTest.java).
# Nothing here changes files outside the app's folder and the output folder.
#
# usage: sh ap_test.sh OUTPUT_FOLDER APP_FOLDER

OUT=$1
APP=$2
BB=/system/xbin/busybox
MODULES=/system/lib/modules/compat
ADDRESS=192.168.43.1
# hostapd gives up root for the wifi user, so its settings have to be somewhere that user can read.
CONF=/data/misc/wifi/crv_hostapd.conf
WINDOW=180

exec > $OUT/test.log 2>&1

LOADED=""
HOSTAPD=""
DHCPD=""
LOGGER=""
SUMMARY="The access point did not start."

now() { $BB date '+%H:%M:%S'; }
status() { echo "$*" > $OUT/status.txt; echo "=== $(now) $*"; }
result() { echo "$(now) $*" >> $OUT/result.txt; echo "--- $*"; }

snapshot() {
    echo "--- snapshot: $1"
    netcfg
    cat /proc/modules
    getprop | $BB grep -E 'wlan|wifi|init.svc.(wpa|p2p|hostapd|dhcpcd)'
}

cleanup() {
    trap - EXIT INT TERM HUP
    status "Putting Wi-Fi back..."
    [ -n "$DHCPD" ] && kill $DHCPD
    [ -n "$HOSTAPD" ] && kill $HOSTAPD
    sleep 2
    [ -n "$LOGGER" ] && kill $LOGGER
    rm -f $CONF
    $BB ifconfig wlan0 0.0.0.0 2>/dev/null
    $BB ifconfig wlan0 down 2>/dev/null
    # Only the modules this script loaded, newest first: the system loads its own again.
    for module in $LOADED; do rmmod $module; done
    svc wifi enable
    i=0
    while [ $i -lt 30 ]; do
        [ "$(getprop wlan.driver.status)" = "ok" ] && [ -e /sys/class/net/wlan0 ] && break
        sleep 1
        i=$((i + 1))
    done
    snapshot after
    dmesg | $BB grep -iE 'wlcore|wl18|wlan0|cfg80211' > $OUT/dmesg.txt
    if [ -e /sys/class/net/wlan0 ]; then
        result "Wi-Fi back on: yes"
        rm -f $APP/wifi_test_running
    else
        result "Wi-Fi back on: NO"
        SUMMARY="$SUMMARY Wi-Fi did not come back: turn it on in the head unit's settings, or restart the car."
    fi
    rm -f $APP/hostapd_5.conf $APP/hostapd_24.conf
    status "Finished. $SUMMARY Turn your iPhone's Personal Hotspot back on."
}
trap cleanup EXIT INT TERM HUP

: > $OUT/result.txt
status "Starting..."
snapshot before

# Backup in case this script hangs or is killed: if the test is still marked as running, undo it anyway.
STARTED=$(cat $APP/wifi_test_running)
$BB setsid /system/bin/sh -c "sleep 360
    [ \"\$(cat $APP/wifi_test_running 2>/dev/null)\" = \"$STARTED\" ] || exit 0
    $BB killall hostapd udhcpd
    rm -f $CONF
    $BB ifconfig wlan0 down
    for module in wlcore_sdio wl18xx wlcore mac80211 cfg80211 compat; do rmmod \$module; done
    svc wifi enable" </dev/null >/dev/null 2>&1 &

svc wifi disable
i=0
while [ $i -lt 20 ]; do
    [ "$(getprop init.svc.wpa_supplicant)" != "running" ] &&
        [ "$(getprop init.svc.p2p_supplicant)" != "running" ] && break
    sleep 1
    i=$((i + 1))
done
sleep 3
snapshot "after turning Wi-Fi off"

for module in compat cfg80211 mac80211 wlcore wl18xx wlcore_sdio; do
    if [ ! -d /sys/module/$module ]; then
        if insmod $MODULES/$module.ko; then
            LOADED="$module $LOADED"
        else
            result "Driver module $module did not load"
        fi
    fi
done
i=0
while [ $i -lt 10 ] && [ ! -e /sys/class/net/wlan0 ]; do
    sleep 1
    i=$((i + 1))
done
if [ ! -e /sys/class/net/wlan0 ]; then
    result "Wi-Fi interface: missing"
    exit 1
fi
result "Wi-Fi interface: present"

# 5 GHz first (what wireless CarPlay wants), then 2.4 GHz.
# hostapd reports to the system log, not to its own output.
logcat -v time -s hostapd > $OUT/hostapd.log 2>&1 &
LOGGER=$!

BAND=""
for band in 5 24; do
    cat $APP/hostapd_$band.conf > $CONF
    chown wifi.wifi $CONF
    chmod 660 $CONF
    /system/bin/hostapd -d $CONF > /dev/null 2>&1 &
    HOSTAPD=$!
    sleep 8
    if kill -0 $HOSTAPD 2>/dev/null; then
        BAND=$band
        break
    fi
    result "Access point on $band: hostapd stopped"
    HOSTAPD=""
done
[ -z "$BAND" ] && exit 1
if [ "$BAND" = "5" ]; then BANDNAME="5 GHz"; else BANDNAME="2.4 GHz"; fi
result "Access point running: $BANDNAME"
SUMMARY="The $BANDNAME network started, but no phone joined."

$BB ifconfig wlan0 $ADDRESS netmask 255.255.255.0 up
: > $APP/udhcpd.leases
$BB udhcpd -f $APP/udhcpd.conf > $OUT/udhcpd.log 2>&1 &
DHCPD=$!
sleep 1
snapshot "access point up"

JOINED=""
left=$WINDOW
while [ $left -gt 0 ]; do
    if [ -z "$JOINED" ]; then
        # SIGUSR1 makes udhcpd write its leases to the file.
        kill -USR1 $DHCPD 2>/dev/null
        sleep 1
        JOINED=$($BB dumpleases -f $APP/udhcpd.leases | $BB awk '$2 ~ /^192\.168\.43\./ { print $2; exit }')
        if [ -n "$JOINED" ]; then
            result "Phone joined at $JOINED"
            SUMMARY="Success: your phone joined the $BANDNAME network."
            $BB ping -c 10 $JOINED > $OUT/ping.log 2>&1
            # Enough to see the join settle; no need to wait out the whole window.
            [ $left -gt 40 ] && left=40
        fi
    fi
    if [ -z "$JOINED" ]; then
        status "Join CRV-Test on your iPhone now ($BANDNAME). $left s left."
    else
        status "Your phone joined. Finishing in $left s."
    fi
    kill -0 $HOSTAPD 2>/dev/null || { result "hostapd stopped during the test"; break; }
    sleep 5
    left=$((left - 5))
done
cat /proc/net/arp > $OUT/arp.txt
netstat -an > $OUT/netstat.txt
exit 0
