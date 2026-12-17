#!/usr/bin/env python3
"""Pull the app's automatic backups from the phone over adb, and keep a longer history on the PC.

The app keeps four copies at most in the folder chosen in Settings › Data
(`treelune_auto_<hour|day|week|month>_<date>.zip`, docs/DATA.md, « Automatic backup »). A copy
keeps its date when it moves down a slot, so the PC knows a copy by its date alone and keeps it as
`treelune_<date>.zip`, whatever slot it was in on the phone.

On the PC, the newest copy of each of the 7 latest days, of the 4 latest weeks and of the 6 latest
months that hold a copy: 17 files at most, the oldest about six months old. Days without a copy do
not count, so a month without pulling deletes nothing recent. Only the copies this plan keeps and
the PC lacks are pulled; the others of the folder are deleted.

The folder is ~/Backups/treelune, or BACKUP_DIR in ~/.config/treelune/backup.env.

    pull_backups.py [--dry-run] [--from <phone folder>]
"""

import argparse
import os
import re
import shlex
import subprocess
import sys
import zipfile
from datetime import datetime
from pathlib import Path

CONFIG = Path.home() / ".config" / "treelune" / "backup.env"
DEFAULT_DIR = Path.home() / "Backups" / "treelune"

# The app's names (AutoBackupRotation.NAME), " (1)" being Android's mark of a name already taken.
PHONE_NAME = re.compile(r"^treelune_auto_(?:hour|day|week|month)_(\d{4}-\d{2}-\d{2}_\d{2}h\d{2})(?: \(\d+\))?\.zip$")
PC_NAME = re.compile(r"^treelune_(\d{4}-\d{2}-\d{2}_\d{2}h\d{2})\.zip$")
DATE = "%Y-%m-%d_%Hh%M"

# How many periods of each kind keep their newest copy.
TIERS = (
    ("day", 7, lambda at: at.date()),
    ("week", 4, lambda at: at.isocalendar()[:2]),
    ("month", 6, lambda at: (at.year, at.month)),
)


def keep(dates):
    """The dates kept among [dates] ("2026-12-17_14h05"): the newest of each period, tier by tier."""
    newest_first = sorted(dates, key=lambda d: datetime.strptime(d, DATE), reverse=True)
    kept = set()
    for _, count, period in TIERS:
        seen = []
        for date in newest_first:
            key = period(datetime.strptime(date, DATE))
            if key not in seen:
                if len(seen) == count:
                    break
                seen.append(key)
                kept.add(date)
    return kept


def backup_dir():
    """BACKUP_DIR from the config file when it holds one, the default folder otherwise."""
    if CONFIG.is_file():
        for line in CONFIG.read_text(encoding="utf-8").splitlines():
            line = line.strip().removeprefix("export ").strip()
            if line.startswith("BACKUP_DIR="):
                value = shlex.split(line.split("=", 1)[1])
                if not value:
                    raise SystemExit(f"BACKUP_DIR is empty in {CONFIG}.")
                return Path(os.path.expanduser(value[0]))
    return DEFAULT_DIR


def phone_copies(folder):
    """{date: (path, size)} of the copies on the phone, in [folder] or found anywhere in its storage.

    Several folders holding copies (the debug build writing its own, a folder chosen again) are
    refused: mixing them would keep the test data's copies beside the real ones.
    """
    where = folder or "/storage"
    found = subprocess.run(
        ["adb", "shell", f"find {shlex.quote(where)} -name 'treelune_auto_*.zip' -exec stat -c '%s %n' {{}} + 2>/dev/null"],
        capture_output=True, text=True, check=False)
    copies, folders = {}, set()
    for line in found.stdout.splitlines():
        size, path = line.split(" ", 1)
        match = PHONE_NAME.match(os.path.basename(path))
        if not match:
            continue
        folders.add(os.path.dirname(path))
        # Two files of one minute (" (1)"): the bigger, an interrupted write being the likelier short one
        date = match.group(1)
        if date not in copies or int(size) > copies[date][1]:
            copies[date] = (path, int(size))
    if len(folders) > 1:
        raise SystemExit("Copies are in several folders of the phone:\n  " + "\n  ".join(sorted(folders))
                         + "\nSay which one: ./run backup --from <folder>")
    return copies


def pull(path, size, target):
    """Copy [path] into [target] through a .part file, kept only when its size is the phone's and
    the zip reads whole: a copy pulled while the app was still writing it is not kept."""
    partial = target.with_name(target.name + ".part")
    result = subprocess.run(["adb", "pull", path, str(partial)], capture_output=True, text=True, check=False)
    if result.returncode != 0 or not partial.is_file() or partial.stat().st_size != size:
        partial.unlink(missing_ok=True)
        raise SystemExit(f"{path} not pulled: {(result.stderr or result.stdout).strip() or 'size differs'}")
    try:
        with zipfile.ZipFile(partial) as archive:
            broken = archive.testzip()
    except zipfile.BadZipFile as error:
        broken = str(error)
    if broken is not None:
        partial.unlink()
        raise SystemExit(f"{path} pulled but unreadable ({broken}): run again once the app has finished writing it.")
    os.replace(partial, target)


def megabytes(n):
    return f"{n / 1_000_000:.1f} MB"


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--dry-run", action="store_true", help="say what would be pulled and deleted, change nothing")
    parser.add_argument("--from", dest="folder", help="the phone's backup folder, when copies are in several")
    args = parser.parse_args()

    target = backup_dir()
    phone = phone_copies(args.folder)
    if not phone:
        raise SystemExit(f"No automatic backup found on the phone{' in ' + args.folder if args.folder else ''}: "
                         "is a folder chosen in Settings › Data?")
    print(f"Phone: {len(phone)} copies in {os.path.dirname(next(iter(phone.values()))[0])}")

    local = {}
    if target.is_dir():
        for file in target.iterdir():
            match = PC_NAME.match(file.name)
            if match:
                local[match.group(1)] = file
    kept = keep(set(phone) | set(local))
    to_pull = sorted(d for d in kept if d not in local)
    to_delete = sorted(d for d in local if d not in kept)

    for date in to_pull:
        path, size = phone[date]
        print(f"  pull    treelune_{date}.zip  {megabytes(size)}")
        if not args.dry_run:
            target.mkdir(parents=True, exist_ok=True)
            pull(path, size, target / f"treelune_{date}.zip")
    for date in to_delete:
        print(f"  delete  {local[date].name}")
        if not args.dry_run:
            local[date].unlink()

    if args.dry_run:
        print("Dry run: nothing changed.")
        return 0
    files = sorted(target.glob("treelune_*.zip")) if target.is_dir() else []
    total = sum(f.stat().st_size for f in files)
    print(f"{target}: {len(files)} copies, {megabytes(total)}"
          + ("" if to_pull or to_delete else ", already up to date"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
