# Reproducible line count.  Usage: powershell -File scripts\count-loc.ps1 [-Inventory]
# "Code" = nonblank lines that are not comment-only: Java // and /* */ blocks, SQL --, PowerShell #, XML <!-- --> blocks.
# Physical = every line. Categories are reported separately and never summed across kinds of file.
param([switch]$Inventory)
$root = Split-Path $PSScriptRoot -Parent
function Get-LineCount($files, [string]$style) {
  $phys = 0; $code = 0
  foreach ($f in $files) {
    $inBlock = $false
    foreach ($l in Get-Content -LiteralPath $f.FullName) {
      $phys++; $t = $l.Trim(); if ($t -eq '') { continue }
      if ($style -eq 'java') {
        if ($inBlock) { if ($t.Contains('*/')) { $inBlock = $false }; continue }
        if ($t.StartsWith('//')) { continue }
        if ($t.StartsWith('/*')) { if (-not $t.Contains('*/')) { $inBlock = $true }; continue }
      } elseif ($style -eq 'sql') { if ($t.StartsWith('--')) { continue } }
      elseif ($style -eq 'ps') { if ($t.StartsWith('#')) { continue } }
      elseif ($style -eq 'xml') {
        if ($inBlock) { if ($t.Contains('-->')) { $inBlock = $false }; continue }
        if ($t.StartsWith('<!--')) { if (-not $t.Contains('-->')) { $inBlock = $true }; continue }
      }
      $code++
    }
  }
  [pscustomobject]@{ Files = @($files).Count; Physical = $phys; Code = $code }
}
function Pick($paths, $filter) { foreach ($p in $paths) { if (Test-Path $p) { Get-ChildItem $p -Recurse -File -Include $filter } } }
$mSrc = Join-Path $root 'Model\src'; $vSrc = Join-Path $root 'ViewController\src'
$allMain = @(Get-ChildItem $mSrc, $vSrc -Recurse -File -Filter *.java)
$bc   = @($allMain | Where-Object { $_.FullName -like '*\com\example\pins\model\*' })
$ctrl = @($allMain | Where-Object { $_.FullName -like "$vSrc*" })
$core = @($allMain | Where-Object { $bc -notcontains $_ -and $ctrl -notcontains $_ })
$tests = @(Get-ChildItem (Join-Path $root 'Model\test') -Recurse -File -Filter *.java)
$sql  = @(Get-ChildItem (Join-Path $root 'db') -File -Filter *.sql)
$bcXml = @(Get-ChildItem (Join-Path $root 'Model') -Recurse -File -Include *.xml,*.xcfg,*.jpx,*.jpr | Where-Object { $_.FullName -notlike '*\src\*\*.java' })
$vcXml = @(Get-ChildItem (Join-Path $root 'ViewController') -Recurse -File -Include *.xml,*.cpx,*.jpr | Where-Object { $_.FullName -notlike '*\src\*.java' })
$ui   = @(Get-ChildItem (Join-Path $root 'ViewController\public_html') -Recurse -File -Include *.jspx,*.jsff)
$scr  = @(Get-ChildItem (Join-Path $root 'scripts'), (Join-Path $root 'tools') -Recurse -File -Include *.ps1,*.py)
"Measured $(Get-Date -Format 'yyyy-MM-dd HH:mm') - Code = nonblank, non-comment-only lines"
$rows = @(
  @('Java: rules+svc+am+tools (core)', (Get-LineCount $core 'java')),
  @('Java: ADF BC implementation classes', (Get-LineCount $bc 'java')),
  @('Java: ViewController beans/servlets', (Get-LineCount $ctrl 'java')),
  @('Java: JUnit tests', (Get-LineCount $tests 'java')),
  @('SQL (db/)', (Get-LineCount $sql 'sql')),
  @('XML: Model (VOs, AM, jpx, xcfg, jpr)', (Get-LineCount $bcXml 'xml')),
  @('XML: ViewController (cpx, page defs, flows, config)', (Get-LineCount $vcXml 'xml')),
  @('JSPX/JSFF pages', (Get-LineCount $ui 'xml')),
  @('Scripts and QA tools (PowerShell, Python)', (Get-LineCount $scr 'ps')))
foreach ($r in $rows) { "{0,-54} files={1,3} physical={2,5} code={3,5}" -f $r[0], $r[1].Files, $r[1].Physical, $r[1].Code }
$javaApp = $core.Count + $bc.Count + $ctrl.Count
"Java application files: $javaApp (tests: $($tests.Count))"
if ($Inventory) {
  Get-ChildItem $root -Recurse -File | Where-Object { $_.FullName -notmatch '\\(build|lib)\\' -and $_.Extension -ne '.zip' } |
    ForEach-Object { $_.FullName.Substring($root.Length + 1).Replace('\', '/') } | Sort-Object
}
