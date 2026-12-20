#!/usr/bin/env python3
"""Make an icon pack the app imports (Settings › Interface › Icons) from a set of SVG or PNG icons.

A pack is a .zip holding its icons and a pack.json, described in docs/ICON_PACK.md: the pack's id,
name and credit, whether every theme redraws it, the pixel grid it is drawn on, and for each icon
its words and its categories. An icon is an SVG in one ink, or a PNG in its own colours with, beside
it, its optional <name>.dark.png, <name>.tint.png, <name>.dark.tint.png and <name>.mono.png. The app reads each itself and
refuses, saying why, what it does not draw: this script does not judge the drawings.

Each icon's name comes from its file, cleaned as the app cleans it (lower case, every run of other
characters a hyphen). Its words come, in this order, from:

  --lucide DIR    a folder in Lucide's form: <name>.svg beside <name>.json, whose "tags" and
                  "categories" are read (Lucide itself, and the sets that copy its layout);
  --tags FILE     a JSON object, an icon's name to its list of words;
  nothing         the words of its name ("arrow-left" is found by "arrow" and "left").

Adapters for the other free sets (Tabler, Phosphor, Material Symbols, Bootstrap Icons, Font
Awesome) are added once their metadata files are read: none is written from memory.

Usage:
    ./scripts/icon_pack.py DIR --id ID --name NAME [--credit TEXT] [--restyle | --no-restyle] [--pixel N]
                           [--lucide DIR | --tags FILE] [--out FILE.zip]
"""

import argparse
import json
import re
import sys
import zipfile
from pathlib import Path


# What a PNG beside an icon's picture is: its dark version, its tinted part, that of the dark version, its silhouette
PART = re.compile(r"\.(dark\.tint|dark|tint|mono)\.png$", re.IGNORECASE)


def key_of(name):
    """A name as the app's key: lower case, every run of other characters a hyphen."""
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-")


def words_of(name, args, tags):
    if args.lucide:
        meta = Path(args.lucide) / f"{name}.json"
        if meta.exists():
            data = json.loads(meta.read_text(encoding="utf-8"))
            return data.get("tags", []), data.get("categories", [])
    if name in tags:
        return tags[name], []
    return [w for w in name.split("-") if w], []


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("dir", help="the folder of its SVGs and PNGs")
    parser.add_argument("--id", required=True, help="the pack's id, the prefix of its icons' stored names")
    parser.add_argument("--name", required=True)
    parser.add_argument("--credit", default="", help="its licence and author, shown beside it")
    parser.add_argument("--restyle", action=argparse.BooleanOptionalAction,
                        help="every theme redraws its icons, or lays them as drawn; without either, the app tells by the drawings")
    parser.add_argument("--pixel", type=int, help="the pixel grid it is drawn on")
    source = parser.add_mutually_exclusive_group()
    source.add_argument("--lucide", help="a folder in Lucide's form, its <name>.json read")
    source.add_argument("--tags", help="a JSON object, an icon's name to its words")
    parser.add_argument("--out", help="the .zip written, <id>.zip by default")
    args = parser.parse_args()

    pack_id = key_of(args.id)
    if not pack_id or pack_id == "lucide":
        sys.exit("The id must give a key, and not be lucide's")
    tags = json.loads(Path(args.tags).read_text(encoding="utf-8")) if args.tags else {}
    found = sorted(p for p in Path(args.dir).iterdir() if p.suffix.lower() in (".svg", ".png"))
    parts = [p for p in found if PART.search(p.name)]
    drawings = [p for p in found if p not in parts]
    if not drawings:
        sys.exit(f"No SVG nor PNG in {args.dir}")

    icons, names, categories = [], set(), set()
    for drawing in drawings:
        name = key_of(drawing.stem)
        if not name or name in names:
            print(f"left out: {drawing.name} (no name, or one already taken)")
            continue
        names.add(name)
        words, cats = words_of(drawing.stem, args, tags)
        files = {f"{name}{drawing.suffix.lower()}": drawing}
        if drawing.suffix.lower() == ".png":
            for part in parts:
                if key_of(PART.sub("", part.name)) == name:
                    files[f"{name}{PART.search(part.name).group(0).lower()}"] = part
        icons.append({"name": name, "tags": words, "categories": cats, "files": files})
        categories.update(cats)

    used = {p for icon in icons for p in icon["files"].values()}
    for part in parts:
        if part not in used:
            print(f"left out: {part.name} (no picture of its name)")

    pack = {"id": pack_id, "name": args.name, "credit": args.credit}
    if args.restyle is not None:
        pack["restyle"] = args.restyle
    if args.pixel:
        pack["pixel"] = args.pixel
    pack["icons"] = [{k: v for k, v in icon.items() if k != "files"} for icon in icons]
    # A category stands for itself by its first icon
    pack["categories"] = [{"id": c, "icon": next(i["name"] for i in icons if c in i["categories"])} for c in sorted(categories)]

    out = Path(args.out or f"{pack_id}.zip")
    partial = out.with_suffix(out.suffix + ".part")
    with zipfile.ZipFile(partial, "w", zipfile.ZIP_DEFLATED) as zip_file:
        zip_file.writestr("pack.json", json.dumps(pack, ensure_ascii=False, indent=2) + "\n")
        for icon in icons:
            for name, file in icon["files"].items():
                zip_file.writestr(name, file.read_bytes())
    partial.replace(out)
    print(f"{out}: {len(icons)} icons, {len(categories)} categories")
    return 0


if __name__ == "__main__":
    sys.exit(main())
