#!/system/bin/sh
# Runs on the head unit as root. Puts the range reader in /system/app, or takes it out.
#   setup.sh install <reader.apk> <md5>
#   setup.sh uninstall
# The old adb shell never reports failure, so the last line says what happened: "setup: ok" or "setup: failed".
BB=${BB:-/system/xbin/busybox}
APP=${APP:-/system/app/DashiRangeBridge.apk}
wrote=

fail() { echo "$*"; restore; echo "setup: failed"; exit 1; }
writable() {
    wrote=1
    $BB mount -o remount,rw /system || fail "Could not make /system writable."
}
restore() {
    [ -n "$wrote" ] || return 0
    wrote=
    sync
    # Android keeps a removed or replaced reader open for a few seconds, and /system stays busy until it lets go.
    n=0
    until $BB mount -o remount,ro /system 2>/dev/null; do
        n=$((n + 1))
        if [ $n -ge 30 ]; then
            echo "Warning: /system is still writable. Restart the head unit to restore it."
            return 0
        fi
        sleep 1
    done
}
sum() { $BB md5sum "$1" 2>/dev/null | $BB cut -d' ' -f1; }

[ -x "$BB" ] || { echo "busybox is missing."; echo "setup: failed"; exit 1; }
case "$1" in
    install)
        [ "$(sum "$2")" = "$3" ] || fail "The copy on the head unit is damaged."
        if [ "$(sum $APP)" = "$3" ]; then
            echo "The reader is already in place."
        else
            writable
            # Android only reads names ending in .apk, so it cannot see a half-copied file.
            $BB cp "$2" $APP.new || fail "Could not copy the reader to /system."
            $BB chmod 644 $APP.new || fail "Could not set the reader's permissions."
            [ "$(sum $APP.new)" = "$3" ] || { $BB rm -f $APP.new; fail "The reader did not copy correctly."; }
            $BB mv $APP.new $APP || fail "Could not put the reader in place."
        fi ;;
    uninstall)
        writable
        $BB rm -f $APP $APP.new
        [ ! -e $APP ] || fail "Could not remove the reader." ;;
    *) fail "Usage: setup.sh install <apk> <md5> | uninstall" ;;
esac
restore
echo "setup: ok"
