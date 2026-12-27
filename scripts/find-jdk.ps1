param([string]$Jdk, [Parameter(Mandatory)][string]$java)
$temurin = @(Get-ChildItem "$env:LOCALAPPDATA/Programs/Eclipse Adoptium/jdk-$java*", "$env:ProgramFiles/Eclipse Adoptium/jdk-$java*" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
$choices = @($Jdk) + $temurin + @($env:JAVA_HOME) + @(Get-ChildItem "$env:ProgramFiles/Java/jdk-$java*" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
$found = $choices | Where-Object {
    $_ -and (Test-Path "$_/bin/javac.exe") -and (Select-String -Quiet -Path "$_/release" -Pattern ('^JAVA_VERSION="' + $java + '[."]'))
} | Select-Object -First 1
if (!$found) { throw "Specify a JDK $java directory with -Jdk" }
return $found
