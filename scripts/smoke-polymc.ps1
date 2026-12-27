param(
    [Parameter(Mandatory,ParameterSetName='Mod')][string]$Jar,
    [Parameter(Mandatory,ParameterSetName='Baseline')][switch]$Baseline,
    [string]$PolyMC = "$env:APPDATA\PolyMC",
    [string]$Instance = '1.21.11',
    [string]$Jdk,
    [switch]$Minimal,
    [switch]$Walk,
    [switch]$RoutesOnly,
    [switch]$ExtendedOnly,
    [ValidateSet(26,32,36,37,40,45,46,47,49,51,52,54,55,56,57)][int]$StartPhase = 26,
    [switch]$ReuseClient,
    [switch]$GuardOnly,
    [switch]$TerrainOnly,
    [switch]$SpeedMine,
    [switch]$WaterOnly
)
$ErrorActionPreference = 'Stop'
if ($RoutesOnly -or $ExtendedOnly) { $Walk = $true }
if ($Baseline) {
    if ($Walk -or $SpeedMine -or $TerrainOnly -or $GuardOnly -or $WaterOnly) { throw 'Baseline only checks the unmodified Fabric title screen.' }
    $Minimal = $true
}
$profilePath = Join-Path $PolyMC "instances/$Instance"
$components = (Get-Content -LiteralPath "$profilePath/mmc-pack.json" -Raw | ConvertFrom-Json).components
$mc = ($components | Where-Object uid -EQ 'net.minecraft').version
if ($mc -notin @('1.21.11','26.2','26.3')) { throw "Unsupported version $mc" }
$modern = $mc -ne '1.21.11'
$java = if ($modern) { '25' } else { '21' }
$Jdk = & "$PSScriptRoot/find-jdk.ps1" -Jdk $Jdk -java $java
$gamePath = "$profilePath/minecraft"
if (!(Test-Path -LiteralPath "$gamePath/mods")) { $gamePath = "$profilePath/.minecraft" }
$run = (New-Item -ItemType Directory -Force "$PSScriptRoot/../.gradle/smoke/$([guid]::NewGuid().ToString('N'))").FullName
Write-Host "Isolated client directory $run"
if ($ReuseClient -and !$modern) {
    $loaderVersion = ($components | Where-Object uid -EQ 'net.fabricmc.fabric-loader').version
    $folder = ".fabric/remappedJars/minecraft-1.21.11-$loaderVersion"
    $clientCache = "$profilePath/minecraft/$folder/client-intermediary.jar"
    if (Test-Path -LiteralPath $clientCache) {
        New-Item -ItemType Directory -Force "$run/$folder" | Out-Null
        Copy-Item -LiteralPath $clientCache -Destination "$run/$folder"
    }
}
$classes = New-Item -ItemType Directory "$run/probe"
$mods = New-Item -ItemType Directory "$run/mods"
New-Item -ItemType Directory "$run/shaderpacks" | Out-Null
if ($SpeedMine -and $Minimal) {
    Get-ChildItem -LiteralPath "$gamePath/mods" -File -Filter '*.jar' |
        Where-Object { $_.Name -match '^(meteor-client|fabric-api)-' } | Copy-Item -Destination $mods.FullName
}
if (!$Minimal) {
    # Suppress shader download popups in the disposable profile.
    New-Item -ItemType Directory -Force "$run/config/euphoria_patcher" | Out-Null
    @('[display]', 'doPopUpLogging = false') | Set-Content "$run/config/euphoria_patcher/settings.toml" -Encoding ascii
    Get-ChildItem -LiteralPath "$gamePath/mods" -File -Filter '*.jar' |
        Where-Object { $_.Name -notmatch '^(moderntone|baritone)-' } |
        Copy-Item -Destination $mods.FullName
}
if (!$Baseline) { $testedJar = (Copy-Item -LiteralPath $Jar -Destination $mods.FullName -PassThru).FullName }
$classpath = @($classes.FullName)
function Resolve-PolyMCLibrary([string]$Name) {
    $parts = $Name.Split(':')
    $file = "$($parts[1])-$($parts[2])"
    if ($parts.Length -eq 4) { $file += "-$($parts[3])" }
    return "$PolyMC/libraries/$($parts[0].Replace('.','/'))/$($parts[1])/$($parts[2])/$file.jar"
}
$platforms = @('windows', "windows-$([Runtime.InteropServices.RuntimeInformation]::ProcessArchitecture.ToString().ToLowerInvariant())")
foreach ($component in $components) {
    $uid = $component.uid
    $metadata = Get-Content -LiteralPath "$PolyMC/meta/$uid/$($component.version).json" -Raw | ConvertFrom-Json
    if ($uid -eq 'net.minecraft') {
        $game = Resolve-PolyMCLibrary $metadata.mainJar.name
        $assetIndex = $metadata.assetIndex.id
    }
    foreach ($lib in $metadata.libraries) {
        if ($lib.rules -and !($lib.rules | Where-Object { $_.action -eq 'allow' -and (!$_.os.name -or $_.os.name -in $platforms) })) { continue }
        $path = Resolve-PolyMCLibrary $lib.name
        if (!(Test-Path -LiteralPath $path)) { throw "Missing $path" }
        $classpath += $path
    }
}
if (!$game -or !(Test-Path -LiteralPath $game)) { throw "No local $mc client" }
$classpath += $game
$probe = $PSScriptRoot
if ($modern) {
    $probe = $classes.FullName
    $names = Get-Content "$PSScriptRoot/modern/probe-names.json" -Raw | ConvertFrom-Json -AsHashtable
    foreach ($file in 'SmokeClient.java','SmokeWalk.java') {
        $code = Get-Content "$PSScriptRoot/$file" -Raw
        foreach ($key in $names.Keys) { $code = $code.Replace('"' + $key + '"', '"' + $names[$key] + '"') }
        [IO.File]::WriteAllText("$probe/$file", $code, [Text.UTF8Encoding]::new($false))
    }
}
& "$Jdk/bin/javac.exe" -d $classes.FullName "$probe/SmokeClient.java" "$probe/SmokeWalk.java"
if ($LASTEXITCODE) { throw 'Failed to compile game probe' }
$cp = ($classpath -join ';').Replace('\','/')
$assets = $PolyMC.Replace('\','/') + '/assets'
$launch = @(
    '-Xmx4G -Duser.language=en'
    if ($modern) { '-Dmoderntone.modern=true --enable-native-access=ALL-UNNAMED' }
    if ($Baseline) { '-Dmoderntone.baseline=true' }
    if ($Walk) { '-Dmoderntone.walk=true' }
    if ($RoutesOnly) { '-Dmoderntone.routesOnly=true' }
    if ($ExtendedOnly) { "-Dmoderntone.extendedOnly=true -Dmoderntone.startPhase=$StartPhase" }
    if ($GuardOnly) { '-Dmoderntone.guardOnly=true' }
    if ($WaterOnly) { '-Dmoderntone.waterOnly=true' }
    if ($TerrainOnly -or $WaterOnly) { '-Dmoderntone.terrainOnly=true' }
    if ($SpeedMine) { '-Dmoderntone.speedMine=true' }
    "-cp `"$cp`" SmokeClient"
    "--username SmokeTest --version $mc --gameDir . --assetsDir `"$assets`" --assetIndex $assetIndex"
    '--uuid 00000000000000000000000000000001 --accessToken offline --versionType release --width 854 --height 480'
)
[IO.File]::WriteAllLines("$run/launch.args", [string[]]$launch, [Text.UTF8Encoding]::new($false))
"version:4671`nonboardAccessibility:false`npauseOnLostFocus:false`nmaxFps:45`nrenderDistance:5`nsimulationDistance:5" | Set-Content "$run/options.txt" -Encoding ascii
$client = Start-Process -FilePath "$Jdk/bin/java.exe" -ArgumentList '@launch.args' -WorkingDirectory $run -WindowStyle Hidden -RedirectStandardOutput "$run/out.txt" -RedirectStandardError "$run/err.txt" -PassThru
$timeout = if ($Walk) { 480000 } else { 180000 }
if (!$client.WaitForExit($timeout)) {
    $client.Kill()
    throw "Client test timeout. See $run/out.txt"
}
$expected = if ($Baseline) { 'SMOKE PASS baseline' } elseif ($ExtendedOnly) { 'SMOKE PASS extended' } elseif ($RoutesOnly) { 'SMOKE PASS routes' } elseif ($Walk) { 'SMOKE PASS terrain' } else { 'SMOKE PASS title screen' }
if ($client.ExitCode -ne 0 -or !(Select-String -Quiet -LiteralPath "$run/out.txt" -SimpleMatch $expected) -or (Test-Path "$run/crash-reports/*.txt")) {
    throw "Client did not pass startup check. Exit $($client.ExitCode). See $run/out.txt and $run/err.txt"
}
if ($Baseline) { Write-Host 'Unmodified Fabric title screen OK.'; return }
Write-Host "Minecraft title screen OK. Exit $($client.ExitCode). JAR SHA256 $((Get-FileHash -LiteralPath $testedJar).Hash)"
