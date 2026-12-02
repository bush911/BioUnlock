param(
    [string]$Version = "1.1.3"
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RootDir   = Split-Path -Parent $ScriptDir
$OutputDir = Join-Path $RootDir "output"
$DllPath   = Join-Path $OutputDir "BioUnlockCP.dll"
$IcoPath   = Join-Path $RootDir "pc_app\assets\biounlock.ico"
$EntryPy   = Join-Path $RootDir "pc_app\main.py"

if (-not (Test-Path $DllPath)) {
    Write-Error "BioUnlockCP.dll not found at $DllPath. Please run .\build_cp.ps1 first."
    exit 1
}
if (-not (Test-Path $IcoPath)) {
    Write-Error "biounlock.ico not found at $IcoPath."
    exit 1
}

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $RootDir "pc_app\build") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $RootDir "pc_app\dist") | Out-Null

Write-Host "Building standalone BioUnlockPC.exe via PyInstaller..." -ForegroundColor Cyan
& python -m PyInstaller `
    --noconfirm `
    --clean `
    --onefile `
    --windowed `
    --name BioUnlockPC `
    --paths "$RootDir" `
    --icon "$IcoPath" `
    --add-data "$IcoPath;assets" `
    --hidden-import win32timezone `
    --distpath "$RootDir\pc_app\dist" `
    --workpath "$RootDir\pc_app\build" `
    --specpath "$RootDir\pc_app\build" `
    "$EntryPy"

if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

$BuiltExe = Join-Path $RootDir "pc_app\dist\BioUnlockPC.exe"
$DstExe   = Join-Path $OutputDir "BioUnlockPC.exe"
Copy-Item -Path $BuiltExe -Destination $DstExe -Force

$StageParent = Join-Path $OutputDir "release_pc_stage"
$PackageName = "BioUnlock-PC-v$Version-win64"
$StageDir    = Join-Path $StageParent $PackageName
if (Test-Path $StageParent) {
    Remove-Item -Path $StageParent -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $StageDir | Out-Null

Copy-Item -Path $DstExe -Destination (Join-Path $StageDir "BioUnlockPC.exe") -Force
Copy-Item -Path $DllPath -Destination (Join-Path $StageDir "BioUnlockCP.dll") -Force
Copy-Item -Path (Join-Path $ScriptDir "install_cp.ps1") -Destination (Join-Path $StageDir "install_cp.ps1") -Force
Copy-Item -Path (Join-Path $ScriptDir "uninstall_cp.ps1") -Destination (Join-Path $StageDir "uninstall_cp.ps1") -Force

$QuickStart = @"
BioUnlock PC v$Version (Windows 11 64-bit)
Project: https://github.com/bush911/BioUnlock
License: GNU GPL-3.0

[中文快速上手]
1. 解压整个文件夹到本地固定目录（不要直接在压缩包内双击运行）。
2. 双击运行 BioUnlockPC.exe，按界面提示：
   - 点击「安装锁屏插件(管理员)」注册同目录下的 BioUnlockCP.dll 并放行局域网防火墙端口；
   - 在 Windows「设置 > 账户 > 登录选项」中关闭「仅允许对此设备上的 Microsoft 账户使用 Windows Hello 登录」；
   - 保存您的微软账户 / Windows 登录密码（非 PIN，仅以本机 DPAPI 加密保存）。
3. 点击「生成 6 位配对码」，使用手机端 BioUnlock App 完成配对。
4. 建议初次测试确认稳定解锁后，再按需勾选「开机自动启动」；锁屏始终保留 Windows 原生 PIN 兜底。
5. 卸载：右键以管理员身份运行 uninstall_cp.ps1（或在 BioUnlockPC.exe 内点击卸载锁屏插件）即可移除。

[English Quick Start]
1. Extract this folder to a permanent directory (do not launch inside the ZIP preview).
2. Run BioUnlockPC.exe and follow the cards:
   - Click "安装锁屏插件(管理员)" (Install Lock Screen Plugin) to register BioUnlockCP.dll and configure firewall rules (TCP 47891 / UDP 47892);
   - In Windows Settings > Accounts > Sign-in options, turn OFF "For improved security, only allow Windows Hello sign-in for Microsoft accounts";
   - Save your Windows / Microsoft account password (not PIN), encrypted locally via Windows DPAPI.
3. Click "生成 6 位配对码" (Generate 6-digit pairing code) and pair from the BioUnlock Android app on the same Wi-Fi.
4. Keep autostart disabled until you confirm unlocking works; Windows Hello PIN always remains available as a fallback.
5. Uninstall: click Uninstall Plugin in the app or run uninstall_cp.ps1 as Administrator.
"@
Set-Content -Path (Join-Path $StageDir "README_QUICKSTART.txt") -Value $QuickStart -Encoding UTF8

$ZipPath = Join-Path $OutputDir "$PackageName.zip"
if (Test-Path $ZipPath) {
    Remove-Item -Path $ZipPath -Force
}
Compress-Archive -Path $StageDir -DestinationPath $ZipPath -Force
Remove-Item -Path $StageParent -Recurse -Force

Write-Host "[OK] Standalone EXE: $DstExe" -ForegroundColor Green
Write-Host "[OK] Release ZIP:    $ZipPath" -ForegroundColor Green
