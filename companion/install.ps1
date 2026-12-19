$ErrorActionPreference = "Stop"

$dest = Join-Path $env:LOCALAPPDATA "sview-companion"
$exe = Join-Path $dest "sview-companion.exe"

Get-Process sview-companion -ErrorAction SilentlyContinue | Stop-Process -Force  # exe is locked while running
dotnet publish "$PSScriptRoot\sview-companion.csproj" -c Release -o $dest
if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed" }

Remove-Item (Join-Path ([Environment]::GetFolderPath("Startup")) "sview-companion.lnk") -ErrorAction SilentlyContinue

Start-Process $exe
Write-Host "Installed to $dest and started."
