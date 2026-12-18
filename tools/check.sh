#!/usr/bin/env bash
# The project's check script: the build gate for CI and for the heavy test runner.
#
#   tools/check.sh build                         Build gate in this checkout: unit tests, screenshot
#                                                comparison, debug and release builds, lint, unsigned
#                                                release bundle, licence check, test APK.
#   tools/check.sh journey                       Emulator journeys on the attached, booted device; set
#                                                ANDROID_SERIAL when more than one device is attached.
#   check.sh runner <clone> <ref> <sha>          Runner job: prepare <clone> read-only from GitHub
#                                                (fetch <ref>, check out <sha> detached, verify), then
#                                                the build gate there.
#   check.sh runner <clone> <ref> <sha> tv-adb-stress (race|fixed) <rounds>
#                                                Runner job: instead of the gate, <rounds> (1-30) cold
#                                                boots of the API 36 Android TV emulator, each in a fresh
#                                                HOME, with adb started in CI's old order (race) or the
#                                                fixed one; reports per round whether adb was let in.
#
# The runner keeps its own reviewed copy of this file outside the checkout and runs that copy, so a
# commit cannot change the gate that checks it; each report prints the SHA-256 of both copies. The
# runner wraps every job in `timeout` and never retries. CI runs the copy in the repository.
#
# Runner setup failures exit at once with their own codes, never confused with a red step:
#   95 environment (GRADLE_USER_HOME, ANDROID_HOME)   96 dirty tree   97 fetch failed
#   98 commit mismatch (remote tip or checkout)        99 no clone
# Every gate step prints "STEP <name> exit <code>"; later steps still run after a failed one, and the
# script exits 1 if any step failed. MAX_WORKERS caps Gradle's workers (2; 8 on the runner). Nothing
# here signs, pushes, retries or needs credentials.
#
# Emulator work on the runner stays under $RUNNER_ROOT (an SDK overlay with the pinned image, the AVD,
# throwaway homes), uses its own ports (adb server 5137, emulator 5654, outside the range other adb
# servers scan) and stops only the process groups it started, also when the job is cut off.
set -uo pipefail

RUNNER_ROOT=/data/fernseher
failed=()
gradle_flags=()

step() {
    local name="$1"; shift
    echo "::group::$name"
    "$@"
    local code=$?
    echo "::endgroup::"
    echo "STEP $name exit $code"
    [ "$code" -eq 0 ] || failed+=("$name")
    return 0
}

gradle() {
    # The guarded expansion keeps an empty array safe under `set -u` on bash before 4.4.
    ./gradlew --no-configuration-cache --max-workers="$MAX_WORKERS" ${gradle_flags[@]+"${gradle_flags[@]}"} "$@"
}

build() {
    # Unqualified task names run in every module that has the task, so a new module is checked without
    # changing this file.
    step unit-tests gradle testDebugUnitTest
    step screenshots gradle verifyRoborazziDebug
    step assemble gradle :app:assembleDebug :app:assembleRelease
    step lint gradle lintDebug
    step release-bundle gradle :app:bundleRelease
    step licences gradle :app:checkLicenceCoverage
    step android-test-apk gradle :app:assembleDebugAndroidTest
}

journey() {
    # The suite itself fails if the device is not on UTC (HelloJourneyTest.emulatorRunsInUtc).
    step journeys gradle :app:connectedDebugAndroidTest
}

setup_fail() {
    echo "SETUP FAILED ($1): $2"
    exit "$1"
}

sha256() {
    sha256sum "$1" 2>/dev/null | cut -d' ' -f1 || echo "missing"
}

# --- tv-adb-stress -------------------------------------------------------------------------------
# On CI the TV emulator sometimes booted but refused adb ("unauthorized") to the end: the early
# logcat started the adb server alongside the emulator, and on a fresh runner the two made different
# keys. Each round boots the emulator in a fresh HOME, starts adb the old way (race: the server comes
# up in the background as the emulator starts) or the fixed way (.github/scripts/early_logcat.sh:
# server and key first), and reports whether adb got in, with the key fingerprints: the host's key
# when adb first answered, at the end of the round, and the one the emulator handed the guest.

