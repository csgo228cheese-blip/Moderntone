"""Cross-check the exact JARs exercised by smoke-polymc and emit a public, path-free report."""
from argparse import ArgumentParser
from hashlib import sha256
from json import loads
from pathlib import Path
from zipfile import ZipFile
import re

ROOT = Path(__file__).resolve().parents[1]
VERSIONS = ("26.3", "26.2", "1.21.11")
GAME = ("movement view OK", "PASS routes", "PASS walk", "PASS survival", "PASS terrain", "push OK",
        "tree returned, collected 32 logs", "delayed ore OK", "front row and pickup OK",
        "zombie retreat OK resumed goal", "skeleton response OK", "creeper foot cover OK",
        "deep swim OK", "shield OK", "dense stone OK", "bridge OK", "slime OK")
PLANNING = ("tunnel seal and alternate dig OK", "stepped descent OK", "jump pickup OK", "cut pickup OK",
            "tunnel defence OK", "spawner detour OK", "group escape OK", "incident history OK",
            "recovered supports OK", "irreversible placement rejected OK")
EXTENDED = PLANNING + ("short steps OK", "movement view OK", "PASS extended", "vein OK", "route preview", "obstacles S-turns OK", "shulker put and take OK",
            "shield impact OK phase=29", "shield impact OK phase=30", "shield impact OK phase=31",
            "lumber OK", "escape OK", "push inaccessible OK", "push activity stop OK",
            "push detour OK", "offhand bridge OK", "tool selection OK phase=38",
            "tool selection OK phase=39", "slime OK", *(f"sprint phase={n}" for n in range(40,45)))

def require(condition, message):
    if not condition:
        raise ValueError(message)

def verify(version, prefix, suite):
    require(version in VERSIONS and re.fullmatch("[a-f0-9]{6,32}", prefix), "Invalid version or run ID")
    run, = (ROOT / ".gradle/smoke").glob(prefix + "*")
    log = (run / "out.txt").read_text(encoding="utf8", errors="replace")
    require(not list((run / "crash-reports").glob("*.txt")), f"Crash in {prefix}")
    require("SMOKE PASS title screen" in log and "SMOKE push FAILED" not in log, f"Probe failed in {prefix}")
    jar, = (run / "mods").glob("moderntone*.jar")
    with ZipFile(jar) as archive:
        meta = loads(archive.read("fabric.mod.json"))
        require(meta["depends"]["minecraft"] in (version,[version]), f"Wrong version in {prefix}")
        require(meta["id"]=="baritone-meteor", "Unexpected mod ID")
        for cls in ("expedition/IncidentHistory", "expedition/EscapePlan", "process/WorkSequence", "process/AccessPlan", "expedition/MeleeBypass", "expedition/Backpack", "pathing/path/SprintTravel", "process/PushRoute"):
            require("baritone/" + cls + ".class" in archive.namelist(), "Missing " + cls)
    markers = {"game": GAME, "extended": EXTENDED, "profile": ()}[suite]
    for marker in markers:
        require("SMOKE " + marker in log, f"Missing {marker} in {prefix}")
    if suite in ("game","extended"):
        require(log.count("SMOKE slime OK")==3, "Expected three pursuit trials")
        for warning in ("Нет пути к предмету", "Нет подтверждения подбора", "Не удалось подобрать предметы"):
            require(warning not in log, f"Unresolved pickup in {prefix}")
    if suite=="extended":
        require("источников 3." in log, "Did not observe all three summoning blocks")
        require(log.count("SMOKE push detour OK")==3, "Expected three collision trials")
        require("-Dmoderntone.startPhase=26" in (run/"launch.args").read_text(), "Partial extended run")
    if suite=="profile":
        require("meteor-client " in log, "Missing Meteor Client")
        require("SMOKE optional elytra backend loaded=true" in log, "Elytra library unavailable")
    metrics = PLANNING + ("straight d=", "delayed ore OK", "full inventory and instant mining OK",
               "partial stack OK", "short steps OK", "optional elytra", "movement view OK", "vein OK", "cruise ticks=", "oblique ticks=", "descent samples=", "zombie retreat OK",
               "obstacles S-turns OK", "push detour OK", "slime OK", "sprint phase=", "shield impact OK")
    lines = [line.split("SMOKE ",1)[1] for line in log.splitlines()
             if "SMOKE " in line and line.split("SMOKE ",1)[1].startswith(metrics)]
    if suite=="extended":
        pitches=[float(x) for x in re.findall(r"SMOKE descent t=.*?pitch=([0-9.]+)",log)]
        require(len(pitches)>15 and max(pitches)<=38, "Invalid descent trace")
        lines.append(f"stepped descent samples={len(pitches)} maxPitch={max(pitches):.2f}")
    return jar.name, sha256(jar.read_bytes()).hexdigest(), lines

def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--startup-failure", action="append", default=[], help="Isolated pre-menu termination ID to report alongside successful launches")
    parser.add_argument("runs", nargs="+", help="version,suite,run-id (game, extended or profile)")
    checked = {}
    report = []
    args=parser.parse_args()
    for entry in args.runs:
        version, suite, prefix = entry.split(",")
        name, digest, lines = verify(version, prefix, suite)
        require((version,suite) not in checked, "Duplicate suite")
        checked[version,suite]=(name,digest)
        if suite=="game":
            report += ["", name, "SHA-256 " + digest]
        report += [f"{version} / {suite} PASS", *lines]
    for version in VERSIONS:
        name,digest=checked[version,"game"]
        require(all(value==(name,digest) for (v,_),value in checked.items() if v==version),
                f"Different binaries in runs for {version}")
        artifact=ROOT/"dist"/name
        require(sha256(artifact.read_bytes()).hexdigest()==digest, f"Distribution differs for {version}")
    require(("26.3","profile") in checked and ("26.3","extended") in checked, "Missing 26.3 checks")
    print("Moderntone Fabric / isolated Minecraft clients")
    print("game = movement, mining, survival, terrain and pursuit")
    print("extended = navigation, inventory, defence, lumber, push, sprint, pursuit, temporary supports, pickup, tunnels, spawners, descent and incidents")
    print("profile = title screen, commands and optional elytra backend with Meteor")
    for attempt,prefix in enumerate(args.startup_failure,1):
        require(re.fullmatch("[a-f0-9]{6,32}",prefix), "Invalid startup failure ID")
        run, = (ROOT / ".gradle/smoke").glob(prefix + "*")
        jar, = (run / "mods").glob("moderntone*.jar")
        require("SMOKE PASS title screen" not in (run/"out.txt").read_text(encoding="utf8",errors="replace"), "Unexpected startup success")
        require((jar.name,sha256(jar.read_bytes()).hexdigest()) in checked.values(), "Unrelated JAR in failed launch")
        report += ["", f"{jar.name} / additional attempt {attempt} ended before title-screen check. Cause undetermined."]
    print(*report, sep="\n")

if __name__=="__main__":
    main()
