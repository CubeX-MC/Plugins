param(
    [string]$Tag = 'large-lowtps',
    [int]$TimeoutMinutes = 10,
    [int]$BusyWorkers = 2
)
$ErrorActionPreference = 'Stop'
$ts = 'C:\Users\Angus\Desktop\MC server\plugins\Railway\build\folia-validation'
$jdk = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2\jdk-25.0.2'
$repo = 'C:\Users\Angus\Desktop\MC server\plugins'
$work = Join-Path $repo 'Railway\build\verification-2026-10-17'

Remove-Item -Recurse -Force (Join-Path $ts 'validation') -ErrorAction SilentlyContinue
foreach ($dir in @('Railway', 'RailwayFoliaLifecycleProbe', 'RailwayFoliaEconomyProbe', 'Vault')) {
    Remove-Item -Recurse -Force (Join-Path $ts "plugins\$dir") -ErrorAction SilentlyContinue
}
Get-ChildItem (Join-Path $ts 'plugins') -File -Filter '*.jar' -ErrorAction SilentlyContinue | Remove-Item -Force
Copy-Item -LiteralPath (Join-Path $repo 'Railway\build\folia-lifecycle-candidate.jar') -Destination (Join-Path $ts 'plugins\railway-0.4.0-folia-probe.jar') -Force
Copy-Item -LiteralPath (Join-Path $repo 'Railway\build\folia-lifecycle-probe.jar') -Destination (Join-Path $ts 'plugins\RailwayFoliaLifecycleProbe.jar') -Force

$log = Join-Path $ts "logs\$Tag.log"
$err = Join-Path $ts "logs\$Tag-err.log"
$server = Start-Process -FilePath (Join-Path $jdk 'bin\java.exe') -ArgumentList @(
    '-Drwprobe.large=true', '-Drwprobe.lowtps=true', '-Xmx1536M', '-Xms512M',
    '-jar', 'folia-26.1.2-8.jar', '--nogui'
) -WorkingDirectory $ts -RedirectStandardOutput $log -RedirectStandardError $err -PassThru
Write-Host ('server pid=' + $server.Id)

$deadline = (Get-Date).AddMinutes(3)
while ((Get-Date) -lt $deadline) {
    if ($server.HasExited) { break }
    if ((Test-Path $log) -and (Select-String -Path $log -Pattern 'Done \(' -Quiet -ErrorAction SilentlyContinue)) { break }
    Start-Sleep -Seconds 3
}
Start-Sleep -Seconds 2

# Real hardware-level low TPS: pin the server to one CPU and saturate that CPU with busy loops.
$affinity = [IntPtr]1
try {
    $server.Refresh()
    $server.ProcessorAffinity = $affinity
    Write-Host 'server affinity pinned to CPU 0'
} catch {
    Write-Host ('server affinity failed: ' + $_)
}
$busy = @()
for ($i = 0; $i -lt $BusyWorkers; $i++) {
    $worker = Start-Process -FilePath 'powershell' -ArgumentList @(
        '-NoProfile', '-Command', 'while ($true) { $x = 1 }'
    ) -PassThru -WindowStyle Hidden
    try { $worker.ProcessorAffinity = $affinity } catch { }
    $busy += $worker
}
Write-Host ('busy workers=' + $busy.Count)

$deadline = (Get-Date).AddMinutes($TimeoutMinutes)
while (-not $server.HasExited -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 5 }
if (-not $server.HasExited) {
    Write-Host 'SERVER TIMEOUT; killing'
    $server.Kill()
    Start-Sleep -Seconds 3
}
foreach ($worker in $busy) { try { Stop-Process -Id $worker.Id -Force } catch { } }

New-Item -ItemType Directory -Force -Path $work | Out-Null
Copy-Item -LiteralPath (Join-Path $ts 'plugins\RailwayFoliaLifecycleProbe\folia-lifecycle.csv') -Destination (Join-Path $work "$Tag.csv") -Force -ErrorAction SilentlyContinue
Copy-Item -LiteralPath $log -Destination (Join-Path $work "$Tag-server.log") -Force
Write-Host '=== probe CSV ==='
Get-Content (Join-Path $work "$Tag.csv") -ErrorAction SilentlyContinue