EMU_SDK="$RUNNER_ROOT/sdk"
EMU_AVD_HOME="$RUNNER_ROOT/avd"
EMU_AVD=tvstress
EMU_PORT=5654
EMU_SERIAL="emulator-$EMU_PORT"
ADB_PORT=5137
STRESS_HOME="$RUNNER_ROOT/tmp/stress-home"
stress_groups=()   # process groups this job started; the emulator's first once it runs
stress_emu=""      # the emulator's process group
stress_started=""  # set while this job has started anything that needs stopping

now() { date +%s.%N; }

key_hash() {
    # A short fingerprint of a public key's base64 part (never the private key), as CI logs it.
    if [ -n "$1" ]; then printf '%s' "$1" | sha256sum | cut -c1-16; else echo none; fi
}

host_key() {
    [ -s "$HOME/.android/adbkey.pub" ] && cut -d' ' -f1 "$HOME/.android/adbkey.pub" | tr -d '\n'
    return 0
}

# Every adb call has a time limit, so a hung adb can't hold a round, or the cleanup, past its budget.
stress_adb() {
    timeout -k 5 15 "$EMU_SDK/platform-tools/adb" "$@"
}

# The PID listening on our adb server port, if any (the server leaves our process groups: it starts
# its own session).
adb_listener() {
    ss -Hltnp "sport = :$ADB_PORT" 2>/dev/null | grep -oE 'pid=[0-9]+' | head -1 | cut -d= -f2
}

# Whether anyone, of any user, listens on our adb server port.
adb_port_busy() {
    [ -n "$(ss -Hltn "sport = :$ADB_PORT" 2>/dev/null)" ]
}

group_alive() { kill -0 -- "-$1" 2>/dev/null; }

kill_group() {
    local pgid="$1"
    group_alive "$pgid" || return 0
    kill -TERM -- "-$pgid" 2>/dev/null
    for _ in $(seq 1 10); do group_alive "$pgid" || return 0; sleep 0.5; done
    kill -KILL -- "-$pgid" 2>/dev/null
    sleep 0.5
}

# Stops what this job started, and only that: first the logcat loops (else they start a new adb
# server), then the emulator, then our adb server. Returns 1 if anything is left.
stress_stop() {
    local pgid left=0 pid
    [ -n "$stress_started" ] || return 0
    for pgid in "${stress_groups[@]+"${stress_groups[@]}"}"; do
        [ "$pgid" = "$stress_emu" ] || kill_group "$pgid"
    done
    if [ -n "$stress_emu" ] && group_alive "$stress_emu"; then
        stress_adb -s "$EMU_SERIAL" emu kill >/dev/null 2>&1
        for _ in $(seq 1 15); do group_alive "$stress_emu" || break; sleep 1; done
        kill_group "$stress_emu"
    fi
    stress_adb kill-server >/dev/null 2>&1
    sleep 1
    pid="$(adb_listener)"
    if [ -n "$pid" ]; then
        # It listens on our own port, so it is our server: stop that one process.
        kill -KILL "$pid" 2>/dev/null
        sleep 0.5
    fi
    for pgid in "${stress_groups[@]+"${stress_groups[@]}"}"; do
        if group_alive "$pgid"; then echo "NOTE: process group $pgid is still there"; left=1; fi
    done
    if adb_port_busy; then echo "NOTE: something still listens on port $ADB_PORT"; left=1; fi
    # Only looks: an emulator that left its group would block the other project's next job.
    # By process name (comm, at most 15 characters), as the runner checks it: a command line could match by accident.
    if ps -u "$(id -u)" -o comm= 2>/dev/null | grep -q '^qemu-system'; then echo "NOTE: an emulator process is still running"; left=1; fi
    stress_groups=()
    stress_emu=""
    stress_started=""
    return "$left"
}

# Runs "$@" as the leader of a new session, in the background, and records its process group.
# From a non-interactive bash the child is no group leader, so setsid doesn't fork and $! is the group.
stress_spawn() {
    local log="$1"; shift
    stress_started=1
    setsid "$@" > "$log" 2>&1 < /dev/null &
    stress_groups+=("$!")
}

