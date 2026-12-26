param(
    [Parameter(Mandatory)][string]$Jar,
    [string]$PolyMC = "$env:APPDATA\PolyMC",
    [string]$Instance = '1.21.11',
    [string]$Jdk = $env:JAVA_HOME,
    [switch]$Minimal,
    [switch]$Walk,
    [switch]$ReuseClient,
    [switch]$GuardOnly,
    [switch]$TerrainOnly,
    [switch]$SpeedMine,
    [switch]$WaterOnly
)
$ErrorActionPreference = 'Stop'
$profilePath = Join-Path $PolyMC "instances/$Instance"
$components = (Get-Content -LiteralPath "$profilePath/mmc-pack.json" -Raw | ConvertFrom-Json).components
$run = (New-Item -ItemType Directory -Force "$PSScriptRoot/../.gradle/smoke/$([guid]::NewGuid().ToString('N'))").FullName
Write-Host "Isolated client directory $run"
if ($ReuseClient) {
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
    Get-ChildItem -LiteralPath "$profilePath/minecraft/mods" -File -Filter '*.jar' |
        Where-Object { $_.Name -match '^(meteor-client|fabric-api)-' } | Copy-Item -Destination $mods.FullName
}
if (!$Minimal) {
    # Suppress shader download popups in the disposable profile.
    New-Item -ItemType Directory -Force "$run/config/euphoria_patcher" | Out-Null
    @('[display]', 'doPopUpLogging = false') | Set-Content "$run/config/euphoria_patcher/settings.toml" -Encoding ascii
    Get-ChildItem -LiteralPath "$profilePath/minecraft/mods" -File -Filter '*.jar' |
        Where-Object { $_.Name -notmatch '^(moderntone|baritone)-' } |
        Copy-Item -Destination $mods.FullName
}
Copy-Item -LiteralPath $Jar -Destination $mods.FullName
$classpath = @($classes.FullName)
function Resolve-PolyMCLibrary([string]$Name) {
    $parts = $Name.Split(':')
    $file = "$($parts[1])-$($parts[2])"
    if ($parts.Length -eq 4) { $file += "-$($parts[3])" }
    return "$PolyMC/libraries/$($parts[0].Replace('.','/'))/$($parts[1])/$($parts[2])/$file.jar"
}
foreach ($component in $components) {
    $uid = $component.uid
    $metadata = Get-Content -LiteralPath "$PolyMC/meta/$uid/$($component.version).json" -Raw | ConvertFrom-Json
    if ($uid -eq 'net.minecraft') {
        if ($component.version -ne '1.21.11') { throw 'Expected Minecraft 1.21.11' }
        $game = Resolve-PolyMCLibrary $metadata.mainJar.name
        $assetIndex = $metadata.assetIndex.id
    }
    foreach ($lib in $metadata.libraries) {
        if ($lib.rules -and !($lib.rules | Where-Object { $_.action -eq 'allow' -and $_.os.name -like 'windows*' })) { continue }
        $path = Resolve-PolyMCLibrary $lib.name
        if (!(Test-Path -LiteralPath $path)) { throw "Missing $path" }
        $classpath += $path
    }
}
if (!$game -or !(Test-Path -LiteralPath $game)) { throw 'No local 1.21.11 client' }
$classpath += $game
& "$Jdk/bin/javac.exe" -d $classes.FullName "$PSScriptRoot/SmokeClient.java" "$PSScriptRoot/SmokeWalk.java"
if ($LASTEXITCODE) { throw 'Failed to compile game probe' }
$cp = ($classpath -join ';').Replace('\','/')
$assets = $PolyMC.Replace('\','/') + '/assets'
$launch = @(
    '-Xmx4G -Duser.language=en'
    if ($Walk) { '-Dmoderntone.walk=true' }
    if ($GuardOnly) { '-Dmoderntone.guardOnly=true' }
    if ($WaterOnly) { '-Dmoderntone.waterOnly=true' }
    if ($TerrainOnly -or $WaterOnly) { '-Dmoderntone.terrainOnly=true' }
    if ($SpeedMine) { '-Dmoderntone.speedMine=true' }
    "-cp `"$cp`" SmokeClient"
    "--username SmokeTest --version 1.21.11 --gameDir . --assetsDir `"$assets`" --assetIndex $assetIndex"
    '--uuid 00000000000000000000000000000001 --accessToken offline --versionType release --width 854 --height 480'
)
[IO.File]::WriteAllLines("$run/launch.args", [string[]]$launch, [Text.UTF8Encoding]::new($false))
"version:4671`nonboardAccessibility:false`npauseOnLostFocus:false`nmaxFps:45`nrenderDistance:5`nsimulationDistance:5" | Set-Content "$run/options.txt" -Encoding ascii
$client = Start-Process -FilePath "$Jdk/bin/java.exe" -ArgumentList '@launch.args' -WorkingDirectory $run -WindowStyle Hidden -RedirectStandardOutput "$run/out.txt" -RedirectStandardError "$run/err.txt" -PassThru
if (!$client.WaitForExit(300000)) {
    $client.Kill()
    throw "Title screen timeout. See $run/out.txt"
}
$expected = if ($Walk) { 'SMOKE PASS terrain' } else { 'SMOKE PASS title screen' }
if ($client.ExitCode -ne 0 -or !(Select-String -Quiet -LiteralPath "$run/out.txt" -SimpleMatch $expected) -or (Test-Path "$run/crash-reports/*.txt")) {
    throw "Client did not pass startup check. Exit $($client.ExitCode). See $run/out.txt and $run/err.txt"
}
Write-Host "Minecraft title screen OK. Exit $($client.ExitCode). JAR SHA256 $((Get-FileHash -LiteralPath $Jar).Hash)"
