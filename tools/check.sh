#!/usr/bin/env bash
# The project's check script, shared by CI and the heavy test runner.
#
#   tools/check.sh build                 Build gate: unit tests, screenshot comparison, debug and release builds,
#                                        lint, unsigned release bundle, licence check, test APK.
#   tools/check.sh verify <ref> <sha>    Checks that the checkout and the remote branch tip both are <sha>
#                                        (the full 40-character commit id). Run it before anything else.
#   tools/check.sh journey               Emulator journeys on the attached, booted device (adb).
#   tools/check.sh runner <ref> <sha>    verify, then build. Stops after verify if it fails.
#
# Every step prints "STEP <name> exit <code>"; later steps still run after a failed one, and the script
# exits non-zero if any step failed. MAX_WORKERS (default 2) caps Gradle's workers. Nothing here signs,
# pushes or needs credentials.
set -uo pipefail

cd "$(dirname "$0")/.."
MAX_WORKERS="${MAX_WORKERS:-2}"
failed=()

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
    ./gradlew --no-configuration-cache --max-workers="$MAX_WORKERS" "$@"
}

verify() {
    local ref="$1" sha="$2"
    if ! [[ "$sha" =~ ^[0-9a-f]{40}$ ]]; then
        echo "not a full commit id: $sha"; return 2
    fi
    local head remote
    head="$(git rev-parse HEAD)" || return 2
    remote="$(git ls-remote origin "refs/heads/$ref" | cut -f1)" || return 2
    echo "expected $sha"
    echo "checkout $head"
    echo "origin/$ref $remote"
    [ "$head" = "$sha" ] && [ "$remote" = "$sha" ] && [ -z "$(git status --porcelain)" ]
}

build() {
    step unit-tests gradle :app:testDebugUnitTest :core:ui:testDebugUnitTest
    step screenshots gradle :core:ui:verifyRoborazziDebug
    step assemble gradle :app:assembleDebug :app:assembleRelease
    step lint gradle :app:lintDebug :core:ui:lintDebug
    step release-bundle gradle :app:bundleRelease
    step licences gradle :app:checkLicenceCoverage
    step android-test-apk gradle :app:assembleDebugAndroidTest
}

journey() {
    # The suite itself fails if the device is not on UTC (HelloJourneyTest.emulatorRunsInUtc).
    step journeys gradle :app:connectedDebugAndroidTest
}

case "${1:-}" in
    build) build ;;
    verify) [ $# -eq 3 ] || { echo "usage: $0 verify <ref> <sha>"; exit 2; }; step verify verify "$2" "$3" ;;
    journey) journey ;;
    runner)
        [ $# -eq 3 ] || { echo "usage: $0 runner <ref> <sha>"; exit 2; }
        step verify verify "$2" "$3"
        [ ${#failed[@]} -eq 0 ] && build
        ;;
    *) sed -n '2,15p' "$0"; exit 2 ;;
esac

if [ ${#failed[@]} -ne 0 ]; then
    echo "FAILED: ${failed[*]}"
    exit 1
fi
echo "ALL STEPS PASSED"
