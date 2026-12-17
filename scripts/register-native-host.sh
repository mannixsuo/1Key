#!/usr/bin/env bash
# Register the Native Messaging host for the current user on Linux or macOS.
# Usage:
#   ./scripts/register-native-host.sh
#   CHROME_EXTENSION_ID=<id> FIREFOX_EXTENSION_ID=intranetpass@mmsuo ./scripts/register-native-host.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOST_NAME="com.mmsuo.intranetpass"
CHROME_EXTENSION_ID="${CHROME_EXTENSION_ID:-gnknchkoacddibpoppnalfhlbnlbhaon}"
FIREFOX_EXTENSION_ID="${FIREFOX_EXTENSION_ID:-intranetpass@mmsuo}"

if [[ ! -x "$ROOT/desktopApp/build/native-host/intranetpass-nmh" ]]; then
  echo "Native host wrapper is missing. Run: ./gradlew :desktopApp:prepareNativeHost" >&2
  exit 1
fi

HOST_PATH="$ROOT/desktopApp/build/native-host/intranetpass-nmh"
MANIFEST_DIR="$ROOT/desktopApp/build/native-host"
CHROME_MANIFEST="$MANIFEST_DIR/${HOST_NAME}.chrome.json"
FIREFOX_MANIFEST="$MANIFEST_DIR/${HOST_NAME}.firefox.json"

cat > "$CHROME_MANIFEST" <<EOF
{
  "name": "$HOST_NAME",
  "description": "Intranet password autofill native host",
  "path": "$HOST_PATH",
  "type": "stdio",
  "allowed_origins": [
    "chrome-extension://${CHROME_EXTENSION_ID}/"
  ]
}
EOF

cat > "$FIREFOX_MANIFEST" <<EOF
{
  "name": "$HOST_NAME",
  "description": "Intranet password autofill native host",
  "path": "$HOST_PATH",
  "type": "stdio",
  "allowed_extensions": [
    "$FIREFOX_EXTENSION_ID"
  ]
}
EOF

install_chrome_manifest() {
  local dir="$1"
  mkdir -p "$dir"
  cp "$CHROME_MANIFEST" "$dir/${HOST_NAME}.json"
  echo "Chrome/Edge manifest: $dir/${HOST_NAME}.json"
}

install_firefox_manifest() {
  local dir="$1"
  mkdir -p "$dir"
  cp "$FIREFOX_MANIFEST" "$dir/${HOST_NAME}.json"
  echo "Firefox manifest: $dir/${HOST_NAME}.json"
}

uname_s="$(uname -s)"
if [[ "$uname_s" == "Darwin" ]]; then
  install_chrome_manifest "$HOME/Library/Application Support/Google/Chrome/NativeMessagingHosts"
  install_chrome_manifest "$HOME/Library/Application Support/Google/Chrome Beta/NativeMessagingHosts"
  install_chrome_manifest "$HOME/Library/Application Support/Chromium/NativeMessagingHosts"
  install_chrome_manifest "$HOME/Library/Application Support/Microsoft Edge/NativeMessagingHosts"
  install_firefox_manifest "$HOME/Library/Application Support/Mozilla/NativeMessagingHosts"
else
  install_chrome_manifest "$HOME/.config/google-chrome/NativeMessagingHosts"
  install_chrome_manifest "$HOME/.config/google-chrome-beta/NativeMessagingHosts"
  install_chrome_manifest "$HOME/.config/chromium/NativeMessagingHosts"
  install_chrome_manifest "$HOME/.config/microsoft-edge/NativeMessagingHosts"
  install_chrome_manifest "$HOME/.config/microsoft-edge-beta/NativeMessagingHosts"
  install_firefox_manifest "$HOME/.mozilla/native-messaging-hosts"
fi

echo
echo "Registered $HOST_NAME for Chrome extension $CHROME_EXTENSION_ID and Firefox $FIREFOX_EXTENSION_ID"
echo "Start the desktop app so the host can reach the loopback pairing file."
