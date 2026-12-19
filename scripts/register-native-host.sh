#!/usr/bin/env bash
# Register Native Messaging for the current user on Linux or macOS.
# Points browsers at the separate 1Key-BrowserSupport helper.
# Usage:
#   ./scripts/register-native-host.sh
#   NATIVE_HOST_PATH=/path/to/1Key-BrowserSupport ./scripts/register-native-host.sh
#   CHROME_EXTENSION_ID=<id> FIREFOX_EXTENSION_ID=1key@mmsuo ./scripts/register-native-host.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
HOST_NAME="com.mmsuo.1key"
CHROME_EXTENSION_ID="${CHROME_EXTENSION_ID:-gnknchkoacddibpoppnalfhlbnlbhaon}"
FIREFOX_EXTENSION_ID="${FIREFOX_EXTENSION_ID:-1key@mmsuo}"

resolve_host() {
  if [[ -n "${NATIVE_HOST_PATH:-}" ]]; then
    echo "$NATIVE_HOST_PATH"
    return
  fi
  local onekey_host
  onekey_host="$(printenv 1KEY_NATIVE_HOST || true)"
  if [[ -n "$onekey_host" ]]; then
    echo "$onekey_host"
    return
  fi
  if [[ -n "${INTRANETPASS_NATIVE_HOST:-}" ]]; then
    echo "$INTRANETPASS_NATIVE_HOST"
    return
  fi

  local candidates=(
    "$SCRIPT_DIR/bin/1Key-BrowserSupport"
    "$SCRIPT_DIR/1Key-BrowserSupport"
    "$SCRIPT_DIR/1Key.app/Contents/MacOS/1Key-BrowserSupport"
    "$SCRIPT_DIR/../bin/1Key-BrowserSupport"
    "$SCRIPT_DIR/../../bin/1Key-BrowserSupport"
    "$SCRIPT_DIR/../desktopApp/build/native-host/1Key-BrowserSupport"
    "/opt/1key/bin/1Key-BrowserSupport"
    "/Applications/1Key.app/Contents/MacOS/1Key-BrowserSupport"
  )
  local candidate
  for candidate in "${candidates[@]}"; do
    if [[ -e "$candidate" ]]; then
      echo "$candidate"
      return
    fi
  done
  return 1
}

HOST_PATH="$(resolve_host || true)"
if [[ -z "${HOST_PATH}" || ! -e "$HOST_PATH" ]]; then
  echo "Native Messaging helper 1Key-BrowserSupport is missing." >&2
  echo "Packaged install: run this script from the app directory, or set NATIVE_HOST_PATH." >&2
  echo "Development: ./gradlew :desktopApp:prepareNativeHost" >&2
  exit 1
fi
HOST_PATH="$(cd "$(dirname "$HOST_PATH")" && pwd)/$(basename "$HOST_PATH")"
if [[ -w "$HOST_PATH" ]]; then
  chmod +x "$HOST_PATH" || true
fi

DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
MANIFEST_DIR="$DATA_HOME/1key/native-messaging"
uname_s="$(uname -s)"
if [[ "$uname_s" == "Darwin" ]]; then
  MANIFEST_DIR="$HOME/Library/Application Support/1Key/native-messaging"
fi
mkdir -p "$MANIFEST_DIR"

CHROME_MANIFEST="$MANIFEST_DIR/${HOST_NAME}.chrome.json"
FIREFOX_MANIFEST="$MANIFEST_DIR/${HOST_NAME}.firefox.json"

cat > "$CHROME_MANIFEST" <<EOF
{
  "name": "$HOST_NAME",
  "description": "1Key native host",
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
  "description": "1Key native host",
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
echo "Host path: $HOST_PATH"
echo "Start only the desktop app. Browsers briefly launch 1Key-BrowserSupport."
