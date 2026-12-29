#!/usr/bin/env python3
"""Check that what a touch sets going is known to the button touched.

A screen launches its work on rememberWorkScope() (core/ui/Work.kt): the button then waits by
itself, shows it once it lasts, and ignores a second touch meanwhile. A plain coroutine scope
launches the same work without a sign on the screen, and a second touch writes twice.

Refused under app/src/main/java: rememberCoroutineScope() anywhere but in ALLOWED, whose files
launch only a movement (a scroll), and in Work.kt itself.

Usage:
    ./scripts/check_touch_work.py           list the scopes a button knows nothing of
"""

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCES = ROOT / "app" / "src" / "main" / "java" / "app" / "treelune"

# The files whose scope moves something on the screen, and does nothing else
ALLOWED = {
    "core/ui/Work.kt": "the work scope itself",
    "core/ui/screens/MainScreen.kt": "back to top, a scroll",
    "core/drawing/diagram/DiagramView.kt": "a scroll to the other end of an arrow",
}


def main():
    found, seen = [], set()
    for path in sorted(SOURCES.rglob("*.kt")):
        name = path.relative_to(SOURCES).as_posix()
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if "rememberCoroutineScope()" not in line or line.lstrip().startswith(("//", "*", "/*")):
                continue
            if name in ALLOWED:
                seen.add(name)
            else:
                found.append(f"{name}:{number}: {line.strip()}")
    for name in sorted(ALLOWED.keys() - seen):
        found.append(f"{name}: allowed ({ALLOWED[name]}), but has no such scope left: take it out of ALLOWED")
    if found:
        print("A touch's work launched where its button does not know it (rememberWorkScope, core/ui/Work.kt):")
        print("\n".join("  " + line for line in found))
        return 1
    print("What a touch sets going is known to its button.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
