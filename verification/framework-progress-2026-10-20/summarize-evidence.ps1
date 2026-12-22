param([string] $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path)
$ErrorActionPreference = 'Stop'
$projects = @('BookLite','FAWEReplacer','MountLicense','Contract','EcoBalancer','RuleGems','Metro','Railway',
    'Clarity','Reputations','Regions','StateCharge','CubeXLib','buildSrc') +
    @(Get-ChildItem -LiteralPath (Join-Path $RepoRoot 'modules') -Directory | ForEach-Object { 'modules/' + $_.Name })
$testSummary = foreach ($project in $projects) {
    $results = Join-Path (Join-Path $RepoRoot $project) 'build/test-results/test'
    if (-not (Test-Path -LiteralPath $results)) { continue }
    $suites = @(Get-ChildItem -LiteralPath $results -Filter 'TEST-*.xml')
    $tests = 0; $failures = 0; $errors = 0; $skipped = 0
    foreach ($suiteFile in $suites) {
        [xml]$suite = Get-Content -LiteralPath $suiteFile.FullName
        $tests += [int]$suite.testsuite.tests
        $failures += [int]$suite.testsuite.failures
        $errors += [int]$suite.testsuite.errors
        $skipped += [int]$suite.testsuite.skipped
    }
    [pscustomobject]@{ Project=$project; Classes=$suites.Count; Tests=$tests; Failures=$failures; Errors=$errors; Skipped=$skipped }
}
$testSummary | Export-Csv -NoTypeInformation -LiteralPath (Join-Path $PSScriptRoot 'test-summary.csv')

foreach ($folder in @('smoke','smoke-final')) {
    $logs = Join-Path $PSScriptRoot $folder
    foreach ($probeLog in Get-ChildItem -LiteralPath $logs -Filter '*-probe.log') {
        Copy-Item -LiteralPath $probeLog.FullName -Destination (Join-Path $logs ($probeLog.BaseName + '.txt')) -Force
    }
}

$finalLogs = Join-Path $PSScriptRoot 'smoke-final'
$isolatedRoot = Get-Content -LiteralPath (Join-Path $finalLogs 'work-root.txt') -Raw
$archiveChecks = foreach ($run in @('run-a','run-b')) {
    $ecoLogs = Join-Path $isolatedRoot "servers\$run\plugins\EcoBalancer\logs"
    $markers = @(foreach ($archive in Get-ChildItem -LiteralPath $ecoLogs -Filter '*.gz') {
        $source = [System.IO.File]::OpenRead($archive.FullName)
        try {
            $gzip = New-Object System.IO.Compression.GZipStream($source, [System.IO.Compression.CompressionMode]::Decompress)
            try {
                $reader = New-Object System.IO.StreamReader($gzip)
                try { $content = $reader.ReadToEnd() } finally { $reader.Dispose() }
            } finally { $gzip.Dispose() }
        } finally { $source.Dispose() }
        if ($content.Contains('CubeXFrameworkProbe lifecycle marker')) { $archive.Name }
    })
    $errors = @(Get-Content -LiteralPath (Join-Path $finalLogs "$run-errors.log") | Where-Object { $_.Trim() })
    $row = [pscustomobject]@{
        Run=$run
        MarkerArchiveCount=$markers.Count
        Archives=($markers -join ',')
        LatestLogExists=(Test-Path -LiteralPath (Join-Path $ecoLogs 'latest.log'))
        LockExists=(Test-Path -LiteralPath (Join-Path $ecoLogs 'latest.log.lck'))
        ErrorLines=$errors.Count
    }
    if ($row.MarkerArchiveCount -ne 1 -or $row.LatestLogExists -or $row.LockExists -or $row.ErrorLines -ne 0) {
        throw "Final archive/lifecycle check failed: $($row | ConvertTo-Json -Compress)"
    }
    $row
}
$archiveChecks | Export-Csv -NoTypeInformation -LiteralPath (Join-Path $PSScriptRoot 'file-logger-archive-checks.csv')
$testSummary | Format-Table -AutoSize
$archiveChecks | Format-Table -AutoSize
Write-Output ('Total tests: ' + ($testSummary | Measure-Object -Property Tests -Sum).Sum)
