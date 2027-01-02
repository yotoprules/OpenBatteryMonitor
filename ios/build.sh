#!/bin/sh
# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
# Builds the iPhone app on a Mac with Xcode 16 or newer, without an Xcode project.
#   ios/build.sh test    protocol tests, on the Mac itself
#   ios/build.sh ipa     build/ios/OpenBM.ipa, unsigned: whatever installs it signs it
#   ios/build.sh shots   pictures of the demo on a simulated iPhone XS, in build/ios/shots
set -e
cd "$(dirname "$0")/.."
B=build/ios MIN=17.0
mkdir -p $B

app() { # sdk, target, folder
  rm -rf "$3"; mkdir -p "$3"
  xcrun -sdk "$1" swiftc -swift-version 5 -O -whole-module-optimization -parse-as-library -target "$2" -module-name OpenBM ios/Sources/*.swift -o "$3/OpenBM"
  xcrun actool ios/Assets.xcassets --compile "$3" --platform "$1" --minimum-deployment-target $MIN --target-device iphone \
    --app-icon AppIcon --output-partial-info-plist $B/icon.plist --output-format human-readable-text
  cp ios/Info.plist "$3/Info.plist"
  /usr/libexec/PlistBuddy -c "Merge $B/icon.plist" \
    -c "Add :CFBundleSupportedPlatforms array" -c "Add :CFBundleSupportedPlatforms:0 string $4" \
    -c "Add :DTPlatformName string $1" -c "Add :DTSDKName string $1$(xcrun -sdk "$1" --show-sdk-version)" "$3/Info.plist"
  plutil -convert binary1 "$3/Info.plist"
  printf 'APPL????' > "$3/PkgInfo"
  cp LICENSE ADDITIONAL-TERMS.md "$3/"
}

case "$1" in
test)
  xcrun -sdk macosx swiftc -swift-version 5 -O -o $B/tests ios/Sources/Proto.swift ios/Sources/Session.swift ios/Sources/Store.swift ios/Sources/Demo.swift ios/Tests/main.swift
  $B/tests ;;
ipa)
  app iphoneos arm64-apple-ios$MIN $B/Payload/OpenBM.app iPhoneOS
  strip -x $B/Payload/OpenBM.app/OpenBM
  codesign -f -s - $B/Payload/OpenBM.app
  rm -f $B/OpenBM.ipa
  (cd $B && zip -qry OpenBM.ipa Payload)
  ls -l $B/OpenBM.ipa ;;
shots)
  app iphonesimulator "$(uname -m)-apple-ios$MIN-simulator" $B/sim/OpenBM.app iPhoneSimulator
  codesign -f -s - $B/sim/OpenBM.app
  OS=$(xcrun simctl list runtimes | sed -n 's/.*\(com.apple.CoreSimulator.SimRuntime.iOS-18[-0-9]*\).*/\1/p' | tail -1)
  D=$(xcrun simctl create openbm-xs com.apple.CoreSimulator.SimDeviceType.iPhone-XS "$OS")
  trap 'xcrun simctl delete "$D"' EXIT
  xcrun simctl bootstatus "$D" -b > /dev/null
  xcrun simctl install "$D" $B/sim/OpenBM.app
  mkdir -p $B/shots
  shot() { # name, then arguments for the app
    N=$1; shift
    xcrun simctl terminate "$D" org.openbm.monitor 2> /dev/null || true
    xcrun simctl launch "$D" org.openbm.monitor "$@"
    sleep 6
    xcrun simctl io "$D" screenshot $B/shots/"$N".png
    # still running, so it did not crash
    xcrun simctl spawn "$D" launchctl list | grep -q org.openbm.monitor
  }
  shot first
  shot battery -demo
  shot history -demo -tab 1
  shot settings -demo -tab 2
  xcrun simctl ui "$D" appearance dark
  shot dark -demo -tab 1 ;;
*) sed -n 3,7p "$0"; exit 1 ;;
esac
