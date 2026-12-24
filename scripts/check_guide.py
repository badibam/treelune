#!/usr/bin/env python3
"""Check the Guide's chapters (assets/guide/chapters.json) against the code they name.

A tutorial waits for operations and sends the user to places: an operation renamed, a place
gone, a text forgotten, and the step never ends, with nothing else in the build to say so. For
each chapter and step:

- an operation waited for is `resource.operation`, the resource registered (ServiceRegistry)
  and the operation answered by its service (a `"operation" ->` branch in its file);
- a message waited for says what it carries as MessageWait names it (GuideChapters.kt);
- an origin is a Source;
- a place's address begins with a kind Place.of reads, a name in braces kept by an earlier step;
- every text the Guide reads by name exists in English and in French (guide.xml, guide-fr.xml):
  a chapter's title and introduction, a tutorial's end, each step's goal and explanation, a read
  chapter's body ("text": true);
- every demo id a step names, in its place or in what it waits for, or a read chapter shows ("see"), is a zone, a tool or a Task
  the demo installs (assets/demo/structure.json), and a tool's or a Task's place names the zone
  the demo puts it in:
  the demo rewritten, a tutorial would send the user to a place that is not there;
- the Guide's texts, and the tool types' (guide_text, guide_screen, which the AI reads), keep
  to its markup (core/markup/Markup.kt): an icon only as `{name}` at the head of a list line, a name of the
  icon vocabulary (assets/icons/lucide/pack.json), and no brace anywhere else;

Usage:
    ./scripts/check_guide.py
"""

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CHAPTERS = ROOT / "app" / "src" / "main" / "assets" / "guide" / "chapters.json"
CORE = ROOT / "app" / "src" / "main" / "java" / "app" / "treelune" / "core"
REGISTRY = CORE / "coordinator" / "ServiceRegistry.kt"
PLACE = CORE / "navigation" / "Place.kt"
SOURCE = CORE / "coordinator" / "Source.kt"
GUIDE_CHAPTERS = CORE / "guide" / "GuideChapters.kt"
TEXTS = {"English": CORE / "strings" / "sources" / "guide.xml", "French": CORE / "strings" / "sources" / "guide-fr.xml"}
SOURCES = ROOT / "app" / "src" / "main" / "java"
DEMO = ROOT / "app" / "src" / "main" / "assets" / "demo" / "structure.json"
DEMO_ID = re.compile(r"demo-[a-z0-9-]+")

KEPT = re.compile(r"\{([a-z_]+)\}")
ICONS = ROOT / "app" / "src" / "main" / "assets" / "icons" / "lucide" / "pack.json"
TOOLS = CORE.parent / "tools"
TOOL_TEXTS = ("usage", "guide_text", "guide_screen")
LIST_ICON = re.compile(r"^- \{([a-z0-9-]+)\} ")


def markup_problems(where, text, icons):
    """What breaks the Guide's markup in one text, as its XML source writes it."""
    found = []
    for line in text.replace("\\n", "\n").split("\n"):
        line = line.strip()
        head = LIST_ICON.match(line)
        if head and head.group(1) not in icons:
            found.append(f"{where}: no icon '{head.group(1)}'")
        rest = line[head.end():] if head else line
        if "{" in rest or "}" in rest:
            found.append(f"{where}: a brace outside the head of a list line: « {line} »")
    return found


def services():
    """Each registered resource and the file of its service."""
    registry = REGISTRY.read_text(encoding="utf-8")
    found = {}
    for resource, cls in re.findall(r'"([a-z_]+)" to ::(\w+)', registry):
        files = [p for p in SOURCES.rglob("*.kt") if re.search(rf"\bclass {cls}\b", p.read_text(encoding="utf-8"))]
        found[resource] = files[0] if files else None
    # A tool type's own service answers under its folder's name
    for path in sorted(TOOLS.glob("*/*Service.kt")):
        found.setdefault(path.parent.name, path)
    return found


