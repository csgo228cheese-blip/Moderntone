param(
    [string]$Jdk,
    [ValidateSet('1.21.11', '26.2', '26.3')][string]$Minecraft = '1.21.11',
    [string]$Instance = $Minecraft,
    [string[]]$Tasks,
    [switch]$CheckLaunch
)
$ErrorActionPreference = 'Stop'
$original = $env:JAVA_HOME
Push-Location "$PSScriptRoot/.."
try {
    $modern = $Minecraft -ne '1.21.11'
    $java = if ($modern) { '25' } else { '21' }
    $build = if ($modern) { 'modern' } else { 'loom' }
    $package = if ($modern) { ':jar' } else { ':remapJar' }
    if (!$Tasks) { $Tasks = @(':test', $package) }
    $extra = @()
    if ($modern) { $extra += "-Pmc=$Minecraft" }
    $env:JAVA_HOME = & "$PSScriptRoot/find-jdk.ps1" -Jdk $Jdk -java $java
    if ($modern) { $extra += "-Porg.gradle.java.installations.paths=$env:JAVA_HOME" }
    & "$PSScriptRoot/$build/gradlew.bat" -p "scripts/$build" --console=plain @extra @Tasks
    if ($LASTEXITCODE) { throw "Gradle failed ($LASTEXITCODE)" }
    if ($CheckLaunch) {
        if ($Tasks -notcontains $package) { throw "Launch checks require $package" }
        $version = if ($modern) { "1.4.0-mc$Minecraft" } else { '1.21.11-SNAPSHOT' }
        $jar = (Get-Item "scripts/$build/build/libs/moderntone-fabric-$version.jar").FullName
        $hash = (Get-FileHash -LiteralPath $jar).Hash
        & "$PSScriptRoot/smoke-polymc.ps1" -Instance $Instance -Jdk $env:JAVA_HOME -Jar $jar -Minimal -Walk
        & "$PSScriptRoot/smoke-polymc.ps1" -Instance $Instance -Jdk $env:JAVA_HOME -Jar $jar -Minimal -ExtendedOnly
        & "$PSScriptRoot/smoke-polymc.ps1" -Instance $Instance -Jdk $env:JAVA_HOME -Jar $jar
        if ((Get-FileHash -LiteralPath $jar).Hash -ne $hash) { throw 'JAR changed during launch checks' }
        New-Item -ItemType Directory -Force dist | Out-Null
        Copy-Item -LiteralPath $jar -Destination dist
    }
} finally {
    $env:JAVA_HOME = $original
    Pop-Location
}
