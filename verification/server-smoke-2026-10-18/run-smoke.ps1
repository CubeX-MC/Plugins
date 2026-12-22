<#
.SYNOPSIS
  Reproducible isolated Paper smoke harness for the CubeX-Plugins candidate jars.

.DESCRIPTION
  Builds isolated Paper servers OUTSIDE the repo (default: $env:TEMP\cubex-server-smoke-<date>),
  copies read-only inputs from the user's existing test servers, installs the current
  <Plugin>/build/libs non-plain shadow jars with their old data directories, boots the
  server, drives /plugins + per-plugin reload/help commands over RCON, stops it, and writes
  selected evidence logs to verification/server-smoke-<date>/logs.

  Hard rules enforced by design:
    * source test servers are only READ from (Copy-Item away from them, never into them)
    * Metro and Railway are never installed together (same package + main class)
    * FAWEReplacer hard-depends on WorldEdit; a local WorldEdit jar can be supplied with -WorldEditJar

  It does NOT replace player/multiplayer/economy acceptance: there is no player client, no Vault
  money movement and no GUI interaction in this harness.

.PARAMETER Scenario
  Which boots to run: 'all' (default) = preflight + A + B (+ 1.18 pair when -Jdk118 exists)
  or a comma list of 'preflight','a','b','118a','118b','alias'.

.PARAMETER TestServer26
  User's Paper 26.1.2 test server directory (read-only source).

.PARAMETER TestServer118
  User's Paper 1.18.2 test server directory (read-only source, optional appendix).

.PARAMETER WorkRoot
  Isolated working root (must be outside the repo; defaults to %TEMP%\cubex-server-smoke-<yyyy-MM-dd>).

.PARAMETER Java25 / Jdk118
  java.exe used for the 26.1.2 / 1.18.2 servers.

.PARAMETER WorldEditJar
  WorldEdit plugin jar used to satisfy FAWEReplacer's `depend: [WorldEdit]`.

.PARAMETER DryRun
  Only materialise the isolated server directories and print the command plan; do not boot.

