param([Parameter(Mandatory = $true)][string]$Jdk, [Parameter(Mandatory = $true)][string]$ApiJar)
$ErrorActionPreference = 'Stop'
$railwayRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$classes = Join-Path $railwayRoot 'build\server-recovery-probe-classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$classpath = $ApiJar + ';' + (Join-Path $railwayRoot 'build\libs\railway-0.4.0.jar')
& (Join-Path $Jdk 'bin\javac.exe') --release 17 -proc:none -encoding UTF-8 -cp $classpath -d $classes (Join-Path $PSScriptRoot 'ServerRecoveryProbe.java')
if ($LASTEXITCODE -ne 0) { throw 'Server recovery probe compilation failed' }
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'plugin.yml') -Destination $classes
& (Join-Path $Jdk 'bin\jar.exe') --create --file (Join-Path $railwayRoot 'build\server-recovery-probe.jar') -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Server recovery probe packaging failed' }
