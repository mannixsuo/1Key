#!/usr/bin/env bash
# Remove user-level Native Messaging manifests written by register-native-host.sh.
set -euo pipefail

HOST_NAME="com.mmsuo.intranetpass"

remove_manifest() {
  local file="$1"
  if [[ -f "$file" ]]; then
    rm -f "$file"
    echo "Removed $file"
  fi
}

uname_s="$(uname -s)"
if [[ "$uname_s" == "Darwin" ]]; then
  remove_manifest "$HOME/Library/Application Support/Google/Chrome/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/Library/Application Support/Google/Chrome Beta/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/Library/Application Support/Chromium/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/Library/Application Support/Microsoft Edge/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/Library/Application Support/Mozilla/NativeMessagingHosts/${HOST_NAME}.json"
else
  remove_manifest "$HOME/.config/google-chrome/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/.config/google-chrome-beta/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/.config/chromium/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/.config/microsoft-edge/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/.config/microsoft-edge-beta/NativeMessagingHosts/${HOST_NAME}.json"
  remove_manifest "$HOME/.mozilla/native-messaging-hosts/${HOST_NAME}.json"
fi
