#!/bin/sh
# Streams the emulator's logcat (main, system, crash) to a file from the moment adb sees the device,
# again after each time it drops offline, so a job that dies right after boot keeps the evidence.
# Started in the background before the emulator launches; the job's end stops it.
out="${1:-emulator-logcat.txt}"
adb="${ANDROID_HOME:-$ANDROID_SDK_ROOT}/platform-tools/adb"
(
  while true; do
    "$adb" wait-for-device 2>/dev/null
    echo "=== device seen $(date -u +%H:%M:%S) ===" >> "$out"
    "$adb" logcat -b main -b system -b crash -v threadtime >> "$out" 2>&1
    echo "=== logcat ended $(date -u +%H:%M:%S) ===" >> "$out"
    sleep 1
  done
) > /dev/null 2>&1 &
