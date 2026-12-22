param([Parameter(Mandatory = $true)][string]$TestServer, [Parameter(Mandatory = $true)][string]$Jdk)
$ErrorActionPreference = 'Stop'
$probeRoot = $PSScriptRoot
$railwayRoot = [IO.Path]::GetFullPath((Join-Path $probeRoot '..\..'))
$classes = Join-Path $railwayRoot 'build\folia-probe-classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$candidate = Join-Path $railwayRoot 'build\libs\railway-0.4.0.jar'
$classpath = ((Get-ChildItem (Join-Path $TestServer 'libraries') -Recurse -Filter '*.jar' | ForEach-Object FullName) + $candidate) -join ';'
& (Join-Path $Jdk 'bin\javac.exe') -encoding UTF-8 -cp $classpath -d $classes (Join-Path $probeRoot 'FoliaTransportProbe.java')
if ($LASTEXITCODE -ne 0) { throw 'Folia probe compilation failed' }
Copy-Item -LiteralPath (Join-Path $probeRoot 'plugin.yml') -Destination $classes
$probeJar = Join-Path $railwayRoot 'build\folia-transport-probe.jar'
Copy-Item -LiteralPath $candidate -Destination $probeJar
& (Join-Path $Jdk 'bin\jar.exe') --update --file $probeJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Folia probe packaging failed' }
# Test-only combined jar: its descriptor enables the probe, never Railway's service lifecycle.
