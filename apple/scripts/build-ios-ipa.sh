#!/usr/bin/env bash
set -euo pipefail

# Build iOS Universal (iPhone + iPad) ClearOfficeViewer archive and optional signed .ipa.
# Run on macOS with Xcode 15+ and iOS SDK installed.
#
# Environment variables:
#   APPLE_TEAM_ID           - Required for signed device builds & .ipa export
#   IOS_EXPORT_METHOD       - app-store-connect | ad-hoc | development (default: ad-hoc)

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APPLE_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
DIST_DIR="${APPLE_DIR}/dist/iOS"
ARCHIVE_PATH="${DIST_DIR}/ClearOfficeViewer-iOS.xcarchive"
EXPORT_DIR="${DIST_DIR}/ipa"
METHOD="${IOS_EXPORT_METHOD:-ad-hoc}"

rm -rf "${DIST_DIR}"
mkdir -p "${DIST_DIR}"

echo "==> Building iOS Simulator verification build..."
xcodebuild \
  -project "${APPLE_DIR}/ClearOfficeViewer.xcodeproj" \
  -scheme "ClearOfficeViewer-iOS" \
  -configuration Release \
  -destination "generic/platform=iOS Simulator" \
  CODE_SIGNING_ALLOWED=NO \
  build

if [[ -z "${APPLE_TEAM_ID:-}" ]]; then
  echo ""
  echo "NOTE: APPLE_TEAM_ID is not set, skipping signed device archive and .ipa export."
  echo "Set APPLE_TEAM_ID=<YOUR_TEAM_ID> (and configure signing in Xcode or keychain) to produce an .ipa."
  exit 0
fi

echo "==> Archiving signed iOS Universal binary (arm64)..."
xcodebuild \
  -project "${APPLE_DIR}/ClearOfficeViewer.xcodeproj" \
  -scheme "ClearOfficeViewer-iOS" \
  -configuration Release \
  -destination "generic/platform=iOS" \
  DEVELOPMENT_TEAM="${APPLE_TEAM_ID}" \
  -archivePath "${ARCHIVE_PATH}" \
  -allowProvisioningUpdates \
  archive

if [[ "${METHOD}" == "app-store-connect" ]]; then
  TEMPLATE="${SCRIPT_DIR}/ExportOptions-AppStore.plist"
else
  TEMPLATE="${SCRIPT_DIR}/ExportOptions-AdHoc.plist"
fi

RENDERED_PLIST="${DIST_DIR}/ExportOptions.plist"
sed "s/__TEAM_ID__/${APPLE_TEAM_ID}/g" "${TEMPLATE}" > "${RENDERED_PLIST}"

xcodebuild -exportArchive \
  -archivePath "${ARCHIVE_PATH}" \
  -exportOptionsPlist "${RENDERED_PLIST}" \
  -exportPath "${EXPORT_DIR}" \
  -allowProvisioningUpdates

echo "==> Done: ${EXPORT_DIR}"