stress_setup() {
    mkdir -p "$EMU_SDK/system-images" "$EMU_AVD_HOME" "$RUNNER_ROOT/tmp"
    ln -sfn "$ANDROID_HOME/emulator" "$EMU_SDK/emulator"
    ln -sfn "$ANDROID_HOME/platform-tools" "$EMU_SDK/platform-tools"
    # The pinned, checksum-checked image (downloaded once) and the pinned emulator build.
    ANDROID_HOME="$EMU_SDK" EMULATOR_API=36 EMULATOR_TARGET=android-tv RUNNER_TEMP="$RUNNER_ROOT/tmp" \
        python3 -B .github/scripts/pin_emulator_image.py || return 1
    # The AVD as CI's tv_1080p profile makes it, but with the runner's two cores.
    mkdir -p "$EMU_AVD_HOME/$EMU_AVD.avd"
    printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-36\n' "$EMU_AVD_HOME/$EMU_AVD.avd" > "$EMU_AVD_HOME/$EMU_AVD.ini"
    cat > "$EMU_AVD_HOME/$EMU_AVD.avd/config.ini" <<'AVD'
AvdId=tvstress
avd.ini.displayname=tvstress
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=4096
vm.heapSize=512
image.sysdir.1=system-images/android-36/android-tv/x86_64/
tag.id=android-tv
tag.display=Android TV
hw.lcd.width=1920
hw.lcd.height=1080
hw.lcd.density=320
hw.keyboard=yes
hw.dPad=yes
hw.mainKeys=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
disk.dataPartition.size=6G
PlayStore.enabled=false
AVD
}

# One round; prints a ROUND line. Returns 1 only if what it started could not be stopped.
stress_round() {
    local order="$1" round="$2"
    if adb_port_busy; then echo "port $ADB_PORT is busy before round $round"; return 1; fi
    rm -rf "$STRESS_HOME"
    mkdir -p "$STRESS_HOME/.android" "$STRESS_HOME/tmp"
    export HOME="$STRESS_HOME" ANDROID_USER_HOME="$STRESS_HOME/.android" TMPDIR="$STRESS_HOME/tmp"
    unset ANDROID_SDK_HOME ANDROID_EMULATOR_HOME ANDROID_PREFS_ROOT ANDROID_SERIAL ADB_VENDOR_KEYS
    local t_pre t_emu result="" early=""
    t_pre="$(now)"
    case "$order" in
        race)
            # CI's order until 2026-12-18: the logcat loop's adb starts the server in the background.
            cat > "$STRESS_HOME/old_early_logcat.sh" <<'OLD'
