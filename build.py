"""Offline, deterministic build for Minecraft 26.3 + Fabric. No downloads or game launches."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"


def dependencies(profile: Path, libraries: Path, fabric: Path, tmp: Path):
    """Read an already resolved launcher profile and the API's nested jars."""
    settings = json.loads((profile / (profile.name + ".json")).read_text("utf-8"))
    yield profile / (profile.name + ".jar")
    for lib in settings["libraries"]:
        name = lib["name"].split(":")
        if len(name) != 3 or name[1] not in {
            "fabric-loader", "datafixerupper", "brigadier", "joml", "slf4j-api", "lwjgl",
            "lwjgl-glfw", "guava", "fastutil", "jspecify", "annotations", "gson", "authlib",
        }:
            continue
        group, artifact, version = name
        yield libraries / group.replace(".", "/") / artifact / version / f"{artifact}-{version}.jar"
    with zipfile.ZipFile(fabric) as bundle:
        for name in sorted(bundle.namelist()):
            if name.startswith("META-INF/jars/") and name.endswith(".jar"):
                out = tmp / Path(name).name
                out.write_bytes(bundle.read(name))
                yield out


def run(tool, args, tmp):
    argfile = tmp / "arguments.txt"
    argfile.write_text("".join('"' + str(a).replace("\\", "/") + '"\n' for a in args), encoding="utf-8")
    subprocess.run([str(tool), "@" + str(argfile)], check=True, cwd=tmp)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--instance", required=True, type=Path, help="Resolved 26.3-Fabric instance folder")
    parser.add_argument("--libraries", type=Path, help="Default: <instance>/../../libraries")
    parser.add_argument("--api", type=Path, help="Default: single fabric-api jar in the instance's mods")
    parser.add_argument("--jdk", type=Path, help="JDK 25 bin folder, defaults to PATH")
    args = parser.parse_args()
    profile = args.instance.resolve()
    libraries = args.libraries.resolve() if args.libraries else profile.parents[1] / "libraries"
    if args.api:
        api = args.api.resolve()
    else:
        matches = list((profile / "mods").glob("fabric-api-*.jar"))
        if len(matches) != 1:
            parser.error("Use --api to point to fabric-api-0.170.0+26.3.jar")
        api = matches[0]
    tools = args.jdk.resolve() if args.jdk else Path()
    BUILD.mkdir(exist_ok=True)
    manifest = ROOT / "fabric.mod.json"
    version = json.loads(manifest.read_text(encoding="utf-8"))["version"]
    jar = BUILD / f"double-sided-glass-{version}.jar"
    with tempfile.TemporaryDirectory(dir=BUILD) as work:
        tmp = Path(work)
        cp = list(dependencies(profile, libraries, api, tmp))
        missing = [str(f) for f in cp if not f.is_file()]
        if missing:
            parser.error("Missing launcher dependencies: " + ", ".join(missing))
        classes, tests = tmp / "classes", tmp / "tests"
        sources = sorted((ROOT / "src/main/java").rglob("*.java"))
        options = ["-encoding", "UTF-8", "--release", "25", "-proc:none", "-classpath"]
        run(tools / "javac", [*options, os.pathsep.join(map(str, cp)), "-d", classes, *sources], tmp)
        tests_src = sorted((ROOT / "src/test/java").rglob("*.java"))
        if tests_src:
            path = os.pathsep.join(map(str, [classes, *cp]))
            run(tools / "javac", [*options, path, "-d", tests, *tests_src], tmp)
            run(tools / "java", ["-ea", "-Djava.awt.headless=true", "-cp", os.pathsep.join([str(tests), path]),
                                 "dev.rino.doublesidedglass.Checks"], tmp)
        files = {"fabric.mod.json": manifest, "LICENSE": ROOT / "LICENSE"}
        for folder in (classes, ROOT / "src/main/resources"):
            for p in folder.rglob("*"):
                if p.is_file():
                    files[p.relative_to(folder).as_posix()] = p
        with zipfile.ZipFile(tmp / "mod.jar", "w") as z:
            for name, source in sorted(files.items()):
                data = source.read_bytes()
                if name.endswith(".json"):
                    json.loads(data)
                z.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
        (tmp / "mod.jar").replace(jar)
    print(jar.name, hashlib.sha256(jar.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
