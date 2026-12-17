# Compiles the plain-Java Model code and runs the JUnit tests with Ant (JDK 7/8, jars in .\lib, see docs/BRING-UP.md).
# Integration tests are SKIPPED unless -Config points at a pins.properties AND env PINS_DEMO_PASSWORD is set.
param([string]$Config = "")
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
  if (-not (Get-Command ant -ErrorAction SilentlyContinue)) { Write-Error "ant not found on PATH"; exit 2 }
  if (-not (Get-Command javac -ErrorAction SilentlyContinue)) { Write-Error "javac (JDK 7/8) not found on PATH"; exit 2 }
  if ($Config -ne "") { ant "-Dpins.config=$Config" test } else { ant test }
  exit $LASTEXITCODE
} finally { Pop-Location }
