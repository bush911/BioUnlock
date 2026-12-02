$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RootDir   = Split-Path -Parent $ScriptDir
$CpDir     = Join-Path $RootDir "cred_provider"
$OutDir    = Join-Path $RootDir "output"
$TmpDir    = Join-Path $CpDir "build_tmp"
$OutDll    = Join-Path $OutDir "BioUnlockCP.dll"

$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
$vcRoot = $null
if (Test-Path $vswhere) {
    $vcRoot = & $vswhere -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -latest -property installationPath
}
if (-not $vcRoot) {
    Write-Error "MSVC C++ x64 Build Tools not found. Please run .\install_msvc.ps1 first."
    exit 1
}

$vcvars = Join-Path $vcRoot "VC\Auxiliary\Build\vcvars64.bat"
if (-not (Test-Path $vcvars)) {
    Write-Error "vcvars64.bat not found at: $vcvars"
    exit 1
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
New-Item -ItemType Directory -Force -Path $TmpDir | Out-Null

$cppFiles = Get-ChildItem -Path $CpDir -Filter "*.cpp" | ForEach-Object { "`"$($_.FullName)`"" }
$defFile  = "`"$(Join-Path $CpDir 'BioUnlockCP.def')`""
$cppArgs  = $cppFiles -join " "

$libs = "shlwapi.lib credui.lib secur32.lib crypt32.lib ole32.lib oleaut32.lib advapi32.lib gdi32.lib user32.lib propsys.lib uuid.lib"
$cmdLine = "call `"$vcvars`" && cl.exe /nologo /LD /MT /O2 /EHsc /W4 /std:c++17 /DUNICODE /D_UNICODE /Fo:`"$TmpDir\\`" /Fe:`"$OutDll`" $cppArgs $defFile /link /MACHINE:X64 $libs && dumpbin /EXPORTS `"$OutDll`""

Write-Host "Building BioUnlockCP.dll (x64)..." -ForegroundColor Cyan
$proc = Start-Process -FilePath "cmd.exe" -ArgumentList "/c", $cmdLine -NoNewWindow -Wait -PassThru
if ($proc.ExitCode -ne 0) {
    Write-Error "Build failed with exit code $($proc.ExitCode)."
    exit $proc.ExitCode
}

if (-not (Test-Path $OutDll)) {
    Write-Error "Expected DLL not found at $OutDll"
    exit 1
}

Write-Host "[OK] Built successfully: $OutDll" -ForegroundColor Green
