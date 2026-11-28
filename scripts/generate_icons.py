#!/usr/bin/env python3
"""Prepare the built-in icon pack, Lucide, from its copy in third_party/lucide.

The app's icon vocabulary is Lucide's icons and those of the packs the user imports, every one a
monochrome SVG read and drawn by the app (core/icons). Lucide is the pack built in: always there,
its names without a prefix. This script writes it into app/src/main/assets/icons/lucide/, the
same form as an imported pack, and the output is committed -- the build generates nothing, so it
runs on a machine with neither this script's inputs nor Node:

  - <name>.svg, each icon's SVG, its whitespace between tags removed;
  - pack.json: the pack's id and name, its credit, Lucide's version, each icon's name, tags and
    categories, the categories with the icon that stands for each, and the table of former
    names -- every alias Lucide lists, mapped to the name it became;
  - LICENSE, Lucide's, which the ISC license asks to travel with every copy.

Lucide's SVGs are checked here against what the app's reader takes: a single 24x24 viewport
stroked with one style, made of path, circle, ellipse, rect, line, polyline and polygon, with no
transform. An element or attribute outside that set stops the run rather than shipping an icon
the app would refuse, so an update of Lucide that uses something new says so.

Updating Lucide: replace third_party/lucide (icons/, categories/, LICENSE, VERSION), run this
script, commit. It lists the names that disappeared since the last run, since an icon a
zone or a tool stored under such a name now shows as its two first letters -- unless the
name became an alias, in which case the app still finds it.

Usage:
    ./scripts/generate_icons.py
"""

import json
import re
import shutil
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LUCIDE = ROOT / "third_party" / "lucide"
ASSETS = ROOT / "app" / "src" / "main" / "assets" / "icons"
PACK = ASSETS / "lucide"
INDEX = PACK / "pack.json"
SHARED_STRINGS = ROOT / "app" / "src" / "main" / "java" / "app" / "treelune" / "core" / "strings" / "sources" / "shared.xml"

SVG_NS = "{http://www.w3.org/2000/svg}"

# What the root <svg> of every Lucide icon says.
EXPECTED_ROOT = {
    "width": "24", "height": "24", "viewBox": "0 0 24 24", "fill": "none",
    "stroke": "currentColor", "stroke-width": "2",
    "stroke-linecap": "round", "stroke-linejoin": "round",
}

# The attributes each shape may carry. Anything else is a feature this check does not know.
SHAPE_ATTRIBUTES = {
    "path": {"d"},
    "circle": {"cx", "cy", "r"},
    "ellipse": {"cx", "cy", "rx", "ry"},
    "rect": {"x", "y", "width", "height", "rx", "ry"},
    "line": {"x1", "y1", "x2", "y2"},
    "polyline": {"points"},
    "polygon": {"points"},
}


class UnsupportedSvg(Exception):
    pass


def check_svg(svg_file):
    """Fails on what Lucide's SVG holds beyond the set above."""
    root = ET.parse(svg_file).getroot()
    for key, expected in EXPECTED_ROOT.items():
        if root.get(key) != expected:
            raise UnsupportedSvg(f'root {key}="{root.get(key)}", expected "{expected}"')
    for element in root:
        tag = element.tag.replace(SVG_NS, "")
        if tag not in SHAPE_ATTRIBUTES:
            raise UnsupportedSvg(f"element <{tag}>")
        attributes = dict(element.attrib)
        fill = attributes.pop("fill", None)
        if fill not in (None, "currentColor"):
            raise UnsupportedSvg(f'<{tag}> fill="{fill}"')
        unknown = set(attributes) - SHAPE_ATTRIBUTES[tag]
        if unknown:
            raise UnsupportedSvg(f"<{tag}> attribute(s) {sorted(unknown)}")


