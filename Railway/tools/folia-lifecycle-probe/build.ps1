param(
    [Parameter(Mandatory = $true)][string]$TestServer,
    [Parameter(Mandatory = $true)][string]$RailwayJar,
    [string]$Jdk = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2\jdk-25.0.2',
    [string]$VaultJar = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2\plugins\Vault_cmi.jar'
)
$ErrorActionPreference = 'Stop'
$probeRoot = $PSScriptRoot
$railwayRoot = [System.IO.Path]::GetFullPath((Join-Path $probeRoot '..\..'))
$buildRoot = Join-Path $railwayRoot 'build'
$classes = Join-Path $buildRoot 'folia-lifecycle-probe-classes'
$stage = Join-Path $buildRoot 'folia-lifecycle-stage'
$patchedJar = Join-Path $buildRoot 'folia-lifecycle-candidate.jar'
$probeJar = Join-Path $buildRoot 'folia-lifecycle-probe.jar'
$candidate = [System.IO.Path]::GetFullPath($RailwayJar)
if (-not (Test-Path $candidate)) { throw "candidate jar missing: $candidate" }

New-Item -ItemType Directory -Force -Path $classes, $stage | Out-Null
Get-ChildItem -LiteralPath $classes -Force | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
Get-ChildItem -LiteralPath $stage -Force | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue

$classpath = ((Get-ChildItem (Join-Path $TestServer 'libraries') -Recurse -Filter '*.jar' | ForEach-Object FullName) + $candidate)
if (Test-Path $VaultJar) { $classpath += $VaultJar }
$classpath = $classpath -join ';'
$jdk = $Jdk
& (Join-Path $jdk 'bin\javac.exe') -encoding UTF-8 -cp $classpath -d $classes `
    (Join-Path $probeRoot 'FoliaMetro.java') (Join-Path $probeRoot 'FoliaLifecycleProbe.java')
if ($LASTEXITCODE -ne 0) { throw 'Folia lifecycle probe compilation failed' }

# 1) Patched candidate: same classes, main -> FoliaMetro, folia-supported: true.
Copy-Item -LiteralPath $candidate -Destination $patchedJar -Force
& (Join-Path $jdk 'bin\jar.exe') --update --file $patchedJar -C $classes 'org/cubexmc/railwayprobe/FoliaMetro.class'
if ($LASTEXITCODE -ne 0) { throw 'could not add FoliaMetro to patched candidate' }

Push-Location $stage
try {
    & (Join-Path $jdk 'bin\jar.exe') --extract --file $patchedJar 'plugin.yml'
    if ($LASTEXITCODE -ne 0) { throw 'could not extract candidate plugin.yml' }
    $descriptor = Get-Content -LiteralPath 'plugin.yml' -Raw
    $patchedDescriptor = $descriptor -replace '(?m)^main:\s*org\.cubexmc\.metro\.Metro\s*$', 'main: org.cubexmc.railwayprobe.FoliaMetro' `
        -replace '(?m)^folia-supported:\s*false\s*$', 'folia-supported: true'
    if ($patchedDescriptor -eq $descriptor) { throw 'candidate plugin.yml did not contain the expected main/folia-supported lines' }
    Set-Content -LiteralPath 'plugin.yml' -Value $patchedDescriptor -Encoding utf8
}
finally {
    Pop-Location
}
& (Join-Path $jdk 'bin\jar.exe') --update --file $patchedJar -C $stage 'plugin.yml'
if ($LASTEXITCODE -ne 0) { throw 'could not patch plugin.yml inside candidate jar' }

# 2) Companion probe plugin (FoliaMetro already lives in the patched candidate jar).
Remove-Item -LiteralPath (Join-Path $classes 'org/cubexmc/railwayprobe/FoliaMetro.class') -Force
Copy-Item -LiteralPath (Join-Path $probeRoot 'plugin.yml') -Destination (Join-Path $classes 'plugin.yml') -Force
& (Join-Path $jdk 'bin\jar.exe') --create --file $probeJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Folia lifecycle probe packaging failed' }

Write-Host ('patched candidate: ' + $patchedJar + ' sha256=' + (Get-FileHash -LiteralPath $patchedJar -Algorithm SHA256).Hash)
Write-Host ('probe plugin:      ' + $probeJar + ' sha256=' + (Get-FileHash -LiteralPath $probeJar -Algorithm SHA256).Hash)

