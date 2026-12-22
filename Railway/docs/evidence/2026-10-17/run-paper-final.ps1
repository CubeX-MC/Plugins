param(
    [string]$Tag = 'final',
    [int]$StartupTimeoutSeconds = 300,
    [int]$ProbeTimeoutMinutes = 25,
    [int]$ShutdownTimeoutMinutes = 15
)
$ErrorActionPreference = 'Stop'
$ts = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2'
$repo = 'C:\Users\Angus\Desktop\MC server\plugins'
$work = Join-Path $repo 'Railway\build\verification-2026-10-17'
$candidate = Join-Path $repo 'Railway\build\libs\railway-0.4.0.jar'
$probeJar = Join-Path $repo 'Railway\build\runtime-probe.jar'
$probeData = Join-Path $ts 'plugins\RailwayRuntimeProbe'
$serverJar = Join-Path $ts 'plugins\railway-0.4.0.jar'
$consoleLog = Join-Path $work "paper-$Tag-console.log"
$consoleErr = Join-Path $work "paper-$Tag-stderr.log"

if (-not (Test-Path $candidate)) { throw "candidate jar missing: $candidate" }
if (-not (Test-Path $probeJar)) { throw "probe jar missing: $probeJar" }
if (Get-NetTCPConnection -LocalPort 25565 -State Listen -ErrorAction SilentlyContinue) {
    throw 'port 25565 is already in use; refusing to start the Paper test server'
}

Write-Host "=== installing final candidate and probe into $ts ==="
Copy-Item -LiteralPath $candidate -Destination $serverJar -Force
Copy-Item -LiteralPath $probeJar -Destination (Join-Path $ts 'plugins\RailwayRuntimeProbe.jar') -Force
New-Item -ItemType Directory -Path $probeData -Force | Out-Null
foreach ($name in @('autorun-complete.txt', 'sections-done.txt', 'modes-done.txt')) {
    Remove-Item -LiteralPath (Join-Path $probeData $name) -ErrorAction SilentlyContinue
}
@('rwprobesections', 'rwprobemodes auto') | Set-Content -LiteralPath (Join-Path $probeData 'autorun.txt') -Encoding ascii
Write-Host ('installed railway sha: ' + (Get-FileHash -LiteralPath $serverJar -Algorithm SHA256).Hash)
Write-Host ('installed probe sha:   ' + (Get-FileHash -LiteralPath (Join-Path $ts 'plugins\RailwayRuntimeProbe.jar') -Algorithm SHA256).Hash)

$runStarted = Get-Date
$java = Join-Path $ts 'jdk-25.0.2\bin\java.exe'
$jvmArgs = @('-Xmx2048M', '-Xms512M', '--add-modules=jdk.incubator.vector', '-jar', 'paper-26.1.2-53.jar', '--nogui')
Write-Host '=== starting Paper 26.1.2 ==='
$server = Start-Process -FilePath $java -ArgumentList $jvmArgs -WorkingDirectory $ts `
    -RedirectStandardOutput $consoleLog -RedirectStandardError $consoleErr -PassThru
Write-Host ('paper pid=' + $server.Id)

$latest = Join-Path $ts 'logs\latest.log'
$deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
$started = $false
while ((Get-Date) -lt $deadline) {
    if ($server.HasExited) { throw ('Paper exited during startup, code=' + $server.ExitCode + '; see ' + $consoleLog) }
    if (Test-Path $latest) {
        $tail = Get-Content -LiteralPath $latest -Tail 400 -ErrorAction SilentlyContinue
        if ($tail -match 'Done \(') { $started = $true; break }
    }
    Start-Sleep -Seconds 3
}
if (-not $started) {
    if (-not $server.HasExited) { $server.Kill() }
    throw 'Paper did not finish startup in time'
}
Write-Host ('startup: ' + (Get-Content -LiteralPath $latest | Select-String -Pattern 'Done \(' | Select-Object -Last 1).Line)

$sectionsMarker = Join-Path $probeData 'sections-done.txt'
$deadline = (Get-Date).AddMinutes($ProbeTimeoutMinutes)
while ((Get-Date) -lt $deadline) {
    if ($server.HasExited) { break }
    if (Test-Path $sectionsMarker) { break }
    Start-Sleep -Seconds 2
}
if (Test-Path $sectionsMarker) {
    Write-Host ('sections-done: ' + (Get-Content -LiteralPath $sectionsMarker))
} else {
    Write-Host 'WARNING: sections-done marker not observed; starting protocol client anyway'
}

Write-Host '=== starting headless minecraft-protocol client ==='
$clientLog = Join-Path $work "paper-$Tag-client.log"
$clientErr = Join-Path $work "paper-$Tag-client-stderr.log"
$env:RW_PROBE_TIMEOUT_MS = '900000'
$clientScript = Join-Path $repo 'Railway\tools\runtime-probe\client.cjs'
$client = Start-Process -FilePath 'node' -ArgumentList ('"' + $clientScript + '"') `
    -WorkingDirectory (Join-Path $repo 'Railway\build\protocol-probe') `
    -RedirectStandardOutput $clientLog -RedirectStandardError $clientErr -PassThru
Write-Host ('node client pid=' + $client.Id)

$deadline = (Get-Date).AddMinutes($ShutdownTimeoutMinutes)
while (-not $server.HasExited -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 5 }
if (-not $server.HasExited) {
    Write-Host 'ERROR: server still running after shutdown timeout; killing (probe did not self-stop)'
    $server.Kill(); Start-Sleep -Seconds 3
}
$exitCode = $null
try { $exitCode = $server.ExitCode } catch { }
Write-Host ('paper exit code=' + $exitCode + ' ran=' + [math]::Round(((Get-Date) - $runStarted).TotalSeconds) + 's')
Start-Sleep -Seconds 2
if (-not $client.HasExited) { Stop-Process -Id $client.Id -Force }
Start-Sleep -Seconds 2

$runLog = Join-Path $work "paper-$Tag-latest.log"
Copy-Item -LiteralPath $latest -Destination $runLog -Force
Write-Host '=== collected probe artefacts ==='
foreach ($name in @('section-parallel-paper-26.1.2.csv', 'mode-reload-paper-26.1.2.csv',
                     'sections-done.txt', 'modes-done.txt', 'autorun-complete.txt')) {
    $file = Join-Path $probeData $name
    if (Test-Path $file) {
        Write-Host ('--- ' + $name + ' ---')
        Get-Content -LiteralPath $file
    } else {
        Write-Host ('MISSING ' + $name)
    }
}
Write-Host 'run-paper-final.ps1 finished'
