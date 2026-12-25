param([string]$Jdk = $env:JAVA_HOME, [string[]]$Tasks = @(':test', ':fabric:remapJar'))
$ErrorActionPreference = 'Stop'
$original = $env:JAVA_HOME
Push-Location "$PSScriptRoot/.."
try {
    $choices = @($Jdk) + @(Get-ChildItem "$env:ProgramFiles/Java/jdk-21*" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
    $env:JAVA_HOME = $choices | Where-Object {
        $_ -and (Test-Path "$_/bin/javac.exe") -and (Select-String -Quiet -Path "$_/release" -Pattern '^JAVA_VERSION="21[."]')
    } | Select-Object -First 1
    if (!$env:JAVA_HOME) { throw 'Specify a JDK 21 directory with -Jdk' }
    & .\gradlew.bat --console=plain @Tasks
    if ($LASTEXITCODE) { throw "Gradle failed ($LASTEXITCODE)" }
} finally {
    $env:JAVA_HOME = $original
    Pop-Location
}
