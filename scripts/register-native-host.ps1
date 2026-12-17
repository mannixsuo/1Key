# Register the Native Messaging host for the current Windows user.
# Works from a source checkout and from a packaged app image.
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
#   $env:NATIVE_HOST_PATH = "C:\path\to\intranetpass-nmh.bat"
#   $env:CHROME_EXTENSION_ID = "<id>"; .\scripts\register-native-host.ps1

$ErrorActionPreference = "Stop"
$ScriptDir = $PSScriptRoot
$HostName = "com.mmsuo.intranetpass"
$ChromeExtensionId = if ($env:CHROME_EXTENSION_ID) { $env:CHROME_EXTENSION_ID } else { "gnknchkoacddibpoppnalfhlbnlbhaon" }
$FirefoxExtensionId = if ($env:FIREFOX_EXTENSION_ID) { $env:FIREFOX_EXTENSION_ID } else { "intranetpass@mmsuo" }

function Resolve-NativeHost {
    if ($env:NATIVE_HOST_PATH) { return $env:NATIVE_HOST_PATH }
    if ($env:INTRANETPASS_NATIVE_HOST) { return $env:INTRANETPASS_NATIVE_HOST }

    $candidates = @(
        (Join-Path $ScriptDir "intranetpass-nmh.bat"),
        (Join-Path $ScriptDir "bin\intranetpass-nmh.bat"),
        (Join-Path $ScriptDir "..\intranetpass-nmh.bat"),
        (Join-Path $ScriptDir "..\..\intranetpass-nmh.bat"),
        (Join-Path $ScriptDir "..\desktopApp\build\native-host\intranetpass-nmh.bat"),
        (Join-Path $env:LOCALAPPDATA "IntranetPasswordAutofill\intranetpass-nmh.bat"),
        (Join-Path ${env:ProgramFiles} "IntranetPasswordAutofill\intranetpass-nmh.bat")
    )
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path $candidate)) {
            return (Resolve-Path $candidate).Path
        }
    }
    return $null
}

$HostPath = Resolve-NativeHost
if (-not $HostPath -or -not (Test-Path $HostPath)) {
    Write-Error "Native host launcher is missing. Packaged install: run this script from the app directory, or set NATIVE_HOST_PATH. Development: gradlew.bat :desktopApp:prepareNativeHost"
}

$HostPath = (Resolve-Path $HostPath).Path
$AppData = if ($env:APPDATA) { $env:APPDATA } else { $HOME }
$ManifestDir = Join-Path $AppData "IntranetPasswordAutofill\native-messaging"
New-Item -ItemType Directory -Force -Path $ManifestDir | Out-Null

$ChromeManifest = Join-Path $ManifestDir "$HostName.chrome.json"
$FirefoxManifest = Join-Path $ManifestDir "$HostName.firefox.json"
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
Write-Host "Host launcher: $HostPath"
Write-Host "Start the desktop app so the host can reach the loopback pairing file."
