#!/usr/bin/env python3
"""Bring the bugs noted on the phone into TODO.md, then delete them from the phone.

The bugs are the entries of the tool "Treelune" in the zone "Dev" of the release build, where
they are noted. They are read and deleted through the app's MCP server, as Claude reaches it: the
claude.ai connector, named "Treelune TS", "Treelune Tailscale" or "Treelune" depending on the Claude account, whose
tools Claude Code names mcp__claude_ai_<name>__<command>. The external access must be open in the release
(docs/EXTERNAL_ACCESS.md), and the connector authorised once against it.

Claude only reads and deletes, and answers in JSON; this script shows the list, asks once, writes
TODO.md, and checks that every entry it wrote is the one Claude deleted. TODO.md is written before
anything is deleted, so an interruption leaves a bug in both places, never in neither.

An entry goes to the section its "Portée" names: "Setup perso" to that section, any other, or none,
to the phone's. Its images are copied into tmp/inbox/, its line naming them; an entry whose images
did not all arrive is left on the phone, whole. A crash's stack goes to a file there too, its line
naming it, as ./run retrace reads it.
"""

import base64
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TODO = ROOT / "TODO.md"

ZONE = "Dev"
TOOL = "Treelune"

# Where an entry lands, by its scope; any other scope, or none, goes to SECTION
SECTION = "## En provenance du tel"
SETUP_SCOPE = "Setup perso"
SETUP_SECTION = "## Setup perso"

# The images and the stacks of the entries brought in, gitignored
INBOX = ROOT / "tmp" / "inbox"
EXTENSIONS = {"image/png": "png", "image/jpeg": "jpg"}

# The connector's names in the Claude accounts used; only the one the account holds connects.
CONNECTORS = ("mcp__claude_ai_Treelune_TS__", "mcp__claude_ai_Treelune_Tailscale__", "mcp__claude_ai_Treelune__")
# ToolSearch: headless, the connectors are still connecting when the model starts, and only
# ToolSearch waits for them and loads their tools.
READ_TOOLS = ["ToolSearch"] + [c + name for c in CONNECTORS for name in ("app_doc", "app_context", "zone_contents", "tool_config", "tool_data")]
IMAGE_TOOLS = ["ToolSearch"] + [c + name for c in CONNECTORS for name in ("app_doc", "app_context", "images")]
DELETE_TOOLS = ["ToolSearch"] + [c + name for c in CONNECTORS for name in ("app_doc", "app_context", "delete_data")]

MODEL = "sonnet"
EFFORT = "low"
TIMEOUT = 300
# app_doc and app_context answer about 55,000 and 50,000 characters on a full app (2026-11-27),
# under Claude Code's default for an MCP answer (25,000 tokens) each, kept raised against an app
# that grows: past it, an answer is saved to a file the model cannot read here.
MCP_OUTPUT_TOKENS = "200000"

READ_SCHEMA = {
    "type": "object",
    "properties": {
        "error": {"type": ["string", "null"]},
        "tool_instance_id": {"type": ["string", "null"]},
        "entries": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {"id": {"type": "string"}, "text": {"type": "string"}, "scope": {"type": ["string", "null"]},
                               "category": {"type": ["string", "null"]}, "image_ids": {"type": "array", "items": {"type": "string"}}},
                "required": ["id", "text", "scope", "category", "image_ids"],
                "additionalProperties": False,
            },
        },
    },
    "required": ["error", "tool_instance_id", "entries"],
    "additionalProperties": False,
}

DELETE_SCHEMA = {
    "type": "object",
    "properties": {
        "error": {"type": ["string", "null"]},
        "deleted_ids": {"type": "array", "items": {"type": "string"}},
    },
    "required": ["error", "deleted_ids"],
    "additionalProperties": False,
}

READ_PROMPT = f"""Use only the tools of the "Treelune" MCP connector; they may still be loading, so load them first with ToolSearch (query "+Treelune"). Call app_doc first, then app_context, as their descriptions ask.

Find the zone named "{ZONE}", and in it the tool named "{TOOL}". Read all of its entries.

Answer with:
- tool_instance_id: the id of that tool;
- entries: one item per entry: its id; its text exactly as written (a title and a body joined by " — "), line breaks kept, nothing rephrased, summarised, translated or left out; scope and category, the values of its fields "Portée" and "Catégorie", null when empty; image_ids, the ids of the files of its image field, in order, empty when it has none;
- error: null, or what went wrong (connector unreachable, zone or tool not found, a refused call). When error is set, entries is empty.

Change nothing in the app."""


