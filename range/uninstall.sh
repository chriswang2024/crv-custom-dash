#!/bin/sh
# Removes Dashi's range reader from the head unit. Dashi stays installed.
#   sh uninstall.sh [head-unit-ip[:port]]
set -eu

here=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
. "$here/common.sh"

push_setup
result=$(device "sh $tmp/setup.sh uninstall")
echo "$result"
case "$result" in *"setup: ok"*) ;; *) die "Not uninstalled.";; esac
device "rm -r $tmp" >/dev/null 2>&1 || true
gone() { ! installed $BRIDGE; }
wait_for gone || die "The file is removed, but Android still lists the reader. Restart the head unit."
echo "The range reader is removed."
