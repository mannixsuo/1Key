# Remove current-user Native Messaging registry keys written by register-native-host.ps1.
$ErrorActionPreference = "Stop"
$HostName = "com.mmsuo.intranetpass"

function Remove-NativeHostKey([string]$KeyPath) {
    if (Test-Path $KeyPath) {
        Remove-Item -Path $KeyPath -Recurse -Force
        Write-Host "Removed $KeyPath"
    }
}

Remove-NativeHostKey "HKCU:\Software\Google\Chrome\NativeMessagingHosts\$HostName"
Remove-NativeHostKey "HKCU:\Software\Microsoft\Edge\NativeMessagingHosts\$HostName"
Remove-NativeHostKey "HKCU:\Software\Chromium\NativeMessagingHosts\$HostName"
Remove-NativeHostKey "HKCU:\Software\Mozilla\NativeMessagingHosts\$HostName"