.EXAMPLE
  pwsh -File verification/server-smoke-2026-10-18/run-smoke.ps1 -Scenario all `
       -TestServer26 'C:\Users\Angus\Desktop\MC server\test server 26.1.2' `
       -TestServer118 'C:\Users\Angus\Desktop\MC server\test server 1.18' `
       -WorldEditJar 'C:\Users\Angus\Desktop\cubex_community\plugins\worldedit-bukkit-7.4.2.jar'
#>
[CmdletBinding()]
param(
  [string[]] $Scenario = @('all'),
  [string] $RepoRoot = (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent),
  [string] $TestServer26 = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2',
  [string] $TestServer118 = 'C:\Users\Angus\Desktop\MC server\test server 1.18',
  [string] $WorkRoot = (Join-Path $env:TEMP ('cubex-server-smoke-' + (Get-Date -Format 'yyyy-MM-dd'))),
  [string] $EvidenceDir = '',
  [string] $ExtraPluginJar = '',
  [string] $Java25 = '',
  [string] $Jdk118 = 'C:\Users\Angus\.jdks\azul-17.0.16\bin\java.exe',
  [string] $WorldEditJar = 'C:\Users\Angus\Desktop\cubex_community\plugins\worldedit-bukkit-7.4.2.jar',
  [switch] $DryRun
)
$ErrorActionPreference = 'Stop'
$script:RepoRoot = (Resolve-Path $RepoRoot).Path
$script:WorkRoot = [System.IO.Path]::GetFullPath($WorkRoot)
if ($script:WorkRoot.Equals($script:RepoRoot, [System.StringComparison]::OrdinalIgnoreCase) -or
    $script:WorkRoot.StartsWith($script:RepoRoot + [System.IO.Path]::DirectorySeparatorChar, [System.StringComparison]::OrdinalIgnoreCase)) {
  throw 'WorkRoot must be outside the repository.'
}
$script:LogDir = if ($EvidenceDir) { [System.IO.Path]::GetFullPath($EvidenceDir) }
  else { Join-Path $script:RepoRoot ('verification\server-smoke-' + (Get-Date -Format 'yyyy-MM-dd') + '\logs') }
$script:RconPassword = 'CubexSmoke2026'
$script:Evidence = @{}

if ([string]::IsNullOrWhiteSpace($Java25)) { $Java25 = Join-Path $TestServer26 'jdk-25.0.2\bin\java.exe' }
if (-not (Test-Path $Java25)) { throw "Java 25 not found: $Java25 (pass -Java25)" }
if (-not (Test-Path (Join-Path $TestServer26 'paper-26.1.2-53.jar'))) { throw "paper-26.1.2-53.jar not found under $TestServer26" }

# ---- candidate jars: current worktree build outputs (never *-plain.jar) ----
$script:Candidates = [ordered]@{
  BookLite     = @{ Project='BookLite';     Jar='booklite-0.1.0.jar';     File='BookLite\build\libs\booklite-0.1.0.jar' }
  FAWEReplacer = @{ Project='FAWEReplacer'; Jar='FAWEReplace-1.0.4.jar'; File='FAWEReplacer\build\libs\FAWEReplace-1.0.4.jar' }
  MountLicense = @{ Project='MountLicense'; Jar='mountlicense-0.1.0.jar'; File='MountLicense\build\libs\mountlicense-0.1.0.jar' }
  Contract     = @{ Project='Contract';     Jar='contract-0.1.0.jar';     File='Contract\build\libs\contract-0.1.0.jar' }
  EcoBalancer  = @{ Project='EcoBalancer';  Jar='EcoBalancer-1.2.1.jar';  File='EcoBalancer\build\libs\EcoBalancer-1.2.1.jar' }
  RuleGems     = @{ Project='RuleGems';     Jar='RuleGems-1.1.1.jar';     File='RuleGems\build\libs\RuleGems-1.1.1.jar' }
  Metro        = @{ Project='Metro';        Jar='metro-1.1.9.jar';        File='Metro\build\libs\metro-1.1.9.jar' }
  Railway      = @{ Project='Railway';      Jar='railway-0.4.0.jar';      File='Railway\build\libs\railway-0.4.0.jar' }
  Clarity      = @{ Project='Clarity';      Jar='Clarity-1.0.0.jar';      File='Clarity\build\libs\Clarity-1.0.0.jar' }
  Reputations  = @{ Project='Reputations';  Jar='Reputations-1.0.0.jar';  File='Reputations\build\libs\Reputations-1.0.0.jar' }
  Regions      = @{ Project='Regions';      Jar='regions-0.1.0.jar';      File='Regions\build\libs\regions-0.1.0.jar' }
  StateCharge  = @{ Project='StateCharge';  Jar='statecharge-0.1.0.jar';  File='StateCharge\build\libs\statecharge-0.1.0.jar' }
}
$script:ThirdParty26 = @('Vault_cmi.jar','CMI-9.8.7.5.jar','CMILib1.5.9.6.jar','Lands-8.0.2.jar','LuckPerms-Bukkit-5.5.11.jar')
$script:ThirdParty118 = @('Vault.jar','EssentialsX-2.20.1-dev+27-1022f7a.jar')
$script:OldDataDirs = @('BookLite','Clarity','Contract','EcoBalancer','Metro','MountLicense','Railway','Regions','RuleGems','StateCharge')

function Write-Step([string] $message) { Write-Host ("[{0:HH:mm:ss}] {1}" -f (Get-Date), $message) }
function Get-FileSha256([string] $path) { (Get-FileHash $path -Algorithm SHA256).Hash }
function Free-Port([int] $start) {
  for ($p = $start; $p -lt $start + 200; $p++) {
    $listener = $null
    try {
      $listener = New-Object System.Net.Sockets.TcpListener -ArgumentList @([System.Net.IPAddress]::Any, $p)
      $listener.Start(); $listener.Stop(); return $p
    } catch { if ($listener) { try { $listener.Stop() } catch {} } }
  }
  throw "no free port from $start"
}

# ------------------------------- RCON client -------------------------------
function Invoke-Rcon([string] $serverName, [string[]] $commands, [int] $quietMs = 700) {
  $dir = Join-Path $script:WorkRoot "servers\$serverName"
  $inst = Get-Content (Join-Path $dir 'instance.json') -Raw | ConvertFrom-Json
  $client = $null
  for ($i = 0; $i -lt 60; $i++) {
    try { $client = New-Object System.Net.Sockets.TcpClient; $client.Connect('127.0.0.1', [int]$inst.RconPort); break }
    catch { Start-Sleep -Milliseconds 500; if ($i -eq 59) { throw "rcon connect failed: $($_.Exception.Message)" } }
  }
  function Read-Exact($stream, [int]$n) {
    $buf = New-Object byte[] $n; $off = 0
    while ($off -lt $n) { $r = $stream.Read($buf, $off, $n - $off); if ($r -le 0) { throw 'rcon closed' }; $off += $r }
    return $buf
  }
  function Read-Packet($stream) {
    $len = [BitConverter]::ToInt32((Read-Exact $stream 4), 0)
    $payload = Read-Exact $stream $len
    [pscustomobject]@{ Id = [BitConverter]::ToInt32($payload,0); Type = [BitConverter]::ToInt32($payload,4); Body = [System.Text.Encoding]::UTF8.GetString($payload,8,$len-10) }
  }
  function Send-Packet($stream, [int]$id, [int]$type, [string]$body) {
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($body)
    $ms = New-Object System.IO.MemoryStream; $bw = New-Object System.IO.BinaryWriter($ms)
    $bw.Write([int](10 + $bytes.Length)); $bw.Write([int]$id); $bw.Write([int]$type); $bw.Write($bytes); $bw.Write([byte]0); $bw.Write([byte]0); $bw.Flush()
    $packet = $ms.ToArray(); $stream.Write($packet, 0, $packet.Length); $stream.Flush()
  }
  $output = New-Object System.Collections.Generic.List[string]
  try {
    $stream = $client.GetStream(); $stream.ReadTimeout = 15000
    Send-Packet $stream 1 3 $script:RconPassword
    $auth = Read-Packet $stream
    if ($auth.Id -eq -1) { throw 'rcon auth failed' }
    $id = 100
    foreach ($cmd in $commands) {
      $id++
      Send-Packet $stream $id 2 $cmd
      $sb = New-Object System.Text.StringBuilder
      $first = $true
      while ($true) {
        if (-not $first) { $stream.ReadTimeout = $quietMs }
        try { $pkt = Read-Packet $stream } catch { break }
        $first = $false
        if ($pkt.Id -eq $id) { if ($sb.Length -gt 0) { [void]$sb.Append("`n") }; [void]$sb.Append($pkt.Body) }
      }
      $output.Add("=== CMD: $cmd ===")
      $text = $sb.ToString().TrimEnd()
      $output.Add($(if ([string]::IsNullOrWhiteSpace($text)) { '(no response)' } else { $text }))
      Start-Sleep -Milliseconds 200
    }
  } finally { if ($client) { $client.Close() } }
  return $output
}

