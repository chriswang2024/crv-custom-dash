# Shared by install.sh and uninstall.sh: finds the head unit.
die() { echo "$*" >&2; exit 1; }
BRIDGE=com.crv.dash.rangebridge
tmp=/data/local/tmp/crv-range

serial=${1:-}
case "$serial" in '') ;; *:*) ;; *) serial=$serial:5555;; esac
command -v adb >/dev/null 2>&1 || die "adb was not found. Install Android Platform-Tools and put adb on your PATH."
[ -n "$serial" ] && adb connect "$serial" >/dev/null 2>&1 || true
if [ -z "$serial" ]; then
    serial=$(adb devices -l | awk '$2 == "device" && /device:vcm30t30([[:space:]]|$)/ { s = $1; n++ } END { if (n == 1) print s }')
fi
[ -n "$serial" ] || die "No head unit found. Run: adb connect <head-unit-ip>:5555   then retry, or pass the address to this script."

sh_() { adb -s "$serial" shell "$@" </dev/null | tr -d '\r'; }
device() { sh_ "su -c '$1'"; }
[ "$(sh_ getprop ro.product.device)" = vcm30t30 ] ||
    die "$serial is not a vcm30t30 head unit (the 2022 CR-V's). Nothing was changed."
[ "$(device id | cut -c1-5)" = "uid=0" ] || die "No root access. Dashi's setup check can tell you why."

installed() { sh_ pm path "$1" | grep -q '^package:'; }
# Whether Android has really granted a permission to a package.
granted() {
    sh_ dumpsys package "$1" | awk '/grantedPermissions:/ { on = 1; next } on && /[:=]/ { on = 0 } on { print $1 }' |
        grep -qx "$2"
}
# Waits up to 30 s for a command to succeed.
wait_for() {
    n=0
    until "$@"; do
        n=$((n + 1))
        [ "$n" -lt "${WAIT_TRIES:-15}" ] || return 1
        sleep "${WAIT_STEP:-2}"
    done
}

push_setup() {
    device "rm -r $tmp" >/dev/null 2>&1 || true
    sh_ mkdir $tmp >/dev/null
    adb -s "$serial" push "$here/device/setup.sh" "$tmp/setup.sh" >/dev/null
}
