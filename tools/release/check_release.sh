#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

# Android Studio's JBR is sufficient on a clean macOS workstation.
if [[ -z "${JAVA_HOME:-}" && -d '/Applications/Android Studio.app/Contents/jbr/Contents/Home' ]]; then
  export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
fi
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"

./gradlew :app:exportReleaseDependencyInventory --console=plain
python3 tools/release/build_notices.py --fetch-missing
python3 -m unittest discover -s tools/release -p 'test_*.py'
python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'
# Run debug tests and lint before release/smoke builds so parallel KSP tasks do not race with Lint file scans.
./gradlew testDebugUnitTest :app:lintDebug --console=plain
./gradlew :app:assembleDebug :app:assembleSmoke :app:bundleRelease --console=plain
python3 tools/release/audit_native_alignment.py app/build/outputs/apk/smoke/app-smoke.apk
python3 tools/release/audit_native_alignment.py app/build/outputs/bundle/release/app-release.aab
"$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 4 app/build/outputs/apk/smoke/app-smoke.apk
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify app/build/outputs/apk/smoke/app-smoke.apk
git diff --check
