#!/usr/bin/env python3
"""Check the examples in the L1 prompt against the code they describe.

The prompt is the contract between the app and the model, and it is the only one in the
project that is neither compiled nor tested: it lives in the strings system, as prose. So a
promise it makes can stop being true without anything saying so. That has happened twice --
it announced an ISO timestamp while the schema declared a number, and it still taught a
field type that a migration removed.

This reads the prompt's JSON examples and asks six questions of them:

  1. does every example parse as JSON;
  2. does every custom field type it names still exist in FieldType;
  3. does every key the core's entry fields declare carry a value of the declared type;
  4. does every object carry the fields its schema requires;
  5. does every icon it names exist -- the icon index is the app's, so a name the model would
     copy from an example is a name the app accepts;
  6. does every key of a response exist in the response schema -- a model forced to that
     schema (OutputForcing.SCHEMA) cannot write a key it lacks, whatever the prompt asks:
     `completed`, which ends a routine's run, was missing;
  7. does every command an example sends exist in the catalog of the AI's commands
     (AICommands.kt) -- a command renamed there and left under its old name in an example
     teaches the model a command the app refuses. It reads every `"type": "...", "params"`
     pair of the raw text, elided examples included.

Question 3 compares against the shape the *model* is given, not the stored one. A property
the schema marks `"format": "epoch-millis"` is stored as a number and handed to the model as
an ISO 8601 string -- that is what SchemaModelView does at runtime, and the rule is repeated
here because a Python script cannot call it. If that rule ever changes, this line changes
with it.

Question 4 is the one an example most easily fails while looking right: a CREATE_DATA example
without `name` read fine and could not be executed as written. It reads the `required` lists
of the schemas an example's objects answer to, and needs whole examples to know which object
is which -- a data entry is only a data entry inside CREATE_DATA -- so it works on the fenced
```json blocks rather than on loose braces. The objects it knows:

  - a response (pre_text and the rest): the AI message schema;
  - a CREATE_DATA entry: the keys every entry schema requires, whatever its tool (the list
    EntrySchemaGenerator starts from), where a key the command's params carry counts as
    present, since the service copies tool_instance_id and tooltype into every entry, and
    tooltype counts as present always: AICommandProcessor reads it from the tool.

A schema's `required` is read from the Kotlin source: the least indented list in the function
that builds it is the top level's. A field definition and a communication module are not read
here: their schemas are generated from their declarations, and FieldTypeSchemasTest and
CommunicationModulesTest validate the prompt's examples against them.
A tool config is not read either: its schema is generated from its tool type's declaration,
whose labels need an Android context, and the prompt's only CREATE_TOOL example elides.

Not everything is covered. Some of the prompt's brace-delimited blocks are shorthand rather
than JSON (`{ name?, timestamp?, data }`), and three fenced examples elide part of themselves
with "..."; both are skipped: they describe a shape in prose, so there is nothing to parse.
The tooltype-specific schemas (what a tracking entry's `data` must hold) are not read either:
they are assembled at runtime from each tool's code. What is checked is what can be.

Exit code 0 when the prompt and the code agree, 1 otherwise.
"""

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

PROMPT = ROOT / "app/src/main/java/app/treelune/core/strings/sources/ai_prompt_chunks.xml"
FIELD_TYPE = ROOT / "app/src/main/java/app/treelune/core/fields/FieldType.kt"
ENTRY_FIELDS = ROOT / "app/src/main/java/app/treelune/core/fields/EntryFields.kt"
MESSAGE_SCHEMAS = ROOT / "app/src/main/java/app/treelune/core/ai/data/AIMessageSchemas.kt"
ICON_INDEX = ROOT / "app/src/main/assets/icons/lucide/pack.json"
COMMANDS = ROOT / "app/src/main/java/app/treelune/core/ai/data/AICommands.kt"

# What AICommandProcessor adds to an entry command itself, from the tool it names.
INJECTED = {"tooltype"}

# A JSON type, as the schema declares it, against the Python types a parsed example yields.
JSON_TYPES = {
    "string": (str,),
    "number": (int, float),
    "integer": (int,),
    "boolean": (bool,),
    "object": (dict,),
    "array": (list,),
}


def unescape(text):
    """XML entities back to the characters the prompt actually shows the model."""
    return (text.replace("&quot;", '"').replace("&lt;", "<")
                .replace("&gt;", ">").replace("&amp;", "&").replace("\\'", "'"))