def main():
    chapters = json.loads(CHAPTERS.read_text(encoding="utf-8"))["chapters"]
    registered = services()
    kinds = set(re.findall(r'^\s+"([a-z_]+)" ->', PLACE.read_text(encoding="utf-8"), re.M))
    enum = re.search(r"enum class MessageWait\(.*?\n\}", GUIDE_CHAPTERS.read_text(encoding="utf-8"), re.S).group(0)
    message_waits = set(re.findall(r'^\s+[A-Z_]+\("([a-z_]+)"\)', enum, re.M))
    origins = set(re.findall(r"^\s+([A-Z]+),?$", SOURCE.read_text(encoding="utf-8"), re.M))
    texts = {lang: set(re.findall(r'<string name="([^"]+)"', path.read_text(encoding="utf-8"))) for lang, path in TEXTS.items()}
    demo = json.loads(DEMO.read_text(encoding="utf-8"))
    demo_zones = {z["id"] for z in demo["zones"]}
    demo_tools = {t["id"]: t["zone_id"] for t in demo["tools"]}
    demo_tasks = {t["id"]: t["zone_id"] for t in demo["tasks"]}
    demo_readouts = {r["id"]: r["zone_id"] for r in demo.get("readouts", [])}
    demo_routines = {r["id"]: r["zone_id"] for r in demo["routines"]}
    demo_runs = {r["past_run"]["id"] for r in demo["routines"] if "past_run" in r}
    problems = []

    icons = {icon["name"] for icon in json.loads(ICONS.read_text(encoding="utf-8"))["icons"]}
    sources = list(TEXTS.values()) + sorted(TOOLS.glob("*/strings*.xml"))
    for path in sources:
        for key, text in re.findall(r'<string name="([^"]+)">(.*?)</string>', path.read_text(encoding="utf-8"), re.S):
            if path in TEXTS.values() or key in TOOL_TEXTS:
                problems += markup_problems(f"{path.relative_to(ROOT)} {key}", text, icons)

    for chapter in chapters:
        cid = chapter["id"]
        keys = [f"guide_{cid}_title", f"guide_{cid}_intro"]
        kept = set()
        shown = [{"kind": "read", "target": chapter["see"]}] if "see" in chapter else []
        for n, step in enumerate(shown + chapter["steps"], start=1 - len(shown)):
            where = f"{cid}, step {n}" if n else f"{cid}, the place it shows"
            if n: keys += [f"guide_{cid}_{n}_goal", f"guide_{cid}_{n}_text"]
            target = step.get("target")
            named = [target or ""] + list((step.get("await") or {}).get("params", {}).values())
            for demo_id in (i for text in named for i in DEMO_ID.findall(text)):
                if demo_id not in demo_zones and demo_id not in demo_tools and demo_id not in demo_tasks and demo_id not in demo_readouts and demo_id not in demo_routines and demo_id not in demo_runs:
                    problems.append(f"{where}: '{demo_id}' is no zone, tool, Task, readout, routine or run of the demo")
            # A tool's place and a Task's end on their zone; a Task's run's on its Task, then its zone
            placed = {"tool": demo_tools, "task": demo_tasks, "task_run": demo_tasks, "routine": demo_routines}
            if target is not None and target.split("/")[0] in placed:
                parts = target.split("/")
                owner, zone = parts[-2], parts[-1]
                where_put = placed[parts[0]]
                if owner in where_put and where_put[owner] != zone:
                    problems.append(f"{where}: the demo puts '{owner}' in '{where_put[owner]}', not '{zone}'")
            if target is not None:
                if target.split("/")[0] not in kinds:
                    problems.append(f"{where}: no place of kind '{target.split('/')[0]}'")
                for name in KEPT.findall(target):
                    if name not in kept:
                        problems.append(f"{where}: '{{{name}}}' kept by no earlier step")
            wait = step.get("await")
            if (step["kind"] == "do") != (wait is not None):
                problems.append(f"{where}: a do step waits for an operation or a message, and only it")
            if wait and "message" in wait:
                if wait["message"] not in message_waits:
                    problems.append(f"{where}: no message wait '{wait['message']}'")
            elif wait:
                resource, _, operation = wait["operation"].partition(".")
                service = registered.get(resource)
                if resource not in registered:
                    problems.append(f"{where}: no service for resource '{resource}'")
                elif service is None or f'"{operation}" ->' not in service.read_text(encoding="utf-8"):
                    problems.append(f"{where}: '{resource}' answers no operation '{operation}'")
                if wait["origin"] not in origins:
                    problems.append(f"{where}: no origin '{wait['origin']}'")
                for value in wait.get("params", {}).values():
                    for name in KEPT.findall(value):
                        if name not in kept:
                            problems.append(f"{where}: '{{{name}}}' kept by no earlier step")
            kept |= set(step.get("keep", {}).keys())
        if chapter["steps"]:
            keys.append(f"guide_{cid}_outro")
        if chapter.get("text"):
            if chapter["steps"]:
                problems.append(f"{cid}: a read chapter has no steps")
            keys.append(f"guide_{cid}_body")
        for lang, have in texts.items():
            for key in keys:
                if key not in have:
                    problems.append(f"{cid}: no {lang} text '{key}'")

    for problem in problems:
        print(problem)
    if problems:
        print(f"{len(problems)} problem(s) in the Guide's chapters")
        return 1
    print(f"The Guide's {len(chapters)} chapters agree with the code.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