def images_prompt(ids):
    return f"""Use only the tools of the "Treelune" MCP connector; they may still be loading, so load them first with ToolSearch (query "+Treelune"). Call app_doc first, then app_context, as their descriptions ask.

Call the tool images for each of these ids, one call per id, so that every one is shown:
{json.dumps(ids)}

Then answer with the single word: done. Change nothing in the app."""


def delete_prompt(tool_instance_id, ids):
    return f"""Use only the tools of the "Treelune" MCP connector; they may still be loading, so load them first with ToolSearch (query "+Treelune"). Call app_doc first, then app_context, as their descriptions ask.

Delete, with delete_data, these entries of the tool {tool_instance_id}, and nothing else:
{json.dumps(ids)}

Answer with:
- deleted_ids: the ids the app confirmed deleted;
- error: null, or what went wrong (connector unreachable, a refused call, an id the app did not delete)."""


def ask_claude(prompt, tools, schema):
    """Run claude headless on the connector's tools alone; return its structured answer."""
    process = subprocess.run(
        ["claude", "-p", "--model", MODEL, "--effort", EFFORT,
         "--allowedTools", *tools, "--json-schema", json.dumps(schema), "--output-format", "json"],
        input=prompt, capture_output=True, text=True, timeout=TIMEOUT, cwd=ROOT,
        env={**os.environ, "MAX_MCP_OUTPUT_TOKENS": MCP_OUTPUT_TOKENS},
    )
    if process.returncode != 0:
        raise RuntimeError(f"claude failed ({process.returncode}): {process.stderr.strip() or process.stdout.strip()}")
    # The session's result, as one object
    result = json.loads(process.stdout)
    if not isinstance(result, dict) or result.get("type") != "result" or result.get("is_error"):
        raise RuntimeError(f"claude ended without a result: {result.get('result', process.stdout[-500:])}")
    answer = result.get("structured_output")
    if not isinstance(answer, dict):
        raise RuntimeError(f"claude gave no structured answer: {result.get('result', process.stdout)}")
    if answer.get("error"):
        raise RuntimeError(answer["error"])
    return answer


def fetch_images(ids):
    """Show the images [ids] to a headless claude and save what its session received; the path of each one that came, by id."""
    process = subprocess.run(
        ["claude", "-p", "--model", MODEL, "--effort", EFFORT,
         "--allowedTools", *IMAGE_TOOLS, "--output-format", "stream-json", "--verbose"],
        input=images_prompt(ids), capture_output=True, text=True, timeout=TIMEOUT, cwd=ROOT,
        env={**os.environ, "MAX_MCP_OUTPUT_TOKENS": MCP_OUTPUT_TOKENS},
    )
    if process.returncode != 0:
        raise RuntimeError(f"claude failed ({process.returncode}): {process.stderr.strip() or process.stdout.strip()[-500:]}")
    saved = {}
    for line in process.stdout.splitlines():
        for blocks in tool_results(json.loads(line)):
            current = None
            for block in blocks:
                if block.get("type") == "text":
                    named = re.findall(r"\[image ([0-9a-f-]+)\]", block["text"])
                    current = named[-1] if named else current
                elif block.get("type") == "image" and current in ids:
                    source = block.get("source", {})
                    extension = EXTENSIONS.get(source.get("media_type"))
                    if extension is None or not source.get("data"):
                        continue
                    INBOX.mkdir(parents=True, exist_ok=True)
                    path = INBOX / f"{current}.{extension}"
                    write_whole(path, base64.b64decode(source["data"]))
                    saved[current] = path
    return saved


def tool_results(event):
    """The content blocks of each tool result a stream-json event carries."""
    content = event.get("message", {}).get("content") if event.get("type") == "user" else None
    if not isinstance(content, list):
        return []
    return [b["content"] for b in content if b.get("type") == "tool_result" and isinstance(b.get("content"), list)]


def write_whole(path, data):
    """A file written whole, then renamed."""
    partial = path.with_name(path.name + ".part")
    partial.write_bytes(data)
    os.replace(partial, path)


