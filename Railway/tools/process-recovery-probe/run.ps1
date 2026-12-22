param(
    [Parameter(Mandatory = $true)][string]$Jdk,
    [Parameter(Mandatory = $true)][string]$ApiJar,
    [Parameter(Mandatory = $true)][string]$Libraries
)
$ErrorActionPreference = 'Stop'
$railwayRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$runRoot = Join-Path $railwayRoot ('build\process-recovery-' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $runRoot 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$candidate = Join-Path $railwayRoot 'build\libs\railway-0.4.0.jar'
$classpath = (@($classes, $candidate, $ApiJar) + (Get-ChildItem -LiteralPath $Libraries -Filter '*.jar' -Recurse | ForEach-Object FullName)) -join ';'
& (Join-Path $Jdk 'bin\javac.exe') --release 17 -proc:none -encoding UTF-8 -cp $classpath -d $classes (Join-Path $PSScriptRoot 'ProcessRecoveryProbe.java')
if ($LASTEXITCODE -ne 0) { throw 'Process recovery compilation failed' }
$rows = [System.Collections.Generic.List[string]]::new()
$rows.Add('stage,crash-exit-code,retained-debt,unresolved-payer,repeated-recoveries,result')
foreach ($stage in @('BEFORE_INTENT', 'WITHDRAW_PENDING', 'WITHDRAWN', 'DEPOSIT_PENDING', 'PAID', 'DESTROYED', 'SYSTEM_ROUTING_FAILED', 'REFUND_PENDING', 'REVIEW_REQUIRED', 'DECLINED', 'REFUNDED')) {
    $caseDirectory = Join-Path $runRoot $stage
    & (Join-Path $Jdk 'bin\java.exe') -cp $classpath org.cubexmc.railwayprobe.ProcessRecoveryProbe crash $caseDirectory $stage
    if ($LASTEXITCODE -ne 73) { throw "Crash fixture $stage did not reach the required halt boundary" }
    $recovered = & (Join-Path $Jdk 'bin\java.exe') -cp $classpath org.cubexmc.railwayprobe.ProcessRecoveryProbe recover $caseDirectory $stage
    if ($LASTEXITCODE -ne 0) { throw "Recovery failed: $stage" }
    $rows.Add([string]$recovered)
}
$rows.Add('acceptance-failures,0,0,false,0,PASS')
[IO.File]::WriteAllLines((Join-Path $runRoot 'process-recovery.csv'), $rows, [Text.UTF8Encoding]::new($false))
Write-Output "Results: $runRoot"
Get-FileHash -LiteralPath $candidate -Algorithm SHA256
