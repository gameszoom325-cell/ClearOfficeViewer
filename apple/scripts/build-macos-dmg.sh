#!/usr/bin/env bash
set -euo pipefail

# Build Universal macOS ClearOfficeViewer.app and package ClearOfficeViewer-macOS.dmg.
# Run on macOS with Xcode 15+ installed.
# Optional signing & notarization environment variables:
#   APPLE_TEAM_ID            - 10-char Apple Developer Team ID
#   APPLE_DEVELOPER_ID_APP   - "Developer ID Application: Your Name (TEAMID)"
#   APPLE_NOTARY_PROFILE     - Keychain profile created via `xcrun notarytool store-credentials`

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APPLE_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
DIST_DIR="${APPLE_DIR}/dist/macOS"
ARCHIVE_PATH="${DIST_DIR}/ClearOfficeViewer-macOS.xcarchive"
EXPORT_DIR="${DIST_DIR}/export"
DMG_STAGING="${DIST_DIR}/dmg-staging"
DMG_OUT="${DIST_DIR}/ClearOfficeViewer-macOS.dmg"

rm -rf "${DIST_DIR}"
mkdir -p "${EXPORT_DIR}" "${DMG_STAGING}"

echo "==> Running ClearOfficeCore unit tests..."
(cd "${APPLE_DIR}/ClearOfficeCore" && swift test)

echo "==> Building Release macOS app (Universal arm64 + x86_64)..."
SIGN_ARGS=()
if [[ -n "${APPLE_TEAM_ID:-}" ]]; then
  SIGN_ARGS+=("DEVELOPMENT_TEAM=${APPLE_TEAM_ID}")
else
  SIGN_ARGS+=("CODE_SIGNING_ALLOWED=NO" "CODE_SIGN_IDENTITY=")
fi

xcodebuild \
  -project "${APPLE_DIR}/ClearOfficeViewer.xcodeproj" \
  -scheme "ClearOfficeViewer-macOS" \
  -configuration Release \
  -destination "generic/platform=macOS" \
  ARCHS="arm64 x86_64" \
  ONLY_ACTIVE_ARCH=NO \
  -archivePath "${ARCHIVE_PATH}" \
  "${SIGN_ARGS[@]}" \
  archive

APP_PATH="${ARCHIVE_PATH}/Products/Applications/ClearOfficeViewer.app"
cp -R "${APP_PATH}" "${EXPORT_DIR}/ClearOfficeViewer.app"

if [[ -n "${APPLE_DEVELOPER_ID_APP:-}" ]]; then
  echo "==> Signing with Developer ID Application..."
  codesign --force --deep --options runtime --timestamp \
    --entitlements "${APPLE_DIR}/macOS/ClearOfficeViewer.entitlements" \
    --sign "${APPLE_DEVELOPER_ID_APP}" \
    "${EXPORT_DIR}/ClearOfficeViewer.app"
fi

echo "==> Packaging DMG..."
cp -R "${EXPORT_DIR}/ClearOfficeViewer.app" "${DMG_STAGING}/ClearOfficeViewer.app"
ln -s /Applications "${DMG_STAGING}/Applications"

hdiutil create \
  -volname "ClearOfficeViewer" \
  -srcfolder "${DMG_STAGING}" \
  -ov -format UDZO \
  "${DMG_OUT}"

if [[ -n "${APPLE_DEVELOPER_ID_APP:-}" ]]; then
  codesign --force --timestamp --sign "${APPLE_DEVELOPER_ID_APP}" "${DMG_OUT}"
fi

if [[ -n "${APPLE_NOTARY_PROFILE:-}" ]]; then
  echo "==> Notarizing and stapling DMG..."
  xcrun notarytool submit "${DMG_OUT}" --keychain-profile "${APPLE_NOTARY_PROFILE}" --wait
  xcrun stapler staple "${DMG_OUT}"
fi

echo "==> Done: ${DMG_OUT}"
