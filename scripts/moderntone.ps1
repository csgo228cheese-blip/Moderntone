param([string]$Jdk = $env:JAVA_HOME, [string[]]$Tasks = @(':test', ':remapJar'), [switch]$CheckLaunch)
$ErrorActionPreference = 'Stop'
$original = $env:JAVA_HOME
Push-Location "$PSScriptRoot/.."
try {
    $choices = @($Jdk) + @(Get-ChildItem "$env:ProgramFiles/Java/jdk-21*" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
    $env:JAVA_HOME = $choices | Where-Object {
        $_ -and (Test-Path "$_/bin/javac.exe") -and (Select-String -Quiet -Path "$_/release" -Pattern '^JAVA_VERSION="21[."]')
    } | Select-Object -First 1
    if (!$env:JAVA_HOME) { throw 'Specify a JDK 21 directory with -Jdk' }
    & .\scripts\loom\gradlew.bat -p scripts/loom --console=plain @Tasks
    if ($LASTEXITCODE) { throw "Gradle failed ($LASTEXITCODE)" }
    if ($CheckLaunch) {
        if ($Tasks -notcontains ':remapJar') { throw 'Launch checks require :remapJar' }
        $jar = (Get-Item 'scripts/loom/build/libs/moderntone-fabric-1.21.11-SNAPSHOT.jar').FullName
        $hash = (Get-FileHash -LiteralPath $jar).Hash
        & "$PSScriptRoot/smoke-polymc.ps1" -Jar $jar -Minimal -Walk
        & "$PSScriptRoot/smoke-polymc.ps1" -Jar $jar
        if ((Get-FileHash -LiteralPath $jar).Hash -ne $hash) { throw 'JAR changed during launch checks' }
        New-Item -ItemType Directory -Force dist | Out-Null
        Copy-Item -LiteralPath $jar -Destination dist
    }
} finally {
    $env:JAVA_HOME = $original
    Pop-Location
}