def json_examples(text):
    """Every brace-delimited block of the prompt that is genuine JSON.

    Yields (block, parsed). Blocks holding a schema placeholder are left out: they are
    filled in at runtime and are not examples. Blocks that do not parse are reported by the
    caller as shorthand rather than as errors -- see the module docstring.
    """
    blocks = re.findall(r"\{[^{}]*(?:\{[^{}]*\}[^{}]*)*\}", text)
    for block in blocks:
        if "{{" in block or "SCHEMA:" in block:
            continue
        candidate = unescape(block)
        try:
            yield candidate, json.loads(candidate)
        except ValueError:
            yield candidate, None


def field_type_names():
    """The names of the FieldType enum entries."""
    source = FIELD_TYPE.read_text(encoding="utf-8")
    body = source[source.index("enum class FieldType {"):]
    body = body[:body.index("companion object")] if "companion object" in body else body
    return set(re.findall(r"^\s{4}([A-Z][A-Z_0-9]*)\s*,", body, re.M))


# A field type of the core's entry fields, against the JSON type its value schema declares.
CORE_FIELD_TYPES = {"TEXT": "string", "DATETIME": "number"}


def core_field_types():
    """What the core's entry fields (CoreFields) hold: {key: (json_type, seen_as_iso_string)}.

    Their schema is generated (FieldValueSchema), so it is read from their declaration: a
    DATETIME is epoch-millis at rest and ISO to the model.
    """
    source = ENTRY_FIELDS.read_text(encoding="utf-8")
    declared = {}
    for name, field_type in re.findall(r'name = "(\w+)",.*?type = FieldType\.(\w+)', source, re.S):
        if field_type in CORE_FIELD_TYPES:
            declared[name] = (CORE_FIELD_TYPES[field_type], field_type == "DATETIME")
    return declared


def entry_required():
    """The keys every entry schema requires, whatever its tool."""
    source = ENTRY_FIELDS.read_text(encoding="utf-8")
    match = re.search(r"val required = mutableListOf\(([^)]*)\)", source)
    if not match:
        raise LookupError(f"the required list of the entry schema not found in {ENTRY_FIELDS.name}")
    return re.findall(r'"(\w+)"', match.group(1))


def function_body(path, name):
    """The source of the Kotlin function `name`, up to the next function of the file."""
    source = path.read_text(encoding="utf-8")
    start = re.search(rf"\bfun {name}\(", source)
    if not start:
        raise LookupError(f"fun {name} not found in {path.name}")
    end = re.search(r"\n\s*(?:private |internal |override )?fun ", source[start.end():])
    return source[start.start():start.end() + end.start()] if end else source[start.start():]


def required_lists(path, name):
    """The `required` lists of the schema built by `name`, least indented first."""
    found = []
    for match in re.finditer(r'^(\s*)"required"\s*:\s*\[([^\]]*)\]', function_body(path, name), re.M):
        keys = re.findall(r'"(\w+)"', match.group(2))
        found.append((len(match.group(1)), keys))
    return [keys for _, keys in sorted(found, key=lambda item: item[0])]


def top_properties(path, name):
    """The keys of the top-level `properties` of the schema built by `name`."""
    body = function_body(path, name)
    first = re.search(r'^(\s*)"properties"\s*:\s*\{', body, re.M)
    indent = len(first.group(1)) + 2
    return {key for spaces, key in re.findall(r'^(\s*)"(\w+)"\s*:', body, re.M) if len(spaces) == indent}


def fenced_examples(text):
    """Every fenced ```json block of the prompt, whole, parsed -- or None when it elides.

    A block that starts with a key is a fragment of an object, and is read as one.
    """
    for block in re.findall(r"```json\n(.*?)```", text, re.S):
        candidate = block.strip()
        if candidate.startswith('"'):
            candidate = "{" + candidate + "}"
        try:
            yield json.loads(candidate)
        except ValueError:
            yield None


def missing(obj, required, supplied=()):
    """The required keys `obj` lacks, counting those `supplied` from elsewhere as present."""
    return [key for key in required if key not in obj and key not in supplied]