# ------------------------------- server setup -------------------------------
function New-Instance([string]$name, [string]$kind, [string[]]$plugins) {
  $is118 = $kind -like '118*'
  $src = if ($is118) { $TestServer118 } else { $TestServer26 }
  $dir = Join-Path $script:WorkRoot "servers\$name"
  if (Test-Path -LiteralPath $dir) { throw "Instance already exists: $dir. Choose a new WorkRoot; existing evidence is retained." }
  New-Item -ItemType Directory -Force -Path $dir, (Join-Path $dir 'plugins') | Out-Null
  $paper = Get-ChildItem $src -Filter 'paper-*.jar' | Select-Object -First 1
  Copy-Item $paper.FullName $dir -Force
  foreach ($f in 'eula.txt','server.properties','bukkit.yml','spigot.yml','commands.yml','help.yml','permissions.yml','paper.yml') {
    if (Test-Path (Join-Path $src $f)) { Copy-Item (Join-Path $src $f) $dir -Force }
  }
  if (-not $is118 -and (Test-Path (Join-Path $src 'config'))) { Copy-Item (Join-Path $src 'config') $dir -Recurse -Force }
  foreach ($d in 'libraries','versions','cache') { if (Test-Path (Join-Path $src $d)) { Copy-Item (Join-Path $src $d) $dir -Recurse -Force } }

  $gamePort = Free-Port 25810; $rconPort = Free-Port 25910
  $props = Get-Content (Join-Path $dir 'server.properties')
  function Set-Prop([string[]]$lines, [string]$key, [string]$value) {
    $found = $false
    $out = foreach ($l in $lines) { if ($l -match "^$([regex]::Escape($key))=") { $found = $true; "$key=$value" } else { $l } }
    if (-not $found) { $out = @($out) + "$key=$value" }
    return $out
  }
  $props = Set-Prop $props 'online-mode' 'false'
  $props = Set-Prop $props 'enforce-secure-profile' 'false'
  $props = Set-Prop $props 'server-port' "$gamePort"
  $props = Set-Prop $props 'server-ip' '127.0.0.1'
  $props = Set-Prop $props 'enable-rcon' 'true'
  $props = Set-Prop $props 'rcon.port' "$rconPort"
  $props = Set-Prop $props 'rcon.password' $script:RconPassword
  $props = Set-Prop $props 'broadcast-rcon-to-ops' 'false'
  $props = Set-Prop $props 'level-name' 'world'
  $props = Set-Prop $props 'level-type' 'minecraft\:normal'
  $props = Set-Prop $props 'level-seed' 'cubexsmoke'
  $props = Set-Prop $props 'view-distance' '4'
  $props = Set-Prop $props 'simulation-distance' '4'
  $props = Set-Prop $props 'max-players' '5'
  $props = Set-Prop $props 'spawn-protection' '0'
  $props = Set-Prop $props 'pause-when-empty-seconds' '-1'
  $props = Set-Prop $props 'difficulty' 'peaceful'
  $props = Set-Prop $props 'sync-chunk-writes' 'false'
  $props = Set-Prop $props 'enable-status' 'false'
  $props = Set-Prop $props 'max-tick-time' '120000'
  $props = Set-Prop $props 'white-list' 'false'
  $props = Set-Prop $props 'motd' 'CubeX isolated smoke'
  [System.IO.File]::WriteAllLines((Join-Path $dir 'server.properties'), $props, (New-Object System.Text.UTF8Encoding($false)))
  $bukkit = Get-Content (Join-Path $dir 'bukkit.yml')
  $bukkit = $bukkit -replace '^(\s*)allow-end:\s*true', '${1}allow-end: false' -replace '^(\s*)warn-on-overload:\s*true', '${1}warn-on-overload: false'
  [System.IO.File]::WriteAllLines((Join-Path $dir 'bukkit.yml'), $bukkit, (New-Object System.Text.UTF8Encoding($false)))
  $spigot = Get-Content (Join-Path $dir 'spigot.yml')
  $spigot = $spigot -replace '^(\s*)restart-on-crash:\s*true', '${1}restart-on-crash: false'
  [System.IO.File]::WriteAllLines((Join-Path $dir 'spigot.yml'), $spigot, (New-Object System.Text.UTF8Encoding($false)))

  # third-party plugins (read-only copies) + their existing configs
  $third = if ($is118) { $script:ThirdParty118 } else { $script:ThirdParty26 }
  foreach ($j in $third) { Copy-Item (Join-Path $src "plugins\$j") (Join-Path $dir 'plugins') -Force }
  if (-not $is118) {
    if (Test-Path $WorldEditJar) { Copy-Item $WorldEditJar (Join-Path $dir 'plugins') -Force }
    foreach ($d in 'CMI','CMILib','Vault','Lands','LuckPerms') { if (Test-Path (Join-Path $src "plugins\$d")) { Copy-Item (Join-Path $src "plugins\$d") (Join-Path $dir 'plugins') -Recurse -Force } }
    if ($plugins.Count -gt 0) {
      foreach ($d in $script:OldDataDirs) {
        if (($plugins -contains $d) -and (Test-Path (Join-Path $src "plugins\$d"))) { Copy-Item (Join-Path $src "plugins\$d") (Join-Path $dir 'plugins') -Recurse -Force }
      }
    }
  } else {
    foreach ($d in @('BookLite','Contract','MountLicense','Reputations','Metro','Railway')) {
      $old = Join-Path $TestServer26 "plugins\$d"
      if (($plugins -contains $d) -and (Test-Path $old)) { Copy-Item $old (Join-Path $dir 'plugins') -Recurse -Force }
    }
  }
  # candidate jars
  foreach ($p in $plugins) {
    $rel = $script:Candidates[$p].File
    $jar = Join-Path $script:RepoRoot $rel
    if (-not (Test-Path $jar)) { throw "missing candidate jar $jar" }
    Copy-Item $jar (Join-Path $dir 'plugins') -Force
    $script:Evidence[$p] = @{ Jar = (Split-Path $jar -Leaf); Sha256 = (Get-FileSha256 $jar) }
  }
  if ($ExtraPluginJar -and ($plugins -contains 'Contract')) {
    Copy-Item -LiteralPath $ExtraPluginJar -Destination (Join-Path $dir 'plugins')
  }
  # Railway old data has service.enabled=true and the isolated world has no rails: disable it in the COPY only.
  $railwayLines = Join-Path $dir 'plugins\Railway\lines.yml'
  if (Test-Path $railwayLines) {
    $txt = Get-Content $railwayLines -Raw
    $txt = $txt -replace '(?m)^(\s{4})enabled: true$', '${1}enabled: false'
    [System.IO.File]::WriteAllText($railwayLines, $txt, (New-Object System.Text.UTF8Encoding($false)))
  }
  $java = if ($is118) { $Jdk118 } else { $Java25 }
  $args = if ($is118) { @('-Xms512M','-Xmx1536M','-Dfile.encoding=UTF-8','-jar',$paper.Name,'--nogui') }
          else { @('-Xms512M','-Xmx2048M','-Dfile.encoding=UTF-8','--add-modules=jdk.incubator.vector','-jar',$paper.Name,'--nogui') }
  [pscustomobject]@{ Name=$name; Set=$kind; Port=$gamePort; RconPort=$rconPort; RconPassword=$script:RconPassword; Java=$java; PaperJar=$paper.Name; JavaArgs=$args; Plugins=$plugins } |
    ConvertTo-Json -Depth 6 | Set-Content (Join-Path $dir 'instance.json') -Encoding UTF8
  Write-Step "instance $name ready: $dir (game $gamePort / rcon $rconPort)"
}

