#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
app="$PWD/build/Mac Pen Helper.app"
mkdir -p "$app/Contents/MacOS"
cat > "$app/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0">
<dict>
<key>CFBundleExecutable</key><string>MacPenHelper</string>
<key>CFBundleName</key><string>Mac Pen Helper</string>
<key>CFBundleIdentifier</key><string>io.github.zhiisland.macpenremote.helper</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>CFBundleVersion</key><string>2</string>
<key>CFBundleShortVersionString</key><string>1.1</string>
<key>LSUIElement</key><true/>
<key>NSLocalNetworkUsageDescription</key><string>同已配对的手机建立加密连接。</string>
</dict></plist>
PLIST
go build -trimpath -o "$app/Contents/MacOS/pen-bridge" ./MacHelper/bridge
swiftc -O MacHelper/main.swift MacHelper/PairingStore.swift -o "$app/Contents/MacOS/MacPenHelper"
codesign --force --sign - "$app/Contents/MacOS/pen-bridge"
codesign --force --sign - "$app"
codesign --verify --deep --strict "$app"
printf '%s\n' "$app"
