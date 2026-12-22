param(
    [string]$Tag = 'player',
    [int]$ServerTimeoutMinutes = 8,
    [string[]]$ExtraArgs = @(),
    [switch]$Portal,
    [int]$Cars = 2,
    [switch]$Bank
)
$ErrorActionPreference = 'Stop'
$ts = 'C:\Users\Angus\Desktop\MC server\plugins\Railway\build\folia-validation'
$jdk = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2\jdk-25.0.2'
$paper = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2'
$repo = 'C:\Users\Angus\Desktop\MC server\plugins'
$work = Join-Path $repo 'Railway\build\verification-2026-10-17'

# Fresh isolated world/plugin data.
Remove-Item -Recurse -Force (Join-Path $ts 'validation') -ErrorAction SilentlyContinue
foreach ($dir in @('Railway', 'RailwayFoliaLifecycleProbe', 'RailwayFoliaEconomyProbe', 'Vault')) {
    Remove-Item -Recurse -Force (Join-Path $ts "plugins\$dir") -ErrorAction SilentlyContinue
}
Get-ChildItem (Join-Path $ts 'plugins') -File -Filter '*.jar' -ErrorAction SilentlyContinue | Remove-Item -Force
Copy-Item -LiteralPath (Join-Path $repo 'Railway\build\folia-lifecycle-candidate.jar') -Destination (Join-Path $ts 'plugins\railway-0.4.0-folia-probe.jar') -Force
Copy-Item -LiteralPath (Join-Path $repo 'Railway\build\folia-lifecycle-probe.jar') -Destination (Join-Path $ts 'plugins\RailwayFoliaLifecycleProbe.jar') -Force
Copy-Item -LiteralPath (Join-Path $repo 'Railway\build\folia-economy-probe.jar') -Destination (Join-Path $ts 'plugins\RailwayFoliaEconomyProbe.jar') -Force
Copy-Item -LiteralPath (Join-Path $paper 'plugins\Vault_cmi.jar') -Destination (Join-Path $ts 'plugins\Vault_cmi.jar') -Force

$log = Join-Path $ts "logs\$Tag.log"
$err = Join-Path $ts "logs\$Tag-err.log"
$probeArgs = @('-Drwprobe.player=true') + $ExtraArgs
if ($Bank) { $probeArgs += '-Drwprobe.realeconomy=true'; $probeArgs += '-Drwprobe.bank=true' }
if ($OneWay) { $probeArgs += '-Drwprobe.oneway=true' }
if ($Portal) { $probeArgs += '-Drwprobe.portal=true' }
if ($Cars -ne 2) { $probeArgs += ('-Drwprobe.cars=' + $Cars) }
$serverArgs = $probeArgs + @(
    '-Xmx1024M', '-Xms512M', '-jar', 'folia-26.1.2-8.jar', '--nogui'
)
$server = Start-Process -FilePath (Join-Path $jdk 'bin\java.exe') -ArgumentList $serverArgs -WorkingDirectory $ts -RedirectStandardOutput $log -RedirectStandardError $err -PassThru
Write-Host ('server pid=' + $server.Id)

# Wait for the server to be up, then connect the protocol client.
$deadline = (Get-Date).AddMinutes(3)
while ((Get-Date) -lt $deadline) {
    if ($server.HasExited) { break }
    if ((Test-Path $log) -and (Select-String -Path $log -Pattern 'Done \(' -Quiet -ErrorAction SilentlyContinue)) { break }
    Start-Sleep -Seconds 3
}
Start-Sleep -Seconds 2
$clientLog = Join-Path $ts "logs\$Tag-client.log"
$clientErr = Join-Path $ts "logs\$Tag-client-err.log"
$clientScript = Join-Path $repo 'Railway\tools\folia-player-probe\client.cjs'
$env:RW_PROBE_TIMEOUT_MS = '480000'
$client = Start-Process -FilePath 'node' -ArgumentList ('"' + $clientScript + '"') `
    -WorkingDirectory (Join-Path $repo 'Railway\build\protocol-probe') `
    -RedirectStandardOutput $clientLog -RedirectStandardError $clientErr -PassThru
Write-Host ('client pid=' + $client.Id)

$deadline = (Get-Date).AddMinutes($ServerTimeoutMinutes)
while (-not $server.HasExited -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 5 }
if (-not $server.HasExited) {
    Write-Host 'SERVER TIMEOUT; killing'
    $server.Kill()
    Start-Sleep -Seconds 3
}
$exitCode = $null
try { $exitCode = $server.ExitCode } catch { }
Write-Host ('server exit code=' + $exitCode)
if (-not $client.HasExited) { Stop-Process -Id $client.Id -Force }

New-Item -ItemType Directory -Force -Path $work | Out-Null
Copy-Item -LiteralPath (Join-Path $ts 'plugins\RailwayFoliaLifecycleProbe\folia-lifecycle.csv') -Destination (Join-Path $work "$Tag.csv") -Force -ErrorAction SilentlyContinue
Copy-Item -LiteralPath $log -Destination (Join-Path $work "$Tag-server.log") -Force
Copy-Item -LiteralPath $clientLog -Destination (Join-Path $work "$Tag-client-wrapper.log") -Force -ErrorAction SilentlyContinue
Write-Host '=== probe CSV ==='
Get-Content (Join-Path $work "$Tag.csv") -ErrorAction SilentlyContinue
Write-Host '=== protocol client ==='
Get-Content $clientLog -ErrorAction SilentlyContinue
