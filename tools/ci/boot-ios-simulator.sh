#!/usr/bin/env bash
# Boots an available iOS simulator and prints its UDID, for iosSimulatorArm64Test's
# -Pquartz.ios.testSimulator. Non-standalone tests need a normal simulator launchd session for
# trustd; passing the UDID to Kotlin means boot and test can't pick different simulators.
# macOS only. Used by test-apple (build.yml) and the release's build job (release.yml).
#
#   device_id="$(tools/ci/boot-ios-simulator.sh)"
set -euo pipefail

device_id="$(xcrun simctl list devices available | python3 -c '
import re, sys
in_ios = False
for line in sys.stdin:
    if line.startswith("-- "):
        in_ios = line.startswith("-- iOS ")
    elif in_ios:
        match = re.search(r"[0-9A-F]{8}(?:-[0-9A-F]{4}){3}-[0-9A-F]{12}", line)
        if match:
            print(match.group(0))
            break
')"
if [[ -z "$device_id" ]]; then
    echo "No available iOS simulator found" >&2
    exit 1
fi
# Fails on a device that is already booted; bootstatus then confirms it is up.
xcrun simctl boot "$device_id" >&2 || true
xcrun simctl bootstatus "$device_id" -b >&2
echo "$device_id"
