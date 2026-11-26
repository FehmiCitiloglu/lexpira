#!/usr/bin/env bash
# Manual-approval-gated store release preparation script for Google Play & Samsung Galaxy Store.
# IMPORTANT: This script NEVER publishes to Google Play or Samsung Galaxy Store automatically.
# It builds, verifies, signs (only when private environment signing variables are configured),
# records SHA-256 checksums + ProGuard mapping, and prints manual Seller Portal / Play Console upload instructions.

set -euo pipefail
cd "$(dirname "$0")/../.."

if [[ -z "${JAVA_HOME:-}" && -d '/Applications/Android Studio.app/Contents/jbr/Contents/Home' ]]; then
  export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
fi
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"

echo "=== Lexpira / Tomevo Store Release Preparation (Manual Approval Required) ==="
echo "Target stores: Google Play (signed AAB) & Samsung Galaxy Store (signed AAB / APK)"
echo "This script will NOT upload or publish anything automatically."
echo ""

if [[ -z "${LEXPIRA_UPLOAD_KEYSTORE:-}" ]]; then
  echo "WARNING: LEXPIRA_UPLOAD_KEYSTORE is not set."
  echo "Release artifacts will be built UNSIGNED (suitable for verification only, NOT store upload)."
else
  echo "Upload signing configured via environment variables (keystore path hidden)."
fi

if [[ "${LEXPIRA_CONFIRM_RELEASE_BUILD:-}" != "YES" ]]; then
  read -r -p "Proceed with full release verification & artifact build? [y/N] " reply
  if [[ ! "$reply" =~ ^[Yy]$ ]]; then
    echo "Aborted by owner."
    exit 1
  fi
fi

# 1. Run full release gate (tests, lint, notices, debug/smoke/release builds, 16 KiB ELF + zipalign)
bash tools/release/check_release.sh

# 2. Also assemble signed/unsigned release APK for Samsung Galaxy Store APK track option
./gradlew :app:assembleRelease --console=plain
RELEASE_APK="app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$RELEASE_APK" && -f "app/build/outputs/apk/release/app-release-unsigned.apk" ]]; then
  RELEASE_APK="app/build/outputs/apk/release/app-release-unsigned.apk"
fi
python3 tools/release/audit_native_alignment.py "$RELEASE_APK"

# 3. Export SHA-256 manifest & verify mapping.txt retention
OUT_DIR="build/store-release-packet"
mkdir -p "$OUT_DIR"
cp app/build/outputs/bundle/release/app-release.aab "$OUT_DIR/"
cp "$RELEASE_APK" "$OUT_DIR/"
cp app/build/outputs/mapping/release/mapping.txt "$OUT_DIR/"
(
  cd "$OUT_DIR"
  shasum -a 256 app-release.aab "$(basename "$RELEASE_APK")" mapping.txt > SHA256SUMS.txt
)

echo ""
echo "=== Store Release Packet Ready: $OUT_DIR ==="
cat "$OUT_DIR/SHA256SUMS.txt"
echo ""
echo "Next manual steps (requires explicit owner action):"
echo "  1. Complete physical Galaxy Tab S10 Ultra acceptance checklist: docs/testing/spen-device-test-plan.md"
echo "  2. Review Google Play checklist: docs/release/google-play-checklist.md"
echo "  3. Review Samsung Galaxy Store checklist: docs/release/galaxy-store-checklist.md"
echo "  4. Upload app-release.aab + mapping.txt manually to Play Console (Internal/Closed Testing first)."
echo "  5. Upload signed artifact manually to Samsung Galaxy Store Seller Portal."
