# Packages the Windows build: Orbit.exe (the window), the installer and a portable zip.
# Run from the repository root after `cargo build --release --locked -p orbitd -p orbitctl` in desktop\.
param([string]$Version = "0.1.0")
$ErrorActionPreference = "Stop"
$root = Resolve-Path (Join-Path $PSScriptRoot "..")
Set-Location $root

python scripts\set_version.py $Version
if ($LASTEXITCODE -ne 0) { throw "could not set the version" }
python scripts\make-icon.py packaging\windows\orbit.ico
if ($LASTEXITCODE -ne 0) { throw "could not draw the icon" }

pyinstaller --noconsole --onefile --name Orbit --icon packaging\windows\orbit.ico --distpath dist-win\Orbit desktop\windows\orbit-win.py
if ($LASTEXITCODE -ne 0) { throw "PyInstaller failed" }
Copy-Item desktop\target\release\orbitd.exe dist-win\Orbit\
Copy-Item desktop\target\release\orbitctl.exe dist-win\Orbit\

$iscc = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
if (-not (Test-Path $iscc)) { choco install innosetup -y --no-progress }
& $iscc "/DAppVersion=$Version" packaging\windows\orbit.iss
if ($LASTEXITCODE -ne 0) { throw "Inno Setup failed" }

Compress-Archive -Path dist-win\Orbit -DestinationPath dist-win\Orbit-windows-x64.zip -Force
Get-ChildItem dist-win | Format-Table Name, Length
