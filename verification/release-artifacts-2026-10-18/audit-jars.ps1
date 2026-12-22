<#
.SYNOPSIS
  REPO-V01 candidate artifact audit for CubeX-Plugins.

.DESCRIPTION
  Inspects every final (non-plain) plugin shadow jar and records the four manual
  checks that jarGate does not cover:
    1. plugin.yml content (version / main / api-version / depend / softdepend /
       folia-supported / command + permission counts / key resources present)
    2. bStats service id (from source-of-truth map below, plus packaged bStats class)
    3. SQLite platform payload (org/sqlite/**) presence vs expected
    4. Adventure duplication (raw net/kyori/** vs relocated copy count)

  Also records jar SHA-256 and byte size, and the Kotlin relocation state.

  Usage:
    pwsh -File .\verification\release-artifacts-2026-10-18\audit-jars.ps1
    pwsh -File .\verification\release-artifacts-2026-10-18\audit-jars.ps1 -RepoRoot .
#>
param(
    [string]$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path,
    [string]$OutDir = $PSScriptRoot
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

# plugin dir, expected bStats id (0 = none registered), sqlite expectation, adventure mode
#   adventure mode: none = no net/kyori at all (server-provided or absent)
#                   relocated = only <plugin namespace>/libs/kyori (raw net/kyori must be 0)
$Plugins = @(
    @{ Dir = 'BookLite';    Jar = 'booklite-0.1.0.jar';      BStats = 31451; Sqlite = 'required'; Adventure = 'relocated' },
    @{ Dir = 'FAWEReplacer';Jar = 'FAWEReplace-1.0.4.jar';   BStats = 28977; Sqlite = 'absent';   Adventure = 'relocated' },
    @{ Dir = 'MountLicense';Jar = 'mountlicense-0.1.0.jar';  BStats = 31450; Sqlite = 'absent';   Adventure = 'relocated' },
    @{ Dir = 'Contract';    Jar = 'contract-0.1.0.jar';      BStats = 31491; Sqlite = 'absent';   Adventure = 'none' },
    @{ Dir = 'EcoBalancer'; Jar = 'EcoBalancer-1.2.1.jar';   BStats = 20269; Sqlite = 'required'; Adventure = 'relocated' },
    @{ Dir = 'RuleGems';    Jar = 'RuleGems-1.1.1.jar';      BStats = 27483; Sqlite = 'required'; Adventure = 'relocated' },
    @{ Dir = 'Metro';       Jar = 'metro-1.1.9.jar';         BStats = 25825; Sqlite = 'absent';   Adventure = 'relocated' },
    @{ Dir = 'Railway';     Jar = 'railway-0.4.0.jar';       BStats = 25825; Sqlite = 'absent';   Adventure = 'relocated' },
    @{ Dir = 'Regions';     Jar = 'regions-0.1.0.jar';       BStats = 0;     Sqlite = 'absent';   Adventure = 'none' },
    @{ Dir = 'StateCharge'; Jar = 'statecharge-0.1.0.jar';   BStats = 0;     Sqlite = 'absent';   Adventure = 'none' },
    @{ Dir = 'Clarity';     Jar = 'Clarity-1.0.0.jar';       BStats = 31800; Sqlite = 'absent';   Adventure = 'none' },
    @{ Dir = 'Reputations'; Jar = 'Reputations-1.0.0.jar';   BStats = 31877; Sqlite = 'absent';   Adventure = 'none' },
    @{ Dir = 'CubeXLib';    Jar = 'CubeXLib-0.1.0.jar';      BStats = 0;     Sqlite = 'required'; Adventure = 'none' }
)

function Read-JarEntryText {
    param([System.IO.Compression.ZipArchive]$Zip, [string]$Name)
    $entry = $Zip.GetEntry($Name)
    if (-not $entry) { return $null }
    $reader = New-Object System.IO.StreamReader($entry.Open(), [System.Text.Encoding]::UTF8)
    try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
}

function Get-YamlScalar {
    param([string]$Text, [string]$Key)
    $m = [regex]::Match($Text, "(?m)^$([regex]::Escape($Key))\s*:\s*(.+?)\s*$")
    if (-not $m.Success) { return '' }
    return ($m.Groups[1].Value.Trim() -replace '^["'']|["'']$', '')
}

function Get-YamlList {
    param([string]$Text, [string]$Key)
    $m = [regex]::Match($Text, "(?ms)^$([regex]::Escape($Key))\s*:\s*(.*?)(?=^\S|\z)")
    if (-not $m.Success) { return @() }
    $raw = $m.Groups[1].Value.Trim()
    if ($raw -match '^\[(.*)\]$') {
        return ($Matches[1] -split ',' | ForEach-Object { $_.Trim().Trim("'", '"') } | Where-Object { $_ })
    }
    return @()
}

function Get-YamlSectionCount {
    param([string]$Text, [string]$Key)
    $m = [regex]::Match($Text, "(?ms)^$([regex]::Escape($Key))\s*:\s*$")
    if (-not $m.Success) { return 0 }
    $start = $m.Index + $m.Length
    $rest = $Text.Substring($start)
    $end = [regex]::Match($rest, "(?m)^\S").Index
    if ($end -le 0) { $end = $rest.Length }
    $section = $rest.Substring(0, $end)
    return ([regex]::Matches($section, '(?m)^  [^\s:#][^:]*:')).Count
}

$results = @()

foreach ($p in $Plugins) {
    $jarPath = Join-Path (Join-Path (Join-Path $RepoRoot $p.Dir) 'build\libs') $p.Jar
    $row = [ordered]@{
        Plugin     = $p.Dir
        Jar        = $p.Jar
        Exists     = (Test-Path -LiteralPath $jarPath)
        Bytes      = 0
        Sha256     = ''
        Version    = ''
        Main       = ''
        ApiVersion = ''
        Depend     = ''
        Softdepend = ''
        Folia      = ''
        Commands   = 0
        Perms      = 0
        BStatsExp  = $p.BStats
        BStatsJar  = 'no'
        SQLiteExp  = $p.Sqlite
        SQLiteHits = 0
        SQLiteNat  = 0
        AdventureMode = $p.Adventure
        RawKyori   = 0
        RelocKyori = 0
        RawKotlin  = 0
        Resources  = ''
    }

    if ($row.Exists) {
        $item = Get-Item -LiteralPath $jarPath
        $row.Bytes = $item.Length
        $row.Sha256 = (Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash

        $zip = [System.IO.Compression.ZipFile]::OpenRead($jarPath)
        try {
            $pluginYml = Read-JarEntryText -Zip $zip -Name 'plugin.yml'
            if ($pluginYml) {
                $row.Version    = Get-YamlScalar $pluginYml 'version'
                $row.Main       = Get-YamlScalar $pluginYml 'main'
                $row.ApiVersion = Get-YamlScalar $pluginYml 'api-version'
                $row.Folia      = Get-YamlScalar $pluginYml 'folia-supported'
                $row.Depend     = ((Get-YamlList $pluginYml 'depend') -join ',')
                $row.Softdepend = ((Get-YamlList $pluginYml 'softdepend') -join ',')
                $row.Commands   = Get-YamlSectionCount $pluginYml 'commands'
                $row.Perms      = Get-YamlSectionCount $pluginYml 'permissions'
            }

            $names = $zip.Entries | ForEach-Object { $_.FullName }
            $row.SQLiteHits = ($names | Where-Object { $_ -match '(^|/)org/sqlite/' }).Count
            $row.SQLiteNat  = ($names | Where-Object { $_ -match '(^|/)org/sqlite/native/' }).Count
            $row.RawKyori   = ($names | Where-Object { $_ -match '^net/kyori/' }).Count
            $row.RelocKyori = ($names | Where-Object { $_ -match '/libs/kyori/' -or $_ -match '/lib/kyori/' }).Count
            $row.RawKotlin  = ($names | Where-Object { $_ -match '^kotlin/' }).Count
            $row.BStatsJar  = if (($names | Where-Object { $_ -match 'bstats|Metrics\.class$' }).Count -gt 0) { 'yes' } else { 'no' }

            $resourceNames = @('plugin.yml','config.yml','lang/zh_CN.yml','lang/en_US.yml','templates.yml')
            $found = @()
            foreach ($r in $resourceNames) { if ($names -contains $r) { $found += $r } }
            $row.Resources = ($found -join ' ')
        }
        finally { $zip.Dispose() }
    }

    $results += [pscustomobject]$row
}

# ---- verdicts ----
foreach ($r in $results) {
    $problems = @()
    if (-not $r.Exists) { $problems += 'JAR MISSING' }
    if ($r.RawKyori -gt 0) { $problems += "raw net/kyori=$($r.RawKyori)" }
    if ($r.AdventureMode -eq 'none' -and $r.RelocKyori -gt 0) { $problems += "unexpected relocated kyori=$($r.RelocKyori)" }
    if ($r.AdventureMode -eq 'relocated' -and $r.RelocKyori -eq 0) { $problems += 'kyori relocation missing' }
    if ($r.SQLiteExp -eq 'required' -and $r.SQLiteHits -eq 0) { $problems += 'sqlite missing' }
    if ($r.SQLiteExp -eq 'absent' -and $r.SQLiteHits -gt 0) { $problems += "unexpected sqlite=$($r.SQLiteHits)" }
    if ($r.Plugin -ne 'CubeXLib' -and $r.RawKotlin -gt 0) { $problems += "unrelocated kotlin=$($r.RawKotlin)" }
    if ($r.BStatsExp -gt 0 -and $r.BStatsJar -ne 'yes') { $problems += 'bStats class missing' }
    if ($r.BStatsExp -eq 0 -and $r.BStatsJar -eq 'yes') { $problems += 'bStats class present but no registered id' }
    $r | Add-Member -NotePropertyName Verdict -NotePropertyValue $(if ($problems.Count -eq 0) { 'OK' } else { ($problems -join '; ') }) -Force
}

$generated = Get-Date -Format 'yyyy-MM-dd HH:mm:ss zzz'
$md = New-Object System.Text.StringBuilder
[void]$md.AppendLine('# REPO-V01 candidate artifact audit')
[void]$md.AppendLine('')
[void]$md.AppendLine("Generated: $generated")
[void]$md.AppendLine("Repo root: ``$RepoRoot``")
[void]$md.AppendLine('')
[void]$md.AppendLine('This is the jarGate-independent manual check required by root `PLAN.md` §6 `REPO-V01`.')
[void]$md.AppendLine('Re-run after any candidate rebuild; every row records the jar hash so a later package cannot reuse old evidence.')
[void]$md.AppendLine('')
[void]$md.AppendLine('## Candidate jars')
[void]$md.AppendLine('')
[void]$md.AppendLine('| Plugin | Jar | Bytes | SHA-256 | Verdict |')
[void]$md.AppendLine('|---|---|---:|---|---|')
foreach ($r in $results) {
    [void]$md.AppendLine("| $($r.Plugin) | $($r.Jar) | $($r.Bytes) | ``$($r.Sha256)`` | $($r.Verdict) |")
}
[void]$md.AppendLine('')
[void]$md.AppendLine('## plugin.yml content')
[void]$md.AppendLine('')
[void]$md.AppendLine('| Plugin | version | main | api-version | depend | softdepend | folia-supported | commands | permissions | packaged resources |')
[void]$md.AppendLine('|---|---|---|---|---|---|---|---:|---:|---|')
foreach ($r in $results) {
    $main = $r.Main -replace '\|', '\|'
    [void]$md.AppendLine("| $($r.Plugin) | $($r.Version) | ``$main`` | $($r.ApiVersion) | $($r.Depend) | $($r.Softdepend) | $($r.Folia) | $($r.Commands) | $($r.Perms) | $($r.Resources) |")
}
[void]$md.AppendLine('')
[void]$md.AppendLine('## Four manual checks')
[void]$md.AppendLine('')
[void]$md.AppendLine('`bStats` = registered id in source of truth (checklist value), and whether a packaged bStats/Metrics class exists.')
[void]$md.AppendLine('`SQLite` = expected vs actual `org/sqlite/**` entries; `native` = `org/sqlite/native/**` entries.')
[void]$md.AppendLine('`Adventure` = raw `net/kyori/**` entries vs relocated kyori entries. Server-provided plugins must have 0 raw and 0 relocated.')
[void]$md.AppendLine('`Kotlin` = raw `kotlin/**` entries (all embedded plugins must be 0; CubeXLib LIB mode is the only allowed carrier).')
[void]$md.AppendLine('')
[void]$md.AppendLine('| Plugin | bStats id | bStats class | SQLite expected | org/sqlite | native | Adventure mode | net/kyori | relocated kyori | raw kotlin |')
[void]$md.AppendLine('|---|---|---|---|---:|---:|---|---:|---:|---:|')
foreach ($r in $results) {
    $bs = if ($r.BStatsExp -gt 0) { $r.BStatsExp } else { 'n/a' }
    [void]$md.AppendLine("| $($r.Plugin) | $bs | $($r.BStatsJar) | $($r.SQLiteExp) | $($r.SQLiteHits) | $($r.SQLiteNat) | $($r.AdventureMode) | $($r.RawKyori) | $($r.RelocKyori) | $($r.RawKotlin) |")
}
[void]$md.AppendLine('')
[void]$md.AppendLine('## Notes / known edges')
[void]$md.AppendLine('')
[void]$md.AppendLine('- bStats ids were read from source of truth: `BookLite 31451`, `FAWEReplacer 28977`, `MountLicense 31450`, `Contract 31491`, `EcoBalancer 20269`, `RuleGems 27483`, `Metro/Railway 25825` (shared Metro.BSTATS_PLUGIN_ID / Railway seed), `Clarity 31800`, `Reputations 31877`. Regions / StateCharge / CubeXLib have no registered bStats id (StateCharge is tracked by `SC-D01`; no row claims one).')
[void]$md.AppendLine('- Numeric bStats ids are not reliably recoverable from bytecode constants in every build, so the expected id is the documented source of truth and the audit verifies the packaged metrics class exists. Manual backend-name check stays in each release checklist.')
[void]$md.AppendLine('- `Resources` only checks the canonical resource names. A plugin without `lang/` (Clarity, Reputations) or `templates.yml` correctly shows fewer entries; consult its README for the authoritative list.')
[void]$md.AppendLine('- This audit does not replace startup/runtime evidence; see `verification/server-smoke-2026-10-18/report.md` and each plugin release checklist.')
[void]$md.AppendLine('')

$reportPath = Join-Path $OutDir 'report.md'
[System.IO.File]::WriteAllText($reportPath, $md.ToString(), (New-Object System.Text.UTF8Encoding($false)))
$jsonPath = Join-Path $OutDir 'audit.json'
[System.IO.File]::WriteAllText($jsonPath, ($results | ConvertTo-Json -Depth 4), (New-Object System.Text.UTF8Encoding($false)))

Write-Host "Wrote $reportPath"
Write-Host "Wrote $jsonPath"
$results | Select-Object Plugin, Sha256, Verdict | Format-Table -AutoSize