def minified(svg_file):
    """The SVG with the whitespace between its tags and inside its attributes' layout removed."""
    text = svg_file.read_text(encoding="utf-8")
    text = re.sub(r">\s+<", "><", text.strip())
    return re.sub(r"\s+", " ", text).replace(" />", "/>").replace("< ", "<").replace(" >", ">") + "\n"


def read_lucide():
    """(icons, categories, aliases) from the vendored copy."""
    icons = {}
    aliases = {}
    for meta_file in sorted((LUCIDE / "icons").glob("*.json")):
        name = meta_file.stem
        meta = json.loads(meta_file.read_text(encoding="utf-8"))
        icons[name] = {
            "name": name,
            "tags": meta.get("tags", []),
            "categories": meta.get("categories", []),
        }
        for alias in meta.get("aliases", []):
            former = alias["name"] if isinstance(alias, dict) else alias
            aliases[former] = name
    missing_svg = [name for name in icons if not (LUCIDE / "icons" / f"{name}.svg").exists()]
    if missing_svg:
        raise SystemExit(f"Lucide metadata without an SVG: {missing_svg}")
    categories = []
    for category_file in sorted((LUCIDE / "categories").glob("*.json")):
        meta = json.loads(category_file.read_text(encoding="utf-8"))
        categories.append({"id": category_file.stem, "icon": meta["icon"]})
    return icons, categories, aliases


def check_category_strings(categories):
    """Every category needs a title in the strings system; the locale check does the rest."""
    shared = SHARED_STRINGS.read_text(encoding="utf-8")
    missing = [c["id"] for c in categories if f'name="icon_category_{c["id"].replace("-", "_")}"' not in shared]
    return [f"no string icon_category_{name.replace('-', '_')} in shared.xml" for name in missing]


def main():
    icons, categories, aliases = read_lucide()
    names = set(icons)
    colliding = sorted(set(aliases) & names)
    if colliding:
        raise SystemExit(f"Names both current and former: {colliding}")

    previous = set()
    if INDEX.exists():
        previous = {icon["name"] for icon in json.loads(INDEX.read_text(encoding="utf-8"))["icons"]}

    problems = []
    for name in sorted(names):
        try:
            check_svg(LUCIDE / "icons" / f"{name}.svg")
        except (UnsupportedSvg, ET.ParseError) as error:
            problems.append(f"{name}: {error}")
    problems.extend(check_category_strings(categories))
    if problems:
        for problem in problems:
            print(problem)
        return 1

    # Written beside the pack, then swapped in whole: an interrupted run leaves the old one
    partial = PACK.with_name("lucide.part")
    if partial.exists():
        shutil.rmtree(partial)
    partial.mkdir(parents=True)
    for name in sorted(names):
        (partial / f"{name}.svg").write_text(minified(LUCIDE / "icons" / f"{name}.svg"), encoding="utf-8")
    version = (LUCIDE / "VERSION").read_text(encoding="utf-8").splitlines()[0]
    (partial / "pack.json").write_text(json.dumps({
        "id": "lucide",
        "name": "Lucide",
        "credit": f"{version}, ISC license, https://lucide.dev",
        "version": version,
        "icons": [icons[name] for name in sorted(names)],
        "categories": categories,
        "aliases": dict(sorted(aliases.items())),
    }, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    (partial / "LICENSE").write_text((LUCIDE / "LICENSE").read_text(encoding="utf-8"), encoding="utf-8")
    if PACK.exists():
        shutil.rmtree(PACK)
    partial.rename(PACK)

    print(f"{version}: {len(names)} icons, {len(categories)} categories, {len(aliases)} former names.")
    gone = sorted(previous - names)
    if gone:
        renamed = [f"{name} -> {aliases[name]}" for name in gone if name in aliases]
        lost = [name for name in gone if name not in aliases]
        if renamed:
            print(f"Renamed since the last run, still found through their alias: {', '.join(renamed)}")
        if lost:
            print(f"Gone since the last run, shown as two letters wherever stored: {', '.join(lost)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
