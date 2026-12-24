#!/usr/bin/env python3
"""Read factory cluster page/interruption state over ADB; never sends input."""

import argparse
import csv
import re
import subprocess
import sys
import time
from datetime import datetime


OUT_SERVICE = (
    "com.mitsubishielectric.ada.app.externaldisplay/"
    ".ExternalDisplayOutService"
)
AP_SERVICE = (
    "com.mitsubishielectric.ada.appservice.externaldisplay/"
    ".ExternalDisplayApService"
)


def adb(serial: str, *args: str, timeout: float = 8) -> str:
    result = subprocess.run(
        ["adb", "-s", serial, *args],
        check=True,
        capture_output=True,
        text=True,
        timeout=timeout,
    )
    return result.stdout


def value(pattern: str, text: str) -> str:
    match = re.search(pattern, text, re.IGNORECASE | re.MULTILINE)
    if not match:
        return ""
    return (match.group(1) if match.lastindex else match.group(0)).strip()


def sample(serial: str) -> dict[str, str]:
    out = adb(serial, "shell", "dumpsys", "activity", "service", OUT_SERVICE)
    ap = adb(serial, "shell", "dumpsys", "activity", "service", AP_SERVICE)

    ap_state = value(r"sStrgSwStatusData[^\n]*", ap)
    if not ap_state:
        ap_state = value(r"mStrgSwStatusData[^\n]*", out)

    return {
        "time": datetime.now().astimezone().isoformat(timespec="seconds"),
        "current": value(r"^\s*CURRENT\s*:\s*([^\r\n]+)", out),
        "displaying": value(r"^\s*Displaying Id\s*:\s*([^\r\n]+)", out),
        "interrupt_request": value(
            r"^\s*Interrupt Request Id\s*:\s*([^\r\n]+)", out
        ),
        "interrupted": value(
            r"^\s*Operation Status IsInterruput\s*:\s*(\w+)", out
        ),
        "ap_content_id": value(r"ContentId\s*:\s*(\d+)", ap_state),
        "ap_interrupt_status": value(
            r"InterruptStatus\s*:\s*(\d+)", ap_state
        ),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True, help="ADB serial or head-unit IP:port")
    parser.add_argument("--duration", type=float, default=30,
                        help="capture length in seconds (default: 30)")
    parser.add_argument("--interval", type=float, default=2,
                        help="minimum delay between samples (default: 2)")
    args = parser.parse_args()
    if args.duration <= 0 or args.interval < 0.5:
        parser.error("duration must be positive and interval at least 0.5 seconds")

    try:
        model = adb(args.device, "shell", "getprop", "ro.product.model", timeout=5).strip()
        if model != "MY16ADA":
            print(f"Expected MY16ADA; found {model or 'no model'}. Stopping.", file=sys.stderr)
            return 2
        adb(args.device, "get-state", timeout=5)
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired, FileNotFoundError) as error:
        print(f"ADB preflight failed: {error}", file=sys.stderr)
        return 2

    writer = csv.DictWriter(
        sys.stdout,
        fieldnames=(
            "time", "current", "displaying", "interrupt_request", "interrupted",
            "ap_content_id", "ap_interrupt_status",
        ),
    )
    writer.writeheader()
    sys.stdout.flush()

    deadline = time.monotonic() + args.duration
    while time.monotonic() < deadline:
        started = time.monotonic()
        try:
            writer.writerow(sample(args.device))
            sys.stdout.flush()
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            print(f"ADB sample failed: {error}", file=sys.stderr)
            return 1
        remaining = args.interval - (time.monotonic() - started)
        if remaining > 0:
            time.sleep(min(remaining, max(0, deadline - time.monotonic())))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
