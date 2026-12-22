#!/bin/sh
# Logs which window has the focus on the emulator, and the resumed activity (the API 35 focus flake).
adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | sed "s/^/focus $1: /"
adb shell dumpsys activity activities | grep -E 'topResumedActivity|ResumedActivity:' | sed "s/^/focus $1: /"
exit 0
