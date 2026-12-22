param(
    [string]$BackupTag = '20261017-rwr07-rwr05',
    [string]$FrozenJar
)
$ErrorActionPreference = 'Stop'
$ts = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2'
$repo = 'C:\Users\Angus\Desktop\MC server\plugins'
$backup = Join-Path $ts "railway-validation-backups\$BackupTag"
if (-not $FrozenJar) { $FrozenJar = Join-Path $repo 'Railway\build\verification-2026-10-17\railway-0.4.0.jar' }
if (-not (Test-Path $backup)) { throw "backup not found: $backup" }
if (-not (Test-Path $FrozenJar)) { throw "frozen candidate jar not found: $FrozenJar" }

if (Get-NetTCPConnection -LocalPort 25565 -State Listen -ErrorAction SilentlyContinue) {
    throw 'refusing to restore while the Paper test server is running'
}

Write-Host '=== removing probe jar and restoring probe/Railway data from backup ==='
Remove-Item -LiteralPath (Join-Path $ts 'plugins\RailwayRuntimeProbe.jar') -ErrorAction SilentlyContinue
Remove-Item -LiteralPath (Join-Path $ts 'plugins\RailwayRuntimeProbe') -Recurse -Force -ErrorAction SilentlyContinue
Copy-Item -LiteralPath (Join-Path $backup 'RailwayRuntimeProbe') -Destination (Join-Path $ts 'plugins\RailwayRuntimeProbe') -Recurse -Force
Remove-Item -LiteralPath (Join-Path $ts 'plugins\Railway') -Recurse -Force
Copy-Item -LiteralPath (Join-Path $backup 'Railway') -Destination (Join-Path $ts 'plugins\Railway') -Recurse -Force
# Keep the candidate packet installed but ensure no stale copy of the previous jar remains.
Copy-Item -LiteralPath $FrozenJar -Destination (Join-Path $ts 'plugins\railway-0.4.0.jar') -Force
$strayJars = Get-ChildItem (Join-Path $ts 'plugins') -Filter 'railway-*.jar' | Where-Object { $_.Name -ne 'railway-0.4.0.jar' }
foreach ($jar in $strayJars) { throw ('unexpected extra Railway jar: ' + $jar.FullName) }

Write-Host '=== restored hashes ==='
foreach ($file in @('plugins\railway-0.4.0.jar', 'plugins\Railway\config.yml', 'plugins\Railway\lines.yml',
                    'plugins\Railway\stops.yml')) {
    $path = Join-Path $ts $file
    Write-Host ('{0} {1}' -f $file, (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash)
}
Write-Host '=== backup hashes (expected) ==='
foreach ($file in @('railway-0.4.0.jar', 'Railway\config.yml', 'Railway\lines.yml', 'Railway\stops.yml')) {
    $path = Join-Path $backup $file
    Write-Host ('{0} {1}' -f $file, (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash)
}
Write-Host ('probe jar present: ' + (Test-Path (Join-Path $ts 'plugins\RailwayRuntimeProbe.jar')))
Write-Host ('port 25565 listening: ' + [bool](Get-NetTCPConnection -LocalPort 25565 -State Listen -ErrorAction SilentlyContinue))
