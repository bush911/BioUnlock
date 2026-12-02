$ErrorActionPreference = "Stop"

$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
if (Test-Path $vswhere) {
    $existing = & $vswhere -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -latest -property installationPath
    if ($existing) {
        Write-Host "[OK] Found MSVC Build Tools at: $existing" -ForegroundColor Green
        exit 0
    }
}

Write-Host "Installing Visual Studio 2022 Build Tools (C++ x64 Desktop Workload)..." -ForegroundColor Cyan
Write-Host "A UAC prompt and Visual Studio Installer progress window may appear." -ForegroundColor Yellow

winget install --id Microsoft.VisualStudio.2022.BuildTools `
    --source winget `
    --accept-package-agreements `
    --accept-source-agreements `
    --override "--wait --passive --norestart --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"

if ($LASTEXITCODE -ne 0) {
    Write-Error "winget installation exited with code $LASTEXITCODE"
    exit $LASTEXITCODE
}

Write-Host "[OK] MSVC Build Tools installation completed. Now run .\build_cp.ps1" -ForegroundColor Green
