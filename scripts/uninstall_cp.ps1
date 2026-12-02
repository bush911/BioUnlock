$ErrorActionPreference = "Stop"

$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Start-Process -FilePath "powershell.exe" `
        -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$PSCommandPath`"" `
        -Verb RunAs -Wait
    exit $LASTEXITCODE
}

$Clsid  = "{7A8E4B21-9C3D-4F18-B6A2-5D9E1C7F4023}"
$DstDll = Join-Path $env:SystemRoot "System32\BioUnlockCP.dll"

$cpKey    = "HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\$Clsid"
$clsidKey = "HKLM:\SOFTWARE\Classes\CLSID\$Clsid"

if (Test-Path $cpKey) {
    Remove-Item -Path $cpKey -Recurse -Force
    Write-Host "Removed Credential Provider registry key." -ForegroundColor Cyan
}
if (Test-Path $clsidKey) {
    Remove-Item -Path $clsidKey -Recurse -Force
    Write-Host "Removed CLSID registry key." -ForegroundColor Cyan
}

Remove-NetFirewallRule -DisplayName "BioUnlock LAN HTTP" -ErrorAction SilentlyContinue
Remove-NetFirewallRule -DisplayName "BioUnlock LAN Discovery" -ErrorAction SilentlyContinue

if (Test-Path $DstDll) {
    try {
        Remove-Item -Path $DstDll -Force
        Write-Host "Deleted $DstDll" -ForegroundColor Cyan
    }
    catch {
        Write-Warning "BioUnlockCP.dll is currently loaded by LogonUI; registry has been removed so it will no longer load, and you may delete $DstDll after reboot."
    }
}

Write-Host "[OK] BioUnlock Credential Provider uninstalled." -ForegroundColor Green