function Start-IsolatedServer([string]$name) {
  $dir = Join-Path $script:WorkRoot "servers\$name"
  $inst = Get-Content (Join-Path $dir 'instance.json') -Raw | ConvertFrom-Json
  $outLog = Join-Path $dir 'console.log'
  $errLog = Join-Path $dir 'console.err.log'
  $p = Start-Process -FilePath $inst.Java -ArgumentList @($inst.JavaArgs) -WorkingDirectory $dir -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
  $p.Id | Set-Content (Join-Path $dir 'java.pid')
  Write-Step "started $name pid=$($p.Id)"
  return $p
}

function Wait-Done([string]$name, [int]$timeoutSeconds = 240) {
  $log = Join-Path $script:WorkRoot "servers\$name\console.log"
  $deadline = (Get-Date).AddSeconds($timeoutSeconds)
  while ((Get-Date) -lt $deadline) {
    if (Test-Path $log) {
      if (Select-String -Path $log -Pattern 'Done \(' -Quiet -ErrorAction SilentlyContinue) { Write-Step "$name is up"; return $true }
      if (Select-String -Path $log -Pattern 'FAILED TO BIND|Encountered an unexpected exception' -Quiet -ErrorAction SilentlyContinue) { throw "$name failed to boot (see $log)" }
    }
    Start-Sleep -Milliseconds 1000
  }
  throw "$name did not reach Done within ${timeoutSeconds}s"
}

