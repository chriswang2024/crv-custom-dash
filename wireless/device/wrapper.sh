#!/system/bin/sh
export LD_PRELOAD=/data/local/crv-wcp/libwcp.so
exec /data/local/crv-wcp/jmcs "$@"