def required_problems(example, schemas):
    """Every object of one whole example that lacks a field its schema requires, and every
    response that carries a key its schema does not have."""
    problems = []
    response_required, data_required, response_keys_allowed = schemas

    def at(path, key):
        return f"{path}.{key}" if path else key

    def report(path, what, keys):
        problems.append(f"{what} at {path or 'top level'} lacks required {', '.join(keys)}")

    def visit(value, path):
        if isinstance(value, list):
            for index, child in enumerate(value):
                visit(child, f"{path}[{index}]")
            return
        if not isinstance(value, dict):
            return

        response_keys = {"data_commands", "action_commands", "communication_module", "post_text"}
        if "pre_text" in value or response_keys & value.keys():
            keys = missing(value, response_required)
            if keys:
                report(path, "response", keys)
            unknown = sorted(value.keys() - response_keys_allowed)
            if unknown:
                problems.append(f"response at {path or 'top level'} has {', '.join(unknown)}, absent from the response schema")

        params = value.get("params")
        if isinstance(params, dict):
            if value.get("type") == "CREATE_DATA":
                for index, entry in enumerate(params.get("entries", [])):
                    keys = missing(entry, data_required, supplied=set(params.keys()) | INJECTED)
                    if keys:
                        report(at(path, f"params.entries[{index}]"), "CREATE_DATA entry", keys)
        for key, child in value.items():
            visit(child, at(path, key))

    visit(example, "")
    return problems


def command_types():
    """The types of the catalog's commands, each declared by a `query("...")` or an `action("...")`."""
    return set(re.findall(r'\b(?:query|action)\("([A-Z_]+)"', COMMANDS.read_text(encoding="utf-8")))


def walk(value, path=""):
    """Every (key, value) pair in a parsed example, at any depth."""
    if isinstance(value, dict):
        for key, child in value.items():
            yield key, child, f"{path}.{key}" if path else key
            yield from walk(child, f"{path}.{key}" if path else key)
    elif isinstance(value, list):
        for index, child in enumerate(value):
            yield from walk(child, f"{path}[{index}]")


def main():
    if not PROMPT.exists():
        print(f"prompt not found: {PROMPT}")
        return 1

    text = PROMPT.read_text(encoding="utf-8")
    types = field_type_names()
    declared = core_field_types()
    icon_names = {icon["name"] for icon in json.loads(ICON_INDEX.read_text(encoding="utf-8"))["icons"]}

    problems = []
    parsed_count = 0
    shorthand_count = 0

    for block, example in json_examples(text):
        if example is None:
            shorthand_count += 1
            continue
        parsed_count += 1

        for key, value, path in walk(example):
            # 2. a field type the prompt names must still exist
            if key == "type" and isinstance(value, str) and value.isupper():
                if value not in types and "_" in value and value.split("_")[0] in {
                    "TEXT", "NUMERIC", "SCALE", "CHOICE", "BOOLEAN", "RANGE", "DATE", "TIME", "DATETIME"
                }:
                    problems.append(
                        f'field type "{value}" at {path} is not a FieldType any more'
                    )

            # 5. an icon the prompt names must exist
            if key == "icon_name" and isinstance(value, str) and value not in icon_names:
                problems.append(f'icon "{value}" at {path} is not in the icon index')

            # 3. a declared key must carry the declared type
            if key in declared and value is not None:
                json_type, epoch = declared[key]
                expected = (str,) if epoch else JSON_TYPES.get(json_type, ())
                if expected and not isinstance(value, expected):
                    shown = "an ISO 8601 string" if epoch else json_type
                    problems.append(
                        f'"{key}" at {path} is {type(value).__name__}, '
                        f"while the model is given {shown}"
                    )

    # 4. every object carries what its schema requires
    schemas = (
        required_lists(MESSAGE_SCHEMAS, "getAIMessageResponseSchemaContent")[0],
        entry_required(),
        top_properties(MESSAGE_SCHEMAS, "getAIMessageResponseSchemaContent"),
    )
    whole_count = 0
    elided_count = 0
    for example in fenced_examples(unescape(text)):
        if example is None:
            elided_count += 1
            continue
        whole_count += 1
        problems.extend(required_problems(example, schemas))

    # 7. every command an example sends is in the catalog
    commands = command_types()
    for sent in sorted(set(re.findall(r'"type"\s*:\s*"([A-Z_]+)"\s*,\s*"params"', unescape(text)))):
        if sent not in commands:
            problems.append(f'command "{sent}" is not in the catalog of the AI\'s commands')

    print(f"{parsed_count} JSON example(s) read, {shorthand_count} shorthand block(s) skipped.")
    print(f"{whole_count} whole example(s) read for required fields, {elided_count} elided one(s) skipped.")

    if problems:
        print(f"{len(problems)} disagreement(s) between the prompt and the code:")
        for problem in sorted(set(problems)):
            print(f"  - {problem}")
        return 1

    print("The prompt's examples agree with the code.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