function Stop-IsolatedServer([string]$name, $process) {
  try { $null = Invoke-Rcon $name @('stop') } catch { Write-Warning "rcon stop failed: $($_.Exception.Message)" }
  if (-not $process.WaitForExit(120000)) { Write-Warning "$name did not exit; killing"; & taskkill /PID $process.Id /T /F | Out-Null }
  Write-Step "$name stopped (exit=$($process.ExitCode))"
}

function Get-CommandPlan([string]$kind) {
  if ($kind -like '118*') {
    # Paper 1.18 RCON only accepts commands WITHOUT the leading slash
    if ($kind -eq '118railway') { return @('plugins','rw help','rw reload','ml admin reload','booklite reload','reputation reload','reputation fields','contract admin reload','plugins') }
    return @('plugins','m help','m reload','ml admin reload','booklite reload','reputation reload','reputation fields','contract admin reload','plugins')
  }
  $cmds = @('/plugins')
  switch ($kind) {
    'a' {
      $cmds += @('/m help','/m reload','/contract admin reload','/eb reload','/eb migrate check','/rg help','/rg reload','/rg doctor',
                 '/booklite reload','/ml admin reload','/clarity reload','/reputation reload','/reputation fields',
                 '/regions validate','/regions reload','/statecharge admin reload','/statecharge list',
                 '/fawereplace status','/fawereplace reload')
    }
    'b' {
      $cmds += @('/rw help','/rw reload','/contract admin reload','/eb reload','/eb migrate check','/rg help','/rg reload','/rg doctor',
                 '/booklite reload','/ml admin reload','/clarity reload','/reputation reload','/reputation fields',
                 '/regions validate','/regions reload','/statecharge admin reload','/statecharge list',
                 '/fawereplace status','/fawereplace reload')
    }

  }
  $cmds += '/plugins'
  return $cmds
}

