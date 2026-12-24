#!/system/bin/sh
# Runs on the head unit, as root, from install.sh and uninstall.sh. Not meant to be run by hand.
#   sh setup.sh install <folder with the bundle's files and MANIFEST> [keep-home-wifi]
#   sh setup.sh uninstall
# Prints "setup: ok" on success and "setup: refused ..." or "setup: failed ..." otherwise (the old adb shell never
# reports an exit status, so the laptop reads these lines).
D=/data/local/crv-wcp
BB=/system/xbin/busybox
LIB=/system/vendor/lib/libmedia_core_service_jni.so
# Factory files this release was built for. Anything else is a different firmware.
JMCS_MD5=e0fcd24263738804ee29702e61924896
LIB_MD5=2470d8b83c1a157278d9ed1f61db622e
PATCHED_MD5=39c7a4ba84575332fe4aec5b591fdf61
# The one byte that makes "start authentication" succeed with no iPhone on USB, in the factory copy of $LIB.
PATCH_OFFSET=170894
FILES="wireless.sh apply.sh revert.sh dispatch.sh wrapper.sh libwcp.so wifi-ap"

refuse() { echo "setup: refused: $*"; exit 1; }
fail() { echo "setup: failed: $*"; exit 1; }
md5() { $BB md5sum "$1" | $BB cut -d' ' -f1; }
mounted() { $BB grep -qE ' (/system/bin/jmcs|/system/vendor/lib/libmedia_core_service_jni.so) ' /proc/mounts; }

[ "$($BB id -u)" = 0 ] || refuse "not root"
umask 022

case "$1" in
install)
    SRC=$2
    WIFI_MODE=$3
    case "$WIFI_MODE" in ''|keep-home-wifi) ;; *) refuse "unknown Wi-Fi mode";; esac
    [ -n "$SRC" ] && [ -f "$SRC/MANIFEST" ] || refuse "no bundle folder"
    case "$(cat $D/wireless.status 2>/dev/null)" in
        starting|connected|stopping) refuse "Wireless CarPlay is running; switch it off in Dashi and wait for it to finish";;
    esac
    [ ! -f "$D/session/boot" ] || refuse "a Wireless CarPlay session is still being cleaned up; wait a minute and retry"
    mounted && refuse "the receiver or media library is still replaced; run: sh $D/revert.sh (or reboot the head unit)"
    [ "$(md5 /system/bin/jmcs)" = "$JMCS_MD5" ] || refuse "this head unit's receiver (/system/bin/jmcs) is not the one this release was built for"
    [ "$(md5 $LIB)" = "$LIB_MD5" ] || refuse "this head unit's media library is not the one this release was built for"
    [ -x /system/bin/hostapd ] || refuse "no hostapd on this head unit"
    [ -x /system/vendor/bin/mcreset ] || refuse "no mcreset on this head unit"
    [ -f /system/lib/modules/compat/wlcore.ko ] || refuse "no Wi-Fi access point modules on this head unit"
    [ -x /system/bin/adb ] || refuse "no adb client on this head unit"
    (cd "$SRC" && $BB md5sum -c MANIFEST >/dev/null 2>&1) || refuse "the bundle is damaged or incomplete (MANIFEST does not match)"
    $BB mkdir -p $D || fail "cannot create $D"
    $BB chmod 755 $D
    for f in $FILES; do
        $BB cp "$SRC/$f" "$D/$f.new" || fail "copying $f"
        case "$f" in *.sh) /system/bin/sh -n "$D/$f.new" || fail "$f has a syntax error";; esac
        $BB cmp "$SRC/$f" "$D/$f.new" || fail "$f did not copy exactly"
        $BB chmod 755 "$D/$f.new" || fail "$f permissions"
    done
    # The patched media library is made here from this unit's own copy. No Honda file is part of the bundle.
    $BB cp $LIB "$D/libmedia_core_service_jni.so.new" || fail "copying the media library"
    $BB printf '\000' | $BB dd of="$D/libmedia_core_service_jni.so.new" bs=1 seek=$PATCH_OFFSET count=1 conv=notrunc >/dev/null 2>&1
    [ "$(md5 "$D/libmedia_core_service_jni.so.new")" = "$PATCHED_MD5" ] || fail "the patched media library does not match"
    $BB chmod 644 "$D/libmedia_core_service_jni.so.new"
    for f in $FILES libmedia_core_service_jni.so; do
        $BB mv -f "$D/$f.new" "$D/$f" || fail "installing $f"
    done
    if [ "$WIFI_MODE" = keep-home-wifi ]; then
        : > "$D/keep-home-wifi" || fail "could not enable concurrent Wi-Fi"
    fi
    # Only the app's own "off" state; wireless.sh publishes the rest.
    [ -f $D/wireless.status ] || { echo idle > $D/wireless.status; $BB chmod 644 $D/wireless.status; }
    echo "setup: ok"
    ;;
uninstall)
    case "$(cat $D/wireless.status 2>/dev/null)" in
        starting|connected|stopping) refuse "Wireless CarPlay is running; switch it off in Dashi and wait for it to finish";;
    esac
    if [ -f "$D/session/ap_virtual" ] && [ -e /sys/class/net/dashiap0 ]; then
        refuse "the CarPlay hotspot is still up; reboot the head unit, then retry"
    fi
    if mounted; then
        /system/bin/sh $D/revert.sh || fail "could not put the factory receiver back; reboot the head unit, then retry"
    fi
    mounted && fail "the receiver is still replaced; reboot the head unit, then retry"
    $BB rm -rf $D/session
    for f in $FILES libmedia_core_service_jni.so jmcs wcp.conf apply.log dispatch.lock wireless.lock wireless.status wifi.pending \
            libmedia_core_service_jni.so.new keep-home-wifi; do
        $BB rm -f "$D/$f"
    done
    # The folder also holds the Navigation popup filter's files on units that use it; leave it if so.
    $BB rmdir $D 2>/dev/null
    echo "setup: ok"
    ;;
*)
    echo "usage: sh setup.sh install <folder> | uninstall"
    exit 2
    ;;
esac
