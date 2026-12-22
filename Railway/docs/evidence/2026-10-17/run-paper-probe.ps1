param(
    [string]$Tag = 'manual',
    [int]$StartupTimeoutSeconds = 300,
    [int]$ProbeTimeoutMinutes = 20,
    [int]$ShutdownTimeoutMinutes = 15
)
$ErrorActionPreference = 'Stop'
$ts = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2'
$repo = 'C:\Users\Angus\Desktop\MC server\plugins'
$work = Join-Path $repo 'Railway\build\verification-2026-10-17'
$frozenJar = Join-Path $work 'railway-0.4.0.jar'
$probeJar = Join-Path $repo 'Railway\build\runtime-probe.jar'
$probeData = Join-Path $ts 'plugins\RailwayRuntimeProbe'
$serverJar = Join-Path $ts 'plugins\railway-0.4.0.jar'
$consoleLog = Join-Path $work "server-console-$Tag.log"
$consoleErr = Join-Path $work "server-stderr-$Tag.log"

if (-not (Test-Path $frozenJar)) { throw "frozen candidate jar missing: $frozenJar" }
if (-not (Test-Path $probeJar)) { throw "probe jar missing: $probeJar" }
if (Get-NetTCPConnection -LocalPort 25565 -State Listen -ErrorAction SilentlyContinue) {
    throw 'port 25565 is already in use; refusing to start the Paper test server'
}

Write-Host "=== installing frozen candidate and probe into $ts ==="
Copy-Item -LiteralPath $frozenJar -Destination $serverJar -Force
Copy-Item -LiteralPath $probeJar -Destination (Join-Path $ts 'plugins\RailwayRuntimeProbe.jar') -Force
New-Item -ItemType Directory -Path $probeData -Force | Out-Null
Remove-Item -LiteralPath (Join-Path $probeData 'autorun-complete.txt') -ErrorAction SilentlyContinue
Remove-Item -LiteralPath (Join-Path $probeData 'sections-done.txt') -ErrorAction SilentlyContinue
Remove-Item -LiteralPath (Join-Path $probeData 'modes-done.txt') -ErrorAction SilentlyContinue
@('rwprobesections', 'rwprobemodes auto') |
    ForEach-Object { $_ } |
    Set-Content -LiteralPath (Join-Path $probeData 'autorun.txt') -Encoding ascii
Write-Host 'autorun.txt:'
Get-Content (Join-Path $probeData 'autorun.txt')
Write-Host ('installed railway shas: ' + (Get-FileHash -LiteralPath $serverJar -Algorithm SHA256).Hash)
Write-Host ('installed probe shas:   ' + (Get-FileHash -LiteralPath (Join-Path $ts 'plugins\RailwayRuntimeProbe.jar') -Algorithm SHA256).Hash)

# Keep a copy of the previous latest.log for reference, then start a fresh run.
$runStarted = Get-Date
$java = Join-Path $ts 'jdk-25.0.2\bin\java.exe'
$args = @('-Xmx2048M', '-Xms512M', '--add-modules=jdk.incubator.vector', '-jar', 'paper-26.1.2-53.jar', '--nogui')
Write-Host '=== starting Paper 26.1.2 ==='
$server = Start-Process -FilePath $java -ArgumentList $args -WorkingDirectory $ts `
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
$startupLine = (Get-Content -LiteralPath $latest | Select-String -Pattern 'Done \(' | Select-Object -Last 1).Line
Write-Host ('startup: ' + $startupLine)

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
    Write-Host 'WARNING: sections-done marker not observed; starting protocol client anyway for the mode probe'
}

Write-Host '=== starting headless minecraft-protocol client ==='
$clientLog = Join-Path $work "client-console-$Tag.log"
$clientErr = Join-Path $work "client-stderr-$Tag.log"
$env:RW_PROBE_TIMEOUT_MS = '600000'
$clientScript = Join-Path $repo 'Railway\tools\runtime-probe\client.cjs'
$client = Start-Process -FilePath 'node' -ArgumentList ('"' + $clientScript + '"') `
    -WorkingDirectory (Join-Path $repo 'Railway\build\protocol-probe') `
    -RedirectStandardOutput $clientLog -RedirectStandardError $clientErr -PassThru
Write-Host ('node client pid=' + $client.Id)
Start-Sleep -Seconds 5
$identity = Join-Path $repo 'Railway\build\protocol-probe\identity.txt'
if (Test-Path $identity) { Write-Host ('client identity: ' + ((Get-Content -LiteralPath $identity) -join '')) }

Write-Host '=== waiting for the server to stop normally ==='
$deadline = (Get-Date).AddMinutes($ShutdownTimeoutMinutes)
while (-not $server.HasExited -and (Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 5
}
if (-not $server.HasExited) {
    Write-Host 'ERROR: server still running after shutdown timeout; killing it (probe did not self-stop)'
    $server.Kill()
    Start-Sleep -Seconds 3
}
$exitCode = $null
try { $exitCode = $server.ExitCode } catch { }
Write-Host ('paper exit code=' + $exitCode + ' ran=' + [math]::Round(((Get-Date) - $runStarted).TotalSeconds) + 's')

Start-Sleep -Seconds 2
if (-not $client.HasExited) { Stop-Process -Id $client.Id -Force }
Start-Sleep -Seconds 2

# Sync the completed server log even if stdout redirection missed plugin lines.
$runLog = Join-Path $work "server-latest-$Tag.log"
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
Write-Host 'run-paper-probe.ps1 finished'
