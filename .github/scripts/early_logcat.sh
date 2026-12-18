#!/bin/sh
# Streams the emulator's logcat (main, system, crash) to a file from the moment adb sees the device,
# again after each time it drops offline, so a job that dies right after boot keeps the evidence.
# Started before the emulator launches; the job's end stops it.
#
# The adb server is started first, in the foreground, so its key pair exists before the emulator
# starts: on a fresh runner, an adb server starting alongside the emulator made a different key from
# the one the emulator handed the guest, and the booted device refused adb ("unauthorized") until the
# boot timeout (2026-12-16/17/18). The key's fingerprint is logged (the base64 part of the public key,
# never the private key) to compare with the emulator's "Sending adb public key" line.
set -e
out="${1:-emulator-logcat.txt}"
adb="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platform-tools/adb"
"$adb" start-server
test -s "$HOME/.android/adbkey" || { echo "adb made no private key" >&2; exit 1; }
test -s "$HOME/.android/adbkey.pub" || { echo "adb made no public key" >&2; exit 1; }
echo "adb public key sha256 before launch: $(cut -d' ' -f1 "$HOME/.android/adbkey.pub" | tr -d '\n' | sha256sum | cut -d' ' -f1)"
set +e
(
  while true; do
    "$adb" wait-for-device 2>/dev/null
    echo "=== device seen $(date -u +%H:%M:%S) ===" >> "$out"
    "$adb" logcat -b main -b system -b crash -v threadtime >> "$out" 2>&1
    echo "=== logcat ended $(date -u +%H:%M:%S) ===" >> "$out"
    sleep 1
  done
) > /dev/null 2>&1 &
