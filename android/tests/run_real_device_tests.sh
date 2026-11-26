#!/bin/sh
# Run the prepared CPU/GPU instrumentation on one explicitly selected physical device.
set -eu
TEST_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ANDROID_DIR=$(CDPATH= cd -- "$TEST_DIR/.." && pwd)
TV1_DIR=$(CDPATH= cd -- "$ANDROID_DIR/.." && pwd)
ANDROID_HOME=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
ADB="$ANDROID_HOME/platform-tools/adb"
if [ "$#" -ne 1 ] || [ ! -x "$ADB" ]; then
    printf '%s\n' 'Usage: ANDROID_HOME=/path/to/sdk ./tests/run_real_device_tests.sh DEVICE_SERIAL' >&2
    exit 2
fi
TV1_SERIAL=$1
case "$TV1_SERIAL" in emulator-*) printf '%s\n' 'Select a physical Android device, not an emulator.' >&2; exit 2;; esac
if [ "$("$ADB" -s "$TV1_SERIAL" get-state 2>/dev/null)" != device ]; then
    printf '%s\n' 'Device is not authorized or connected. Check adb devices -l and accept the USB debugging prompt.' >&2
    exit 2
fi
if [ "$("$ADB" -s "$TV1_SERIAL" shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ]; then
    printf '%s\n' 'The selected device reports that it is an emulator.' >&2
    exit 2
fi
TV1_RUN_ID=$(date '+%Y%m%d_%H%M%S')
TV1_OUTPUT="$TV1_DIR/results/restoration/real_device_$TV1_RUN_ID"
mkdir -p "$TV1_OUTPUT"
export ANDROID_HOME
export ANDROID_SERIAL="$TV1_SERIAL"
{
    printf 'manufacturer: '; "$ADB" -s "$TV1_SERIAL" shell getprop ro.product.manufacturer | tr -d '\r'
    printf 'model: '; "$ADB" -s "$TV1_SERIAL" shell getprop ro.product.model | tr -d '\r'
    printf 'android: '; "$ADB" -s "$TV1_SERIAL" shell getprop ro.build.version.release | tr -d '\r'
    printf 'api: '; "$ADB" -s "$TV1_SERIAL" shell getprop ro.build.version.sdk | tr -d '\r'
    printf 'soc: '; "$ADB" -s "$TV1_SERIAL" shell getprop ro.soc.model | tr -d '\r'
} > "$TV1_OUTPUT/device.txt"
TV1_STATUS=0
for TV1_TEST in cpuMatchesFiveReferences cpuMatchesFiveTiledReferences publicCpuRestoresLargeBitmap gpuMatchesFiveReferencesWhenSupported gpuMatchesTiledReferencesWhenSupported publicApiAndAutoBackend; do
    printf '\nRunning %s\n' "$TV1_TEST"
    TV1_MARKER="$TV1_OUTPUT/$TV1_TEST.started"
    touch "$TV1_MARKER"
    TV1_LOG_START=$("$ADB" -s "$TV1_SERIAL" shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')
    if (cd "$ANDROID_DIR" && ./gradlew --no-daemon :restoration-engine:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=vn.tv1.restoration.EngineDeviceTest#$TV1_TEST") > "$TV1_OUTPUT/$TV1_TEST.gradle.log" 2>&1; then
        printf 'Gradle completed for %s; inspect XML for pass or skip.\n' "$TV1_TEST"
    else
        printf 'Gradle failed for %s; inspect the saved logs.\n' "$TV1_TEST" >&2
        TV1_STATUS=1
    fi
    "$ADB" -s "$TV1_SERIAL" logcat -d -v time -T "$TV1_LOG_START" -s TV1RestorationTest:I TestRunner:I tflite:I '*:S' > "$TV1_OUTPUT/$TV1_TEST.logcat.txt" || TV1_STATUS=1
    TV1_XML_DIR="$TV1_OUTPUT/${TV1_TEST}_xml"
    mkdir -p "$TV1_XML_DIR"
    find "$ANDROID_DIR/restoration-engine/build/outputs/androidTest-results/connected" -type f -name 'TEST-*.xml' -newer "$TV1_MARKER" -exec sh -c 'grep -q "name=\"$1\"" "$3" && cp "$3" "$2/" || true' sh "$TV1_TEST" "$TV1_XML_DIR" {} \; 2>/dev/null || TV1_STATUS=1
    if [ -z "$(ls -A "$TV1_XML_DIR")" ]; then
        printf 'No new XML result found for %s; inspect the saved Gradle log.\n' "$TV1_TEST" >&2
        TV1_STATUS=1
    fi
done
printf '\nSaved results to %s\n' "$TV1_OUTPUT"
printf '%s\n' 'A skipped GPU test is not a GPU pass. Inspect logcat for GPU node placement.'
exit "$TV1_STATUS"
