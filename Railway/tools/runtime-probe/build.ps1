param(
    [Parameter(Mandatory = $true)][string]$TestServer,
    # Optional frozen candidate jar. Defaults to the 2026-10-17 frozen copy when present so a
    # concurrent source rebuild cannot change what the probe was compiled against.
    [string]$RailwayJar,
    # Copy the built probe jar into the (stopped) test server's plugins directory.
    [switch]$Deploy
)
$ErrorActionPreference = 'Stop'
$probeRoot = $PSScriptRoot
$railwayRoot = [System.IO.Path]::GetFullPath((Join-Path $probeRoot '..\..'))
if (-not $RailwayJar) {
    $frozen = Join-Path $railwayRoot 'build\verification-2026-10-17\railway-0.4.0.jar'
    $RailwayJar = if (Test-Path $frozen) { $frozen } else { Join-Path $railwayRoot 'build\libs\railway-0.4.0.jar' }
}
$RailwayJar = [System.IO.Path]::GetFullPath($RailwayJar)
if (-not (Test-Path $RailwayJar)) { throw "Railway candidate jar not found: $RailwayJar" }
$classRoot = Join-Path $railwayRoot 'build\runtime-probe-classes'
$probeJar = Join-Path $railwayRoot 'build\runtime-probe.jar'
if (Test-Path $classRoot) { Remove-Item -LiteralPath $classRoot -Recurse -Force }
New-Item -ItemType Directory -Path $classRoot -Force | Out-Null
$probeClasspath = ((Get-ChildItem (Join-Path $TestServer 'libraries') -Recurse -Filter '*.jar' | ForEach-Object FullName) + $RailwayJar + (Join-Path $TestServer 'plugins\Vault_cmi.jar')) -join ';'
$oldErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& (Join-Path $TestServer 'jdk-25.0.2\bin\javac.exe') -encoding UTF-8 -cp $probeClasspath -d $classRoot (Get-ChildItem -LiteralPath $probeRoot -Filter '*.java' | ForEach-Object FullName) 2>&1 | Write-Host
$javaExit = $LASTEXITCODE
$ErrorActionPreference = $oldErrorAction
if ($javaExit -ne 0) { throw 'Probe compilation failed' }
Copy-Item -LiteralPath (Join-Path $probeRoot 'plugin.yml') -Destination $classRoot
if (Test-Path $probeJar) { Remove-Item -LiteralPath $probeJar -Force }
& (Join-Path $TestServer 'jdk-25.0.2\bin\jar.exe') --create --file $probeJar -C $classRoot .
if ($LASTEXITCODE -ne 0) { throw 'Probe packaging failed' }
Write-Host ('Railway candidate compiled against: {0}' -f $RailwayJar)
Write-Host ('Railway SHA-256: {0}' -f (Get-FileHash -LiteralPath $RailwayJar -Algorithm SHA256).Hash)
Write-Host ('Probe jar: {0} SHA-256: {1}' -f $probeJar, (Get-FileHash -LiteralPath $probeJar -Algorithm SHA256).Hash)
if ($Deploy) {
    $target = Join-Path $TestServer 'plugins\RailwayRuntimeProbe.jar'
    Copy-Item -LiteralPath $probeJar -Destination $target -Force
    Write-Host ('Deployed probe to: {0}' -f $target)
}
# The probe is a test fixture. Never package it into Railway's release jar.
