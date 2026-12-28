#!/usr/bin/env sh
# Pass the API 17 ARMv7 Clang executable from Android NDK r23c.
set -eu
if [ "$#" -ne 1 ]; then
    echo "Usage: $0 path/to/armv7a-linux-androideabi17-clang" >&2
    exit 2
fi
cc=$1
root=$(CDPATH='' cd -- "$(dirname -- "$0")/../../../.." && pwd)
native="$root/src/main/native/loudness"
patch="$root/wireless/receiver"
"$cc" -std=gnu11 -O2 -mthumb -Wall -Wextra -Werror -fPIE -pie -Wl,-s \
    "$native/launcher.c" -o "$root/src/main/assets/loudness/launcher"
"$cc" -std=gnu11 -O2 -mthumb -Wall -Wextra -Werror -fPIC -shared -Wl,-z,defs \
    -I "$patch" "$native/receiver.c" "$patch/wcp_patch.c" -llog -lm \
    -o "$root/src/main/assets/loudness/libcrv_loudness.so"
