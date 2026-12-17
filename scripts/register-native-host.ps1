# Register the Native Messaging host for the current Windows user.
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
#   $env:CHROME_EXTENSION_ID = "<id>"; .\scripts\register-native-host.ps1

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$HostName = "com.mmsuo.intranetpass"
$ChromeExtensionId = if ($env:CHROME_EXTENSION_ID) { $env:CHROME_EXTENSION_ID } else { "gnknchkoacddibpoppnalfhlbnlbhaon" }
$FirefoxExtensionId = if ($env:FIREFOX_EXTENSION_ID) { $env:FIREFOX_EXTENSION_ID } else { "intranetpass@mmsuo" }

$HostDir = Join-Path $Root "desktopApp\build\native-host"
$HostPath = Join-Path $HostDir "intranetpass-nmh.bat"
if (-not (Test-Path $HostPath)) {
    Write-Error "Native host wrapper is missing. Run: gradlew.bat :desktopApp:prepareNativeHost"
}

$ChromeManifest = Join-Path $HostDir "$HostName.chrome.json"
$FirefoxManifest = Join-Path $HostDir "$HostName.firefox.json"
$EscapedHostPath = $HostPath.Replace("\", "\\")

@"
{
  "name": "$HostName",
  "description": "Intranet password autofill native host",
  "path": "$EscapedHostPath",
  "type": "stdio",
  "allowed_origins": [
    "chrome-extension://$ChromeExtensionId/"
  ]
}
"@ | Set-Content -Encoding utf8 $ChromeManifest

@"
{
  "name": "$HostName",
  "description": "Intranet password autofill native host",
  "path": "$EscapedHostPath",
  "type": "stdio",
  "allowed_extensions": [
    "$FirefoxExtensionId"
  ]
}
"@ | Set-Content -Encoding utf8 $FirefoxManifest

function Set-NativeHostKey([string]$KeyPath, [string]$ManifestPath) {
    New-Item -Path $KeyPath -Force | Out-Null
    Set-ItemProperty -Path $KeyPath -Name "(default)" -Value $ManifestPath
    Write-Host "Registry: $KeyPath -> $ManifestPath"
}

Set-NativeHostKey "HKCU:\Software\Google\Chrome\NativeMessagingHosts\$HostName" $ChromeManifest
Set-NativeHostKey "HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\$HostName" $ChromeManifest
Set-NativeHostKey "HKCU:\Software\Chromium\NativeMessagingHosts\$HostName" $ChromeManifest
Set-NativeHostKey "HKCU:\Software\Mozilla\NativeMessagingHosts\$HostName" $FirefoxManifest

Write-Host ""
Write-Host "Registered $HostName for Chrome/Edge extension $ChromeExtensionId and Firefox $FirefoxExtensionId"
Write-Host "Start the desktop app so the host can reach the loopback pairing file."
