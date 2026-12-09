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

runner() {
    local clone="$1" ref="$2" sha="$3"
    local self
    self="$(readlink -f "$0")"

    [[ "$sha" =~ ^[0-9a-f]{40}$ ]] || setup_fail 98 "not a full commit id: $sha"
    [[ "$ref" =~ ^[A-Za-z0-9._/-]+$ ]] || setup_fail 98 "unexpected ref name: $ref"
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
        [ $# -eq 4 ] || { echo "usage: $0 runner <clone> <ref> <sha>"; exit 2; }
        runner "$2" "$3" "$4"
        ;;
    *) sed -n '2,22p' "$0"; exit 2 ;;
esac

if [ ${#failed[@]} -ne 0 ]; then
    echo "FAILED: ${failed[*]}"
    exit 1
fi
echo "ALL STEPS PASSED"
