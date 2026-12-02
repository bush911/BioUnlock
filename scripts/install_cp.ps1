$ErrorActionPreference = "Stop"

$principal = New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())
if (-not $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Start-Process -FilePath "powershell.exe" `
        -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$PSCommandPath`"" `
        -Verb RunAs -Wait
    exit $LASTEXITCODE
}

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RootDir   = Split-Path -Parent $ScriptDir
$LocalDll  = Join-Path $ScriptDir "BioUnlockCP.dll"
$OutputDll = Join-Path $RootDir "output\BioUnlockCP.dll"
$SrcDll    = if (Test-Path $LocalDll) { $LocalDll } else { $OutputDll }
$DstDll    = Join-Path $env:SystemRoot "System32\BioUnlockCP.dll"
$Clsid     = "{7A8E4B21-9C3D-4F18-B6A2-5D9E1C7F4023}"

if (-not (Test-Path $SrcDll)) {
    Write-Error "BioUnlockCP.dll not found next to script ($LocalDll) or at $OutputDll. Please run .\build_cp.ps1 first."
    exit 1
}

Write-Host "Copying BioUnlockCP.dll to System32..." -ForegroundColor Cyan
Copy-Item -Path $SrcDll -Destination $DstDll -Force

Write-Host "Registering COM CLSID & Windows Credential Provider..." -ForegroundColor Cyan
$clsidKey  = "HKLM:\SOFTWARE\Classes\CLSID\$Clsid"
$inprocKey = "$clsidKey\InprocServer32"
$cpKey     = "HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Authentication\Credential Providers\$Clsid"

New-Item -Path $clsidKey -Force | Out-Null
Set-Item -Path $clsidKey -Value "BioUnlock Credential Provider"

New-Item -Path $inprocKey -Force | Out-Null
Set-Item -Path $inprocKey -Value "BioUnlockCP.dll"
New-ItemProperty -Path $inprocKey -Name "ThreadingModel" -Value "Apartment" -PropertyType String -Force | Out-Null

New-Item -Path $cpKey -Force | Out-Null
Set-Item -Path $cpKey -Value "BioUnlock Credential Provider"

Write-Host "Configuring Windows Firewall rules (Private & Domain profiles)..." -ForegroundColor Cyan
Remove-NetFirewallRule -DisplayName "BioUnlock LAN HTTP" -ErrorAction SilentlyContinue
Remove-NetFirewallRule -DisplayName "BioUnlock LAN Discovery" -ErrorAction SilentlyContinue

New-NetFirewallRule -DisplayName "BioUnlock LAN HTTP" `
    -Direction Inbound -Protocol TCP -LocalPort 47891 `
    -Profile Private,Domain -Action Allow | Out-Null

New-NetFirewallRule -DisplayName "BioUnlock LAN Discovery" `
    -Direction Inbound -Protocol UDP -LocalPort 47892 `
    -Profile Private,Domain -Action Allow | Out-Null

Write-Host "[OK] BioUnlock Credential Provider installed and firewall configured." -ForegroundColor Green