out="$1"
adb="$ANDROID_HOME/platform-tools/adb"
(
  while true; do
    "$adb" wait-for-device 2>/dev/null
    "$adb" logcat -b main -b system -b crash -v threadtime >> "$out" 2>&1
    sleep 1
  done
) > /dev/null 2>&1 &
OLD
            stress_spawn "$STRESS_HOME/pre.log" sh "$STRESS_HOME/old_early_logcat.sh" "$STRESS_HOME/logcat.txt"
            ;;
        fixed)
            stress_spawn "$STRESS_HOME/pre.log" sh .github/scripts/early_logcat.sh "$STRESS_HOME/logcat.txt"
            # The fixed script returns once the server and its key are there.
            local pre="${stress_groups[-1]}"
            for _ in $(seq 1 300); do kill -0 "$pre" 2>/dev/null || break; sleep 0.1; done
            if kill -0 "$pre" 2>/dev/null || ! grep -q "adb public key sha256 before launch" "$STRESS_HOME/pre.log"; then
                result=INVALID
            else
                early="$(host_key)"
            fi
            ;;
    esac
    t_emu="$(now)"
    if [ -z "$result" ]; then
        stress_spawn "$STRESS_HOME/emulator.log" "$EMU_SDK/emulator/emulator" -avd "$EMU_AVD" -port "$EMU_PORT" \
            -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -camera-back none -timezone Etc/UTC \
            -no-snapshot -wipe-data -cores 2
        stress_emu="${stress_groups[-1]}"
        # The key the server holds is the file as it was when the server came up: watch closely.
        for _ in $(seq 1 150); do
            if [ -n "$(adb_listener)" ]; then [ -n "$early" ] || early="$(host_key)"; break; fi
            sleep 0.1
        done
    fi

    local state="" booted_at="" unauth_since="" start t
    start="$(date +%s)"
    while [ -z "$result" ]; do
        sleep 2
        t="$(date +%s)"
        state="$(stress_adb devices 2>/dev/null | awk -v s="$EMU_SERIAL" '$1 == s { print $2 }')"
        # The key the server holds: the file as it was when the server first answered.
        if [ -z "$early" ] && [ -n "$(adb_listener)" ]; then early="$(host_key)"; fi
        if [ -z "$booted_at" ] && grep -q "Boot completed" "$STRESS_HOME/emulator.log"; then booted_at="$t"; fi
        if [ "$state" = device ] && [ "$(stress_adb -s "$EMU_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
            result=OK
        elif [ -n "$booted_at" ] && [ "$state" = unauthorized ]; then
            [ -n "$unauth_since" ] || unauth_since="$t"
            [ $((t - unauth_since)) -lt 40 ] || result=UNAUTHORIZED
        elif ! group_alive "$stress_emu"; then
            result=EMULATOR_GONE
        elif [ $((t - start)) -ge 300 ]; then
            if [ "$state" = unauthorized ]; then result=UNAUTHORIZED; else result="TIMEOUT(${state:-none})"; fi
        fi
        [ "$state" = unauthorized ] || unauth_since=""
    done

    local final sent boot same=different changed=no
    final="$(host_key)"
    sent="$(grep -oE 'Sending adb public key \[[A-Za-z0-9+/=]+' "$STRESS_HOME/emulator.log" 2>/dev/null | head -1 | sed 's/.*\[//')"
    boot="$(grep -oE 'Boot completed in [0-9]+ ms' "$STRESS_HOME/emulator.log" 2>/dev/null | grep -oE '[0-9]+' | head -1)"
    [ -n "$early" ] && [ "$early" = "$sent" ] && same=same
    [ -n "$early" ] && [ "$early" != "$final" ] && changed=yes
    printf 'ROUND %s %02d %-13s emulator %ss after adb  boot %sms  server %s  sent %s  keys %s  file changed %s\n' \
        "$order" "$round" "$result" "$(awk -v a="$t_emu" -v b="$t_pre" 'BEGIN { printf "%+.3f", a - b }')" "${boot:-?}" \
        "$(key_hash "$early")" "$(key_hash "$sent")" "$same" "$changed"
    if [ "$result" != OK ]; then
        echo "--- round $round: setup log, then the emulator's last lines"
        tail -n 5 "$STRESS_HOME/pre.log" 2>/dev/null
        tail -n 25 "$STRESS_HOME/emulator.log" 2>/dev/null
        echo "---"
    fi
    local pgid
    if [ "$round" = 1 ]; then
        echo "--- round 1: our processes and adb connections before stopping"
        for pgid in "${stress_groups[@]+"${stress_groups[@]}"}"; do ps -o pid=,pgid=,sid=,comm= -s "$pgid" 2>/dev/null; done
        ss -Htnp 2>/dev/null | grep -E ":($ADB_PORT|5037|$((EMU_PORT + 1)))\b" | head -8
        echo "---"
    fi
    STRESS_RESULTS+=("$result")
    stress_stop
}

tv_adb_stress() {
    local order="$1" rounds="$2" began round
    began="$(date +%s)"
    STRESS_RESULTS=()
    stress_setup || { echo "emulator setup failed"; return 1; }
    export ADB_LOCAL_TRANSPORT_MAX_PORT=$((EMU_PORT + 1)) ANDROID_ADB_SERVER_PORT="$ADB_PORT"
    export ANDROID_AVD_HOME="$EMU_AVD_HOME" ANDROID_SDK_ROOT="$EMU_SDK" ANDROID_HOME="$EMU_SDK"
    trap 'stress_stop' EXIT
    # timeout's TERM also ends the log's tee: ignore SIGPIPE so the cleanup still runs to the end.
    trap 'trap "" PIPE; stress_stop; exit 143' TERM INT
    for round in $(seq 1 "$rounds"); do
        # The runner stops jobs at 60 minutes: no new round after 48.
        if [ $(( $(date +%s) - began )) -ge 2880 ]; then echo "NOTE: time budget reached after $((round - 1)) rounds"; break; fi
        stress_round "$order" "$round" || { echo "stopping: round $round left something behind or could not start"; return 1; }
    done
    rm -rf "$STRESS_HOME"
    local ok=0 unauthorized=0 other=0 r
    for r in "${STRESS_RESULTS[@]}"; do
        case "$r" in OK) ok=$((ok + 1)) ;; UNAUTHORIZED) unauthorized=$((unauthorized + 1)) ;; *) other=$((other + 1)) ;; esac
    done
    echo "STRESS SUMMARY order=$order rounds=${#STRESS_RESULTS[@]} ok=$ok unauthorized=$unauthorized other=$other"
}

