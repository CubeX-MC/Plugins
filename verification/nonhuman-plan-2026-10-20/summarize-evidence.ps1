param([string] $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$encoding = New-Object System.Text.UTF8Encoding($false)

$projects = @('BookLite','FAWEReplacer','MountLicense','Contract','EcoBalancer','RuleGems','Metro','Railway',
    'Clarity','Reputations','Regions','StateCharge','CubeXLib','buildSrc') +
    @(Get-ChildItem -LiteralPath (Join-Path $RepoRoot 'modules') -Directory | ForEach-Object { 'modules/' + $_.Name })
$tests = foreach ($project in $projects) {
    $folder = Join-Path (Join-Path $RepoRoot $project) 'build/test-results/test'
    if (-not (Test-Path -LiteralPath $folder)) { continue }
    $files = @(Get-ChildItem -LiteralPath $folder -Filter 'TEST-*.xml')
    $count = 0; $failures = 0; $errors = 0; $skipped = 0
    foreach ($file in $files) {
        [xml] $xml = Get-Content -LiteralPath $file.FullName
        $count += [int]$xml.testsuite.tests
        $failures += [int]$xml.testsuite.failures
        $errors += [int]$xml.testsuite.errors
        $skipped += [int]$xml.testsuite.skipped
    }
    if ($failures -or $errors -or $skipped) { throw "Unsuccessful tests: $project" }
    [pscustomobject]@{Project=$project;Classes=$files.Count;Tests=$count;Failures=$failures;Errors=$errors;Skipped=$skipped}
}
$tests | Export-Csv -NoTypeInformation -LiteralPath (Join-Path $PSScriptRoot 'test-summary.csv')

$audit = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'artifacts/audit.json') -Raw | ConvertFrom-Json
$baseline = foreach ($plugin in @('Contract','Regions','StateCharge')) {
    $candidate = $audit | Where-Object { $_.Plugin -eq $plugin }
    $path = Join-Path $RepoRoot "$plugin/build/libs/$($candidate.Jar)"
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $candidate.Sha256) { throw "Stale candidate audit: $plugin" }
    $zip = [System.IO.Compression.ZipFile]::OpenRead($path)
    try {
        foreach ($resource in @('config.yml','regions.yml','templates.yml','lang/zh_CN.yml','lang/en_US.yml')) {
            $entry = $zip.GetEntry($resource)
            if (-not $entry) { continue }
            $reader = New-Object System.IO.StreamReader($entry.Open())
            try { $content = $reader.ReadToEnd() } finally { $reader.Dispose() }
            $match = [regex]::Match($content, '(?m)^([a-z-]+version):\s*(\d+)\s*$')
            [pscustomobject]@{Plugin=$plugin;Jar=$candidate.Jar;Sha256=$candidate.Sha256;Resource=$resource;
                VersionKey=if($match.Success){$match.Groups[1].Value}else{'unversioned'};
                Version=if($match.Success){$match.Groups[2].Value}else{''}}
        }
    } finally { $zip.Dispose() }
}
$baseline | Export-Csv -NoTypeInformation -LiteralPath (Join-Path $PSScriptRoot 'data-baselines.csv')

$smoke = Join-Path $PSScriptRoot 'smoke'
$runs = foreach ($run in @('run-a','run-b','run-118a','run-118b')) {
    $probePath = Join-Path $smoke "$run-probe.log"
    $content = Get-Content -LiteralPath $probePath -Raw
    $assertions = [regex]::Match($content, 'ALL CHECKS PASSED \((\d+) assertions\)')
    if (-not $assertions.Success) { throw "Probe did not pass: $run" }
    [System.IO.File]::WriteAllText((Join-Path $smoke "$run-probe.txt"), $content, $encoding)
    $errorPath = Join-Path $smoke "$run-errors.log"
    $lines = @(Get-Content -LiteralPath $errorPath | Where-Object { $_.Trim() })
    $unexpected = @($lines | Where-Object { $_ -notmatch 'CraftLegacy|Legacy plugin' })
    if ($unexpected.Count) { throw "Unexpected smoke errors: $run" }
    [System.IO.File]::WriteAllLines((Join-Path $smoke "$run-errors.txt"), [string[]]$lines, $encoding)
    [pscustomobject]@{Run=$run;Assertions=[int]$assertions.Groups[1].Value;ErrorLines=$lines.Count;
        UnexpectedErrors=$unexpected.Count;StateChargeScope=($run -in @('run-a','run-b'))}
}
$runs | Export-Csv -NoTypeInformation -LiteralPath (Join-Path $PSScriptRoot 'smoke-summary.csv')
Write-Output ('Total tests: ' + ($tests | Measure-Object -Property Tests -Sum).Sum)
$tests | Where-Object { $_.Project -in @('Contract','StateCharge','Regions','buildSrc') } | Format-Table -AutoSize
$runs | Format-Table -AutoSize
$baseline | Format-Table Plugin,Resource,VersionKey,Version -AutoSize
