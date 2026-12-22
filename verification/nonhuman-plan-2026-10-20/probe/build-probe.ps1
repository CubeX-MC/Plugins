param([string] $ApiJar = '')
$ErrorActionPreference = 'Stop'
if (-not $ApiJar) {
    $cache = Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1\org.spigotmc\spigot-api\1.18.2-R0.1-SNAPSHOT'
    $ApiJar = (Get-ChildItem -LiteralPath $cache -Recurse -Filter 'spigot-api-1.18.2-R0.1-SNAPSHOT.jar' | Select-Object -First 1).FullName
}
if (-not $ApiJar) { throw 'Pass -ApiJar with a local Spigot 1.18.2 API jar.' }
$output = Join-Path $PSScriptRoot 'build'
New-Item -ItemType Directory -Path $output -Force | Out-Null
& javac --release 17 -encoding UTF-8 -cp $ApiJar -d $output (Join-Path $PSScriptRoot 'FrameworkProbe.java')
if ($LASTEXITCODE -ne 0) { throw 'Probe compilation failed.' }
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'plugin.yml') -Destination $output -Force
& jar "-J-Djava.io.tmpdir=$output" --create --file (Join-Path $output 'CubeXFrameworkProbe.jar') -C $output org -C $output plugin.yml
if ($LASTEXITCODE -ne 0) { throw 'Probe packaging failed.' }
Write-Output (Join-Path $output 'CubeXFrameworkProbe.jar')
