#!/usr/bin/env python3
"""List, before a push, what the commits to push may say of the user's own life.

The repository is public, and the app is tried on real data: a note of the TODO, a design, a
commit message may name a person, a zone, a tool, a habit of the user's. Gone from the file, it
stays readable in the history, so every line the commits add is looked at, not the files as
they are.

The words looked for come from the notes on the user's own setup, MY_SETUP.md, and on the setups of
others, SETUP_*.md, which git does not follow: their names (a capital inside a sentence, a text
between « ») that the pushed repository does not already hold. This finds candidates, it does not
judge them, and misses what those notes do not name: the added lines of TODO.md and docs/design/
are read by eye too (--lines prints them).

Usage:
    ./scripts/check_personal.py            the candidates, where and in which commit
    ./scripts/check_personal.py --lines    every line added to TODO.md and docs/design/, once each
"""

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NOTES = [path for path in (ROOT / "MY_SETUP.md", *sorted(ROOT.glob("SETUP_*.md"))) if path.exists()]
PUSHED = "origin/develop"
NAME = r"[A-ZÉÈÀ][a-zéèêëàâçîïôûù-]{3,}"
DESIGN = ["TODO.md", "docs/design"]


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True, errors="replace").stdout


def git_holds(text):
    """Whether the pushed repository already holds [text]."""
    return subprocess.run(["git", "grep", "-qF", "-e", text, PUSHED], cwd=ROOT).returncode == 0


def added(paths):
    """Each line the commits to push add under [paths], with its commit and its file."""
    commit = path = ""
    for line in git("log", "-p", "--no-color", "--format=commit %h", f"{PUSHED}..HEAD", "--", *paths).splitlines():
        if line.startswith("commit "):
            commit = line.split()[1]
        elif line.startswith("+++ "):
            path = line[4:].removeprefix("b/")
        elif line.startswith("+"):
            yield commit, path, line[1:]


def main():
    if "--lines" in sys.argv[1:]:
        seen = set()
        for commit, path, line in added(DESIGN):
            if line.strip() and line not in seen:
                seen.add(line)
                print(f"{commit} {path}: {line}")
        return 0
    if not NOTES:
        print("No setup notes here: nothing to look for. Read the lines by eye (--lines).")
        return 1
    notes = "\n".join(path.read_text(encoding="utf-8") for path in NOTES)
    known = set(git("grep", "-hoE", "[[:upper:]][[:lower:]-]{3,}", PUSHED).split())
    words = set(re.findall(rf"(?<=[a-zéèà,'’(] ){NAME}", notes)) - known
    quoted = {text for text in re.findall(r"« ([^»]{4,40}) »", notes) if text[0].isupper()}
    words |= {text for text in quoted if text not in known and not git_holds(text)}
    if not words:
        return 0
    pattern = re.compile(r"(?<!\w)(" + "|".join(re.escape(word) for word in sorted(words, key=len, reverse=True)) + r")(?!\w)")
    found = 0
    for commit, path, line in added([".", ":!app/src/main/res"]):
        for word in sorted(set(pattern.findall(line))):
            found += 1
            print(f"{commit} {path}: {word}: {line.strip()[:160]}")
    for entry in git("log", "--format=%h %s %b%x00", f"{PUSHED}..HEAD").split("\0"):
        for word in sorted(set(pattern.findall(entry))):
            found += 1
            print(f"{entry.split()[0]} message: {word}")
    print(f"{found} candidate(s) to judge; then read what the notes do not name: ./scripts/check_personal.py --lines")
    return 0


if __name__ == "__main__":
    sys.exit(main())