runner() {
    local clone="$1" ref="$2" sha="$3" task="${4:-build}" order="${5:-}" rounds="${6:-}"
    local self
    self="$(readlink -f "$0")"

    [[ "$sha" =~ ^[0-9a-f]{40}$ ]] || setup_fail 98 "not a full commit id: $sha"
    [[ "$ref" =~ ^[A-Za-z0-9._/-]+$ ]] || setup_fail 98 "unexpected ref name: $ref"
    case "$task" in
        build) ;;
        tv-adb-stress)
            [[ "$order" =~ ^(race|fixed)$ ]] || setup_fail 95 "tv-adb-stress order must be race or fixed (is '$order')"
            [[ "$rounds" =~ ^[0-9]+$ ]] && [ "$rounds" -ge 1 ] && [ "$rounds" -le 30 ] \
                || setup_fail 95 "tv-adb-stress rounds must be 1 to 30 (is '$rounds')"
            ;;
        *) setup_fail 95 "unknown task: $task" ;;
    esac
    case "${GRADLE_USER_HOME:-}" in
        "$RUNNER_ROOT"/*) ;;
        *) setup_fail 95 "GRADLE_USER_HOME must be set and lie under $RUNNER_ROOT (is '${GRADLE_USER_HOME:-}')" ;;
    esac
    [ -d "${ANDROID_HOME:-}" ] || setup_fail 95 "ANDROID_HOME must point at the SDK (is '${ANDROID_HOME:-}')"

    mkdir -p "$RUNNER_ROOT/logs"
    local log
    log="$RUNNER_ROOT/logs/$sha-$(date -u +%Y%m%dT%H%M%SZ).log"
    exec > >(tee -a "$log") 2>&1
    echo "log $log"

    [ -d "$clone/.git" ] || setup_fail 99 "no clone at $clone"
    cd "$clone" || setup_fail 99 "cannot enter $clone"
    [ -z "$(git status --porcelain)" ] || setup_fail 96 "working tree of $clone is not clean"
    git fetch --no-tags origin "refs/heads/$ref" || setup_fail 97 "git fetch origin refs/heads/$ref failed"
    local remote head
    remote="$(git rev-parse FETCH_HEAD)"
    [ "$remote" = "$sha" ] || setup_fail 98 "origin/$ref is $remote, expected $sha"
    git checkout --quiet --detach "$sha" || setup_fail 98 "checkout of $sha failed"
    head="$(git rev-parse HEAD)"
    [ "$head" = "$sha" ] || setup_fail 98 "HEAD is $head, expected $sha"
    echo "commit $sha (origin/$ref)"

    local held checkout
    held="$(sha256 "$self")"
    checkout="$(sha256 tools/check.sh)"
    echo "gate sha256 runner   $held  ($self)"
    echo "gate sha256 checkout $checkout  (tools/check.sh)"
    [ "$held" = "$checkout" ] || echo "NOTE: the checkout's tools/check.sh differs from the runner's reviewed copy"

    if [ "$task" = tv-adb-stress ]; then
        step tv-adb-stress tv_adb_stress "$order" "$rounds"
        return
    fi
    # The shared SDK is read-only: a missing SDK package fails the build instead of being downloaded.
    gradle_flags=(-Pandroid.builder.sdkDownload=false)
    MAX_WORKERS="${MAX_WORKERS:-8}"
    trap './gradlew --stop >/dev/null 2>&1 || true' EXIT
    build
}

case "${1:-}" in
    build)
        cd "$(dirname "$0")/.." || exit 2
        MAX_WORKERS="${MAX_WORKERS:-2}"
        build
        ;;
    journey)
        cd "$(dirname "$0")/.." || exit 2
        MAX_WORKERS="${MAX_WORKERS:-2}"
        journey
        ;;
    runner)
        [ $# -eq 4 ] || [ $# -eq 7 ] || { echo "usage: $0 runner <clone> <ref> <sha> [tv-adb-stress (race|fixed) <rounds>]"; exit 2; }
        runner "${@:2}"
        ;;
    *) sed -n '2,31p' "$0"; exit 2 ;;
esac

if [ ${#failed[@]} -ne 0 ]; then
    echo "FAILED: ${failed[*]}"
    exit 1
fi
echo "ALL STEPS PASSED"
