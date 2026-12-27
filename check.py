"""Check the distributable client jar without running Minecraft."""
import argparse
import json
from pathlib import Path
import struct
from zipfile import ZipFile


def check(condition, message):
    if not condition:
        raise ValueError(message)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    args = parser.parse_args()
    with ZipFile(args.jar) as jar:
        check(jar.testzip() is None, "Bad ZIP")
        files = set(jar.namelist())
        mod = json.loads(jar.read("fabric.mod.json"))
        check(mod["id"] == "double_sided_glass", "Wrong id")
        check(mod["environment"] == "client" and set(mod["entrypoints"]) == {"client"}, "Client only")
        check(set(mod["depends"]) == {"java", "fabricloader", "fabric-api", "minecraft"}, "Unexpected dependency")
        entry = mod["entrypoints"]["client"][0].replace(".", "/") + ".class"
        check(entry in files and mod["license"] == "MIT" and "LICENSE" in files, "Missing entry or license")
        icon = "assets/double_sided_glass/icon.png"
        check(mod.get("icon") == icon and icon in files, "Missing mod icon")
        png = jar.read(icon)
        check(png.startswith(b"\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR")
              and struct.unpack_from(">II", png, 16) == (256, 256), "Expected a 256px square PNG")
        check(not any(p.startswith(("data/", "net/", "com/")) or p.endswith(("Checks.class", ".jar", ".java"))
                      for p in files), "Unexpected data or dependencies")
        atlas = "assets/minecraft/atlases/blocks.json"
        check({f for f in files if f.startswith("assets/minecraft/")} == {atlas}, "Overriding vanilla resources")
        check(json.loads(jar.read(atlas)) == {"sources": [{"type": "double_sided_glass:connected"}]},
              "Wrong atlas extension")
        languages = [json.loads(jar.read(f"assets/double_sided_glass/lang/{locale}.json"))
                     for locale in ("zh_cn", "en_us")]
        check(languages[0].keys() == languages[1].keys(), "Mismatched translation keys")
        for code in ("toggle", "style"):
            check(f"key.double_sided_glass.{code}" in languages[0], "Missing key label")
        for msg in ("on", "off", "auto", "grid", "connected", "unsaved", "continuity"):
            check(f"message.double_sided_glass.{msg}" in languages[0], f"Missing label: {msg}")
        print("PASS: client metadata, entry point, icon, license, block atlas source, languages and dependency boundary")


if __name__ == "__main__":
    main()
