#!/system/bin/sh
D=/data/local/crv-loudness
export LD_PRELOAD="$D/libcrv_loudness.so"
exec "$D/jmcs" "$@"
