param(
    [Parameter(Mandatory = $true)][string]$TestServer,
    [string]$Jdk = 'C:\Users\Angus\Desktop\MC server\test server 26.1.2\jdk-25.0.2'
)
$ErrorActionPreference = 'Stop'
$probeRoot = $PSScriptRoot
$railwayRoot = [System.IO.Path]::GetFullPath((Join-Path $probeRoot '..\..'))
$buildRoot = Join-Path $railwayRoot 'build'
$classes = Join-Path $buildRoot 'folia-economy-probe-classes'
$probeJar = Join-Path $buildRoot 'folia-economy-probe.jar'
$vaultJar = Join-Path $TestServer 'plugins\Vault_cmi.jar'
if (-not (Test-Path $vaultJar)) { throw "Vault jar not found: $vaultJar" }

New-Item -ItemType Directory -Force -Path $classes | Out-Null
Get-ChildItem -LiteralPath $classes -Force | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
$classpath = ((Get-ChildItem (Join-Path $TestServer 'libraries') -Recurse -Filter '*.jar' | ForEach-Object FullName) + $vaultJar) -join ';'

Push-Location $classes
try {
    Copy-Item -LiteralPath (Join-Path $probeRoot 'FoliaEconomyProbe.java') -Destination 'FoliaEconomyProbe.java' -Force
    $argsFile = Join-Path $buildRoot 'folia-economy-javac.args'
    $argsText = "-encoding UTF-8`r`n-cp `"$($classpath -replace '\\','/')`"`r`n-d `"$($classes -replace '\\','/')`"`r`nFoliaEconomyProbe.java"
    [System.IO.File]::WriteAllText($argsFile, $argsText, (New-Object System.Text.UTF8Encoding($false)))
    & cmd /c "`"$(Join-Path $Jdk 'bin\javac.exe')`" @`"$($argsFile -replace '\\','/')`" 2>&1" | Write-Host
    if ($LASTEXITCODE -ne 0) { throw 'Folia economy probe compilation failed' }
    Copy-Item -LiteralPath (Join-Path $probeRoot 'plugin.yml') -Destination 'plugin.yml' -Force
} finally {
    Pop-Location
}
Remove-Item -LiteralPath (Join-Path $classes 'FoliaEconomyProbe.java') -ErrorAction SilentlyContinue
if (Test-Path $probeJar) { Remove-Item -LiteralPath $probeJar -Force }
& (Join-Path $Jdk 'bin\jar.exe') --create --file $probeJar -C $classes .
if ($LASTEXITCODE -ne 0) { throw 'Folia economy probe packaging failed' }
Write-Host ('economy probe: ' + $probeJar + ' sha256=' + (Get-FileHash -LiteralPath $probeJar -Algorithm SHA256).Hash)