def item(entry, images):
    """An entry as one TODO line: its text, or the file its stack went to, its scope, its category, its images."""
    text = one_line(entry["text"])
    if "r8-map-id" in entry["text"]:
        INBOX.mkdir(parents=True, exist_ok=True)
        path = INBOX / f"{entry['id']}.txt"
        write_whole(path, (entry["text"] + "\n").encode("utf-8"))
        head = next(l for l in entry["text"].splitlines() if l.strip())
        text = f"{one_line(head)[:200]} (`{path.relative_to(ROOT)}`, à décoder par `./run retrace`)"
    parts = [text] + [p for p in (entry["scope"], entry["category"]) if p]
    parts += [f"`{images[i].relative_to(ROOT)}`" for i in entry["image_ids"]]
    return " — ".join(parts)


def one_line(text):
    """An entry as one TODO line: TODO.md holds one item per line."""
    return " ".join(text.split())


def add_to_todo(items):
    """Append [items], each a section and a line, to their sections; written whole, then renamed."""
    content = TODO.read_text(encoding="utf-8")
    for section in dict.fromkeys(section for section, _ in items):
        heading = re.search(rf"(?m)^{re.escape(section)}[ \t]*$", content)
        if heading is None:
            raise RuntimeError(f"TODO.md has no '{section}'")
        following = content.find("\n## ", heading.end())
        end = len(content) if following == -1 else following
        existing = content[heading.end():end].rstrip("\n") or "\n"
        lines = "".join(f"- {line}\n" for s, line in items if s == section)
        content = content[:heading.end()] + existing + "\n" + lines + content[end:]
    write_whole(TODO, content.encode("utf-8"))


def confirm(question):
    try:
        return input(f"{question} [y/N] ").strip().lower() in ("y", "yes", "o", "oui")
    except (EOFError, KeyboardInterrupt):
        print()
        return False


def main():
    print(f"Reading {ZONE} › {TOOL} on the phone…", flush=True)
    found = ask_claude(READ_PROMPT, READ_TOOLS, READ_SCHEMA)
    entries = found["entries"]
    if not entries:
        print("No bug on the phone.")
        return 0
    tool_instance_id = found["tool_instance_id"]
    if not tool_instance_id:
        raise RuntimeError("entries found but no tool id given")

    print(f"\n{len(entries)} bug(s):")
    for entry in entries:
        print(f"  - {one_line(entry['text'])[:300]}" + (f" ({len(entry['image_ids'])} image(s))" if entry["image_ids"] else ""))
    if not confirm("\nAdd them to TODO.md, by their scope, then delete them from the phone?"):
        print("Nothing done.")
        return 0

    wanted = [i for entry in entries for i in entry["image_ids"]]
    images = {}
    if wanted:
        print(f"Copying {len(wanted)} image(s)…", flush=True)
        images = fetch_images(wanted)
    kept = [entry for entry in entries if any(i not in images for i in entry["image_ids"])]
    for entry in kept:
        print(f"Left on the phone, its images did not arrive: {one_line(entry['text'])[:100]}", file=sys.stderr)
    entries = [entry for entry in entries if entry not in kept]
    if not entries:
        return 1

    add_to_todo([(SETUP_SECTION if entry["scope"] == SETUP_SCOPE else SECTION, item(entry, images)) for entry in entries])
    print(f"Written to {TODO.relative_to(ROOT)}.")

    ids = [entry["id"] for entry in entries]
    print("Deleting them on the phone…", flush=True)
    deleted = set(ask_claude(delete_prompt(tool_instance_id, ids), DELETE_TOOLS, DELETE_SCHEMA)["deleted_ids"])
    left = [entry for entry in entries if entry["id"] not in deleted]
    if left:
        print(f"{len(left)} still on the phone, already in TODO.md:", file=sys.stderr)
        for entry in left:
            print(f"  - {one_line(entry['text'])}", file=sys.stderr)
        return 1
    print(f"{len(ids)} deleted on the phone.")
    return 1 if kept else 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print()
        sys.exit(130)
    except (RuntimeError, subprocess.TimeoutExpired, json.JSONDecodeError) as error:
        print(f"Failed: {error}", file=sys.stderr)
        sys.exit(1)