function Save-Evidence([string]$run, [string]$kindLabel, [string[]]$plugins) {
  New-Item -ItemType Directory -Force -Path $script:LogDir | Out-Null
  $logPath = Join-Path $script:WorkRoot "servers\$run\console.log"
  $lines = Get-Content $logPath
  $done = ($lines | Where-Object { $_ -match 'Done \(' } | Select-Object -First 1)
  $platform = ($lines | Where-Object { $_ -match 'This server is running Paper version|Running Java ' } | Select-Object -First 3) -join '; '
  foreach ($p in $plugins) {
    $pat = if ($p -eq 'FAWEReplacer') { '\[FAWEReplace\]' } else { "\['?$p\]" }
    $sel = $lines | Where-Object { $_ -match $pat } | Select-Object -Unique
    $added = @($sel | Where-Object { $_ -match 'Added missing key:|unknown EntityType' })
    $sel = $sel | Where-Object { $_ -notmatch 'Added missing key:|unknown EntityType' }
    $header = @("# run: $run ($kindLabel)", "# plugin: $p", "# platform: $platform", "# $done", "# source: isolated server console.log")
    $body = $header + '' + $sel
    if ($added.Count -gt 0) { $body += "--- $($added.Count) repetitive migration/entity warnings omitted (first: $($added[0].Trim()))" }
    [System.IO.File]::WriteAllText((Join-Path $script:LogDir "$run-$p.log"), (($body -join "`r`n") + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
  }
  $errs = $lines | Where-Object { $_ -match 'ERROR|SEVERE|Exception|Caused by|Failed during' } | Select-Object -Unique
  if ($ExtraPluginJar) {
    $probeLines = $lines | Where-Object { $_ -match '\[CubeXFrameworkProbe\]' }
    [System.IO.File]::WriteAllLines((Join-Path $script:LogDir "$run-probe.log"), [string[]]$probeLines, (New-Object System.Text.UTF8Encoding($false)))
    if (-not ($probeLines -match 'PROBE PASS ALL CHECKS PASSED')) { throw "Probe did not pass in $run; see isolated server console.log." }
  }
  [System.IO.File]::WriteAllText((Join-Path $script:LogDir "$run-errors.log"), (($errs -join "`r`n") + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
  $platLines = $lines | Where-Object { $_ -match 'Loading Paper|Running Java|This server is running Paper|Done \(|RCON running|Server Plugins|Stopping server|All dimensions are saved|Awaiting termination|FAILED|Encountered an unexpected' }
  [System.IO.File]::WriteAllText((Join-Path $script:LogDir "$run-platform.log"), (($platLines -join "`r`n") + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
  $selected = $lines | Where-Object { $_ -match 'WARN|ERROR|SEVERE' } | Select-Object -Unique
  [System.IO.File]::WriteAllText((Join-Path $script:LogDir "$run-warnings.log"), (($selected -join "`r`n") + "`r`n"), (New-Object System.Text.UTF8Encoding($false)))
}

function Run-26Scenario([string]$name, [string]$kind, [string[]]$plugins, [string]$label) {
  New-Instance $name $kind $plugins
  if ($DryRun) { Write-Step "dry-run: $name commands = $(Get-CommandPlan $kind)"; return }
  $proc = Start-IsolatedServer $name
  try {
    Wait-Done $name | Out-Null
    $cmds = Get-CommandPlan $kind
    $rcon = Invoke-Rcon $name $cmds
    $rcon -join "`r`n" | Set-Content (Join-Path $script:LogDir "commands-$name.txt") -Encoding UTF8
    $rcon | Out-Host
  } finally {
    if (-not $proc.HasExited) { Stop-IsolatedServer $name $proc }
  }
  Save-Evidence $name $label $plugins
}

function Run-118Scenario([string]$name, [string[]]$plugins, [string]$label, [bool]$railway) {
  New-Instance $name '118' $plugins
  if ($DryRun) { Write-Step "dry-run: $name commands = $(Get-CommandPlan $(if ($railway) { '118railway' } else { '118' }))"; return }
  $proc = Start-IsolatedServer $name
  try {
    Wait-Done $name 300 | Out-Null
    $rcon = Invoke-Rcon $name (Get-CommandPlan $(if ($railway) { '118railway' } else { '118' }))
    $rcon -join "`r`n" | Set-Content (Join-Path $script:LogDir "commands-$name.txt") -Encoding UTF8
    $rcon | Out-Host
  } finally {
    if (-not $proc.HasExited) { Stop-IsolatedServer $name $proc }
  }
  Save-Evidence $name $label $plugins
}

# ---------------------------------- main ----------------------------------
New-Item -ItemType Directory -Force -Path $script:LogDir, (Join-Path $script:WorkRoot 'servers') | Out-Null
$all = $Scenario -contains 'all'
$wanted = { param($s) $all -or ($Scenario -contains $s) }

if (& $wanted 'preflight') {
  $name = 'preflight'
  if ($DryRun) { New-Instance $name 'preflight' @() } else {
    New-Instance $name 'preflight' @()
    $proc = Start-IsolatedServer $name
    try {
      Wait-Done $name | Out-Null
      $rcon = Invoke-Rcon $name @('/plugins','/worldedit version','/plugins')
      $rcon -join "`r`n" | Set-Content (Join-Path $script:LogDir "commands-$name.txt") -Encoding UTF8
      $rcon | Out-Host
    } finally { if (-not $proc.HasExited) { Stop-IsolatedServer $name $proc } }
    Save-Evidence $name 'Paper 26.1.2 third-party preflight' @()
  }
}

if (& $wanted 'a') {
  Run-26Scenario 'run-a' 'a' @('BookLite','FAWEReplacer','MountLicense','Contract','EcoBalancer','RuleGems','Metro','Clarity','Reputations','Regions','StateCharge') 'Paper 26.1.2 Metro round'
}
if (& $wanted 'b') {
  Run-26Scenario 'run-b' 'b' @('BookLite','FAWEReplacer','MountLicense','Contract','EcoBalancer','RuleGems','Railway','Clarity','Reputations','Regions','StateCharge') 'Paper 26.1.2 Railway round'
}
if ((& $wanted '118a') -and (Test-Path $Jdk118)) {
  Run-118Scenario 'run-118a' @('BookLite','MountLicense','Contract','Reputations','Metro') 'Paper 1.18.2 Metro round' $false
}
if ((& $wanted '118b') -and (Test-Path $Jdk118)) {
  Run-118Scenario 'run-118b' @('BookLite','MountLicense','Contract','Reputations','Railway') 'Paper 1.18.2 Railway round' $true
}
if (-not (Test-Path $Jdk118)) { Write-Warning "JDK 17 not found at $Jdk118 - Paper 1.18.2 appendix runs skipped" }

# candidate hash table (also useful when teammates rebuilt jars during the run)
$hashCsv = foreach ($p in $script:Candidates.Keys) {
  $jar = Join-Path $script:RepoRoot $script:Candidates[$p].File
  if (Test-Path $jar) { [pscustomobject]@{ Plugin=$p; Jar=(Split-Path $jar -Leaf); Sha256=(Get-FileSha256 $jar); Modified=(Get-Item $jar).LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss') } }
}
$hashCsv | Export-Csv -NoTypeInformation -Path (Join-Path $script:LogDir 'candidate-jar-sha256.csv')
$hashCsv | Format-Table -AutoSize | Out-Host

# every isolated server must be gone before the harness returns
$leftover = Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
  Where-Object { $_.CommandLine -and $_.CommandLine -like "*$script:WorkRoot*" }
if ($leftover) { $leftover | ForEach-Object { Write-Warning "leftover smoke java pid=$($_.ProcessId)" } } else { Write-Step 'no isolated smoke java processes left' }
Write-Step "evidence written under $script:LogDir"
