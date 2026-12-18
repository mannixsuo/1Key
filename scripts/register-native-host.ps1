# Register Native Messaging for the current Windows user.
# Points browsers at IntranetPasswordAutofill.exe (same desktop app).
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
#   $env:NATIVE_HOST_PATH = "C:\path\to\IntranetPasswordAutofill.exe"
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
        (Join-Path $ScriptDir "IntranetPasswordAutofill.exe"),
        (Join-Path $ScriptDir "bin\IntranetPasswordAutofill.exe"),
        (Join-Path $ScriptDir "..\IntranetPasswordAutofill.exe"),
        (Join-Path $ScriptDir "..\..\IntranetPasswordAutofill.exe"),
        (Join-Path $env:LOCALAPPDATA "IntranetPasswordAutofill\IntranetPasswordAutofill.exe"),
        (Join-Path ${env:ProgramFiles} "IntranetPasswordAutofill\IntranetPasswordAutofill.exe"),
        # Gradle development trampoline (launches MainKt --native-messaging)
        (Join-Path $ScriptDir "..\desktopApp\build\native-host\intranetpass-nmh.bat")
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
    Write-Error "Desktop app executable is missing. Packaged install: run this script from the app directory, or set NATIVE_HOST_PATH to IntranetPasswordAutofill.exe. Development: gradlew.bat :desktopApp:prepareNativeHost"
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
Write-Host "Desktop app host: $HostPath"
Write-Host "Start only the desktop app (tray). Browsers briefly re-launch the same exe for Native Messaging."
