#!/usr/bin/env bash
# Build an unsigned IPA for SideStore, AltStore or Sideloadly. Needs Xcode and XcodeGen.
set -euo pipefail
cd "$(dirname "$0")"
xcodegen generate
xcodebuild -project CB350Link.xcodeproj -scheme CB350Link -configuration Release \
  -destination 'generic/platform=iOS' -derivedDataPath build/ipa CODE_SIGNING_ALLOWED=NO -quiet build
STAGE="$(mktemp -d)"
mkdir "$STAGE/Payload"
ditto build/ipa/Build/Products/Release-iphoneos/CB350Link.app "$STAGE/Payload/CB350Link.app"
ditto -c -k --keepParent "$STAGE/Payload" build/CB350Link.ipa
echo "Built App/build/CB350Link.ipa"
