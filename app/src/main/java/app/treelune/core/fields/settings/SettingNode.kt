package app.treelune.core.fields.settings

import app.treelune.core.fields.FieldDefinition

/**
 * One node of a settings declaration: what a config holds, described so that its schema, its
 * screen and its conversion for the AI all come from one place (docs/DATA.md).
 *
 * Two levels and nothing else. A value is always a field type ([Field]); what assembles values
 * is this fixed set of shapes, which does not grow case by case. What a field type cannot say
 * is not said. A brick a config holds whole (docs/BRICKS.md: a condition, a term, a selection of
 * entries, a period) is a node of its own, stored in the brick's one form and drawn by its selector.
 */
sealed class SettingNode {

    /**
     * One value, stored under the field's name.
     *
     * @property required The config is refused without it
     * @property default The value the form prefills and the absence of the setting means, in its
     *   stored form (milliseconds for a DURATION); null when absence means "nothing"
     * @property secret Entered masked, never sent to the AI, never logged (an API key)
     * @property address A web address, entered without the capital and the correction of a text
     * @property icon A name of the icon vocabulary (a TEXT), chosen with the icon picker
     *   (IconSelector) wherever it stands, in a list's element too, never typed
     * @property systemWritten Written by the app and sent back unchanged, never entered: the
     *   form does not show it (a field definition's name, made from its label)
     * @property valueOfDefined A value of the field the object holding it defines (a field
     *   definition's default value): [definition] gives its type, and the object its config —
     *   options, bounds — which the form reads to enter it and the service to check it. Its
     *   schema is its type's alone, the config being set beside it
     * @property fieldOf The name of the setting beside it that designates a tool instance (a
     *   REFERENCE, or a Selection, its target): this one is the path of one of that tool's fields
     *   ("data.kcal"), which the form offers to choose among rather than to type
     * @property fieldOfKinds With [fieldOf], the file fields alone that take one of these kinds
     *   are offered; empty, every field
     * @property rowField A field of the rows the config describes where the setting stands (a
     *   column of a chart's layer), by name: the form offers those its owner gives (RowFields)
     * @property newId An element's id, which other elements of the same config designate (a
     *   schema's arrow, its box): the form gives a new element a short one of its own as it
     *   creates it (SettingDefaults), so that it can be designated before it is saved; written by
     *   the app, it is [systemWritten] too, never shown
     * @property keyOf The key of an element of a list of the same config, chosen by its name among
     *   those there now, never typed
     * @property shownWith The options of a setting beside it this one serves: the form shows it
     *   only while one of them is chosen, its value kept as it is while it is hidden. The screen's
     *   alone: the schema and the service know nothing of it
     * @property entryFormula A formula on the fields of an entry of the tool configured
     *   (ComputedFields), entered with the names it may read offered under it
     * @property anyValue A value of the field the setting beside it holds whole ([definition]'s
     *   name says which value, `field` which field): a question's right answer, a value of what is
     *   filled in. Its schema takes any field type's form, its owner checks it against the field
     * @property help What the screen says of it to the user ([Help]); its definition's description is the AI's
     * @property withVariable Shown only while the formula beside it reads a variable; the screen's alone
     */
    data class Field(
        val definition: FieldDefinition,
        val required: Boolean = false,
        val default: Any? = null,
        val secret: Boolean = false,
        val address: Boolean = false,
        val icon: Boolean = false,
        val systemWritten: Boolean = false,
        val valueOfDefined: Boolean = false,
        val fieldOf: String? = null,
        val fieldOfKinds: Set<app.treelune.core.files.FileKind> = emptySet(),
        val rowField: Boolean = false,
        val newId: Boolean = false,
        val keyOf: KeyOf? = null,
        val shownWith: ShownWith? = null,
        val entryFormula: Boolean = false,
        val withVariable: Boolean = false,
        val anyValue: Boolean = false,
        val help: Help? = null
    ) : SettingNode() {
        init {
            require(!newId || systemWritten) { "The id '${definition.name}' given by the form is written by the app: systemWritten" }
        }
    }

    /**
     * Settings stored together as one object under [name].
     *
     * @property description What the settings it gathers make together, for the AI that reads its schema
     * @property labelForModel Whether its schema carries its label; without it, a title for the
     *   screen alone, where what stands above it in the schema already says the same
     * @property definition The name its settings are written under once, at the end of the
     *   schema the AI reads, where it stands in several places (SchemaNotation)
     */
    data class Group(
        val name: String,
        val label: String,
        val nodes: List<SettingNode>,
        val required: Boolean = false,
        val description: String? = null,
        val definition: String? = null,
        val labelForModel: Boolean = true
    ) : SettingNode()

    /**
     * A list stored under [name], each element a group of settings or a single value.
     *
     * @property minItems The fewest elements the list may hold
     * @property distinct Whether two elements may be equal
     * @property fieldDefinitions Whether its elements are field definitions, which the model
     *   reads once in its prompt rather than in every schema holding such a list
     * @property summary For a list of groups, the settings of an element that stand for it when
     *   it is closed, in the order shown: a form shows every element closed, one line of these
     *   values, and opens it on demand. Required for such a list, and each name is a setting
     *   stored in the element itself: a value, or a list of values, shown joined.
     * @property shownWith The option of a setting beside it the list serves: the form shows the
     *   list only while that option is chosen, or while the list still holds elements, to be
     *   emptied. The screen's alone: the schema and the service know nothing of it
     * @property description What the list is, for the AI that reads its schema
     * @property hides The setting of the config's root that names, by its key, an element shown
     *   elsewhere (Section.element): the list on screen leaves it out. The screen's alone
     * @property allWhenAbsent The label of a switch the form draws over the list, on while the
     *   list is absent, which then means every element there could be; off, the list is stored,
     *   empty included
     * @property drawnOn For a list of zones (ImageZone), the FILE setting beside it that holds the
     *   image they are on: the form has them drawn on it with a finger, an element removed there too
     * @property help What the screen says of it to the user ([Help])
     */
    data class ListOf(
        val name: String,
        val label: String,
        val item: Item,
        val required: Boolean = false,
        val minItems: Int = 0,
        val distinct: Boolean = false,
        val fieldDefinitions: Boolean = false,
        val summary: List<String> = emptyList(),
        val shownWith: ShownWith? = null,
        val description: String? = null,
        val hides: String? = null,
        val allWhenAbsent: String? = null,
        val drawnOn: String? = null,
        val help: Help? = null
    ) : SettingNode() {
        init {
            if (item is Item.Of) {
                require(summary.isNotEmpty()) { "The list '$name' has groups for elements, and no summary" }
                summary.forEach { key ->
                    require(item.nodes.storedField(key) != null || item.nodes.storedValues(key) != null) {
                        "The summary of the list '$name' names '$key', which its elements do not store"
                    }
                }
            } else {
                require(summary.isEmpty()) { "The list '$name' has single values for elements: they are their own summary" }
            }
        }
    }

    /**
     * What a setting's name does not say, for the user (docs/WRITING.md): what they do, then what
     * the app does in return. The form keeps it behind a « ? » beside the setting, and unfolds it
     * under the setting; [shown], it is always there: what has a consequence to know beforehand
     * (data sent, a choice that cannot be taken back). The screen's alone: the AI reads the
     * setting's description.
     */
    data class Help(val text: String, val shown: Boolean = false)

    /**
     * Options of the setting [setting], beside the node that names them: chosen when the setting
     * holds one of them, as its value or among its values when it takes several.
     */
    data class ShownWith(val setting: String, val options: Set<String>) {
        constructor(setting: String, option: String) : this(setting, setOf(option))

        fun isChosenIn(config: org.json.JSONObject): Boolean = when (val value = config.opt(setting)) {
            is org.json.JSONArray -> (0 until value.length()).any { value.opt(it)?.toString() in options }
            null, org.json.JSONObject.NULL -> false
            else -> value.toString() in options
        }
    }

    /**
     * The key of an element of a list of the config: [path], the lists leading to it from the
     * root, each in the elements of the one before (`kinds`, or `kinds` then `states`). An element
     * has its key under `key` and its name under `name`; one without its key yet is designated by
     * the one it is to have (ElementKeys.named), which its tool type then fixes
     * (ToolTypeContract.settledDraft). [without], the setting of the root that names an element
     * left out. [beside], the lists are led to from the object holding the setting, not the root:
     * a kind's default among its own states. [keyName] and [labelName], where an element holds
     * its key and its name, other than `key` and `name`: a field definition of the user's fields,
     * its `name` and its `display_name` ([FIELDS]), its key given at its save and never in advance.
     */
    data class KeyOf(val path: List<String>, val without: String? = null, val beside: Boolean = false,
                     val keyName: String = "key", val labelName: String = "name") {

        /** The elements offered in [root] (the object holding the setting when [beside]), their keys and their names, each key once. */
        fun offered(root: org.json.JSONObject): List<Pair<String, String>> {
            fun named(list: org.json.JSONArray?) = ElementKeys.objects(list).let { if (keyName == "key") ElementKeys.named(it) else it }
            val elements = path.drop(1).fold(named(root.optJSONArray(path.first()))) { above, list -> above.flatMap { named(it.optJSONArray(list)) } }
            val left = without?.let { root.optString(it) }
            return elements.filter { it.optString(labelName).isNotBlank() && it.optString(keyName).isNotBlank() && it.optString(keyName) != left }
                .map { it.optString(keyName) to it.optString(labelName) }.distinctBy { it.first }
        }

        companion object {
            /** A field of the tool's user's fields, by its name. */
            val FIELDS = KeyOf(listOf("extra_fields"), keyName = "name", labelName = "display_name")
        }
    }

    /** What one element of a [ListOf] is. */
    sealed class Item {
        /**
         * An object of settings; [description] says what one element is, the list saying what they
         * make together; [definition], the name it is written under once, as Group.definition;
         * [onScreen], its settings the form draws, when some are another page's (Section.element).
         */
        data class Of(val nodes: List<SettingNode>, val description: String? = null, val definition: String? = null, val onScreen: List<SettingNode> = nodes) : Item()
        /**
         * A single value; the field's name is not stored, only its value. With [rowField], the
         * name of a field of the rows, as SettingNode.Field.rowField; with [fieldOf], the path of
         * a field of the tool the setting beside the list designates, as SettingNode.Field.fieldOf;
         * with [keyOf], the key of an element of a list of the config, as SettingNode.Field.keyOf.
         */
        data class Value(val definition: FieldDefinition, val rowField: Boolean = false, val fieldOf: String? = null, val keyOf: KeyOf? = null) : Item()
    }

    /**
     * Settings that depend on a choice: [selector] is a CHOICE field, and each of its options
     * brings its own nodes. They are stored flat, beside the selector, in the object that holds it.
     *
     * @property descriptions What each option means, by option, for the AI that reads the schema:
     *   the selector's own description says what the choice is, not what each option is
     * @property definitions The name an option's settings are written under once, at the end of
     *   the schema the AI reads, by option, where the same settings stand in several places (a
     *   step in a block, inside a block in a block too), as Group.definition (SchemaNotation)
     * @property caseHelps What an option is, for the user, where its name does not say it whole:
     *   the form shows it under the selector while that option is chosen
     */
    data class Variant(
        val selector: Field,
        val cases: Map<String, List<SettingNode>>,
        val descriptions: Map<String, String> = emptyMap(),
        val definitions: Map<String, String> = emptyMap(),
        val caseHelps: Map<String, String> = emptyMap()
    ) : SettingNode() {
        init {
            require(cases.keys.containsAll(caseHelps.keys)) { "The variant '${selector.definition.name}' explains options it does not have: ${caseHelps.keys - cases.keys}" }
            require(cases.keys.containsAll(descriptions.keys)) { "The variant '${selector.definition.name}' describes options it does not have: ${descriptions.keys - cases.keys}" }
            require(cases.keys.containsAll(definitions.keys)) { "The variant '${selector.definition.name}' names options it does not have: ${definitions.keys - cases.keys}" }
        }
    }

    /**
     * A condition stored under [name] (the Condition brick, docs/BRICKS.md): `{"left", "op", "right"}`,
     * judged once, each side a term; drawn by ConditionSetting, its sides read by the service
     * that judges it.
     *
     * @property reference The name of the instant it is judged at, which its relative dates resolve against
     * @property emptyPeriod What a reading without a period of its own reads there
     * @property onRow Put on each row the config describes where it stands, not judged once: its
     *   sides are fields of the row (RowFields) or written values, `{"field": "kcal"}` and
     *   `{"constant": 2100}`; [reference] and [emptyPeriod] then say nothing
     * @property entry Judged once on an entry being filled where it stands (a questionnaire's
     *   question): its sides are terms, and fields of that entry too (RowFields, a part of a date
     *   read: `{"field": "state.planned_at", "part": "TIME"}`)
     */
    data class Condition(
        val name: String,
        val label: String,
        val reference: String,
        val emptyPeriod: String?,
        val required: Boolean = false,
        val onRow: Boolean = false,
        val entry: Boolean = false
    ) : SettingNode() {
        init {
            require(!(onRow && entry)) { "The condition '$name' is put on each row or judged on an entry, not both" }
        }
    }

    /**
     * A term stored under [name] (the Terme brick, docs/BRICKS.md): `{"constant"}`, `{"variable"}`
     * or `{"reading"}`, among [kinds]; drawn by TermPicker, read by the service that uses it.
     *
     * @property reference The name of the instant it is read at, which its relative dates resolve against
     * @property emptyPeriod What a reading without a period of its own reads there
     * @property value What its values are, a field the constant is entered as; null for a number.
     *   A FILE value's constant is files the tool owns (OwnedFiles), its reading a field of an
     *   entry followed, a file field of a single file of the kinds it takes (ConfigTerms)
     */
    data class Term(
        val name: String,
        val label: String,
        val kinds: Set<app.treelune.core.terms.Term.Kind>,
        val reference: String,
        val emptyPeriod: String?,
        val required: Boolean = false,
        val value: FieldDefinition? = null
    ) : SettingNode()

    /**
     * Entries of one tool stored under [name] (the Sélection d'entrées brick, docs/BRICKS.md):
     * `{"target", "filters", "fields", "sort", "limit"}`, without a period, which the config gives
     * elsewhere (a chart's displayed period); drawn by SelectionSetting, its order and its count
     * below its filters.
     *
     * @property reference The name of the instant its filters' relative dates resolve against
     * @property ordered Whether its entries are read in an order (its sort, never empty, and its
     *   limit); not a trigger's, which judges one entry written
     * @property views Whether one of the tool's views may be read in place of its entries (a chart's
     *   layer: a Study tool's answers)
     */
    data class Selection(
        val name: String,
        val label: String,
        val reference: String,
        val required: Boolean = false,
        val ordered: Boolean = true,
        val views: Boolean = false
    ) : SettingNode()

    /**
     * The order of the tool's own entries stored under [name] (the Sort brick, docs/BRICKS.md):
     * `[{"field", "direction"}]`, each key a field of the tool being configured with an order
     * (EntryFilters.sortableFields), empty for its default order; drawn by SortSetting, which the
     * config's screen gives it with the tool's fields (ToolConfigScreen). With [view], the order
     * of the rows of that view of the tool itself instead (ToolView: a session's programs, by the
     * columns of `playable`), each key a field of its rows. With [rowField], the order of the rows
     * the config describes (RowFields), each key one of their fields: the lines of another tool a
     * Study tool takes its cards from.
     */
    data class Sort(
        val name: String,
        val label: String,
        val description: String,
        val view: String? = null,
        val rowField: Boolean = false
    ) : SettingNode()

    /**
     * Values chosen in the fields of the rows the config describes (RowFields), stored under [name]
     * by the fields' paths: `{"extra.subject": ["cardio", "neuro"]}`, those of one field adding up,
     * the fields narrowing each other. What a Study tool's shortcut keeps of its filter tiles:
     * chosen on the tool's page, where the values present are; the form shows them alone.
     *
     * @property description What the values are for, for the AI that reads its schema
     */
    data class RowValues(
        val name: String,
        val label: String,
        val description: String
    ) : SettingNode()

    /**
     * A period stored under [name] (the Période brick, docs/BRICKS.md): `{"start", "end"}`, each
     * bound an instant (TimePoint), absent for no limit; drawn by PeriodPicker.
     *
     * @property reference The name of the instant its relative bounds resolve against
     */
    data class Period(
        val name: String,
        val label: String,
        val reference: String,
        val required: Boolean = false
    ) : SettingNode()

    /**
     * One instant stored under [name] (the Instant brick, docs/BRICKS.md): a fixed one, in
     * milliseconds, or a relative date, absent for none; drawn by InstantPicker.
     *
     * @property reference The name of the moment a relative date resolves against
     * @property description What it is for, for the AI that reads its schema
     */
    data class Instant(
        val name: String,
        val label: String,
        val reference: String,
        val description: String,
        val required: Boolean = false
    ) : SettingNode()

    /**
     * A list of instants stored under [name] (the Instant brick, docs/BRICKS.md), each relative
     * to the moment [reference] names and nothing else — no fixed date, no limit: `[{"relative":
     * {"unit": "HOUR", "offset": -1, "edge": "SAME"}}, …]`. A relative date may keep its place in
     * its unit (TimePoint.Shift): the reminders of an event, against its start. Drawn by
     * InstantPicker, one per element.
     *
     * @property reference The name of the moment its instants are relative to
     */
    data class Instants(
        val name: String,
        val label: String,
        val reference: String,
        val required: Boolean = false
    ) : SettingNode()

    /**
     * Values of the user's fields the config defines at its root under [fields] (extra_fields),
     * stored under [name] as an entry's extra holds them: `{"aliment": {"kind": "ENTRY", "id": …}}`,
     * a field left out absent. Each value is checked as a value of its field (ConfigFieldValues),
     * follows its field's changes as an entry's does, and leaves with the field. A file field
     * takes none: its files belong to an entry.
     *
     * @property description What the values are for, for the AI that reads its schema
     */
    data class FieldValues(
        val name: String,
        val label: String,
        val fields: String,
        val description: String? = null,
        val help: Help? = null
    ) : SettingNode()

    /**
     * Settings shown together on the screen; nothing of it is stored.
     *
     * @property shownWith The option of a setting beside it the section serves: the form shows it
     *   only while that option is chosen, its settings kept as they are while it is hidden. The
     *   screen's alone: the schema and the service know nothing of it
     * @property page The name of the page it is, at the root of the form: one line there, which
     *   opens it; null for a card on its parent's page
     * @property folded Whether it starts closed, opened by a touch on its title: what is set seldom
     * @property drawn Drawn by its owner in place of its [nodes], which still say what is stored:
     *   a choice that is several settings at once, a button that writes more than one. The
     *   screen's alone
     * @property element The element of a list it is, at the root of the form, its [nodes] then
     *   empty: one line, which opens that element's page
     */
    data class Section(
        val label: String,
        val nodes: List<SettingNode>,
        val shownWith: ShownWith? = null,
        val page: String? = null,
        val folded: Boolean = false,
        val element: Element? = null,
        val drawn: SectionDrawing? = null
    ) : SettingNode() {
        init {
            require(element == null || nodes.isEmpty()) { "The section '$label' is an element of a list, which stores its settings" }
        }
    }

    /** An element of the list [list] of the root: the one whose `key` the setting [by] of the root holds, its settings [nodes]. */
    data class Element(val list: String, val by: String, val nodes: List<SettingNode>) {
        /** Its place in [root]; null while there is none. */
        fun indexIn(root: org.json.JSONObject): Int? {
            val key = root.optString(by).takeIf { it.isNotEmpty() } ?: return null
            val elements = root.optJSONArray(list) ?: return null
            return (0 until elements.length()).firstOrNull { elements.optJSONObject(it)?.optString("key") == key }
        }
    }
}

/**
 * The field stored under [name] in the object these nodes describe: a field of its own, a
 * variant's selector or one of its cases, a field of a section — not one inside a group or a list,
 * which is stored in an object of its own.
 */
fun List<SettingNode>.storedField(name: String): FieldDefinition? {
    for (node in this) {
        val found = when (node) {
            is SettingNode.Field -> node.definition.takeIf { it.name == name }
            is SettingNode.Variant -> node.selector.definition.takeIf { it.name == name }
                ?: node.cases.values.firstNotNullOfOrNull { it.storedField(name) }
            is SettingNode.Section -> node.nodes.storedField(name)
            is SettingNode.Group, is SettingNode.ListOf, is SettingNode.Condition,
            is SettingNode.Term, is SettingNode.Selection, is SettingNode.Sort, is SettingNode.Period, is SettingNode.Instant, is SettingNode.Instants,
            is SettingNode.FieldValues, is SettingNode.RowValues -> null
        }
        if (found != null) return found
    }
    return null
}

/**
 * The list of single values stored under [name] in the object these nodes describe, as
 * storedField finds a value: its elements' field, null when no such list is there.
 */
fun List<SettingNode>.storedValues(name: String): FieldDefinition? {
    for (node in this) {
        val found = when (node) {
            is SettingNode.ListOf -> (node.item as? SettingNode.Item.Value)?.definition?.takeIf { node.name == name }
            is SettingNode.Variant -> node.cases.values.firstNotNullOfOrNull { it.storedValues(name) }
            is SettingNode.Section -> node.nodes.storedValues(name)
            else -> null
        }
        if (found != null) return found
    }
    return null
}

/**
 * The label of the setting named [name] anywhere in these nodes, for a validation error to name
 * it as the screen does; null when no setting has that name.
 */
fun List<SettingNode>.labelOf(name: String): String? {
    for (node in this) {
        val found = when (node) {
            is SettingNode.Field -> node.definition.displayName.takeIf { node.definition.name == name }
            is SettingNode.Group -> node.label.takeIf { node.name == name } ?: node.nodes.labelOf(name)
            is SettingNode.ListOf -> node.label.takeIf { node.name == name }
                ?: (node.item as? SettingNode.Item.Of)?.nodes?.labelOf(name)
            is SettingNode.Variant -> listOf(node.selector).labelOf(name)
                ?: node.cases.values.firstNotNullOfOrNull { it.labelOf(name) }
            is SettingNode.Section -> node.nodes.labelOf(name)
            is SettingNode.Condition -> node.label.takeIf { node.name == name }
            is SettingNode.Term -> node.label.takeIf { node.name == name }
            is SettingNode.Selection -> node.label.takeIf { node.name == name }
            is SettingNode.Sort -> node.label.takeIf { node.name == name }
            is SettingNode.Period -> node.label.takeIf { node.name == name }
            is SettingNode.Instants -> node.label.takeIf { node.name == name }
            is SettingNode.Instant -> node.label.takeIf { node.name == name }
            is SettingNode.FieldValues -> node.label.takeIf { node.name == name }
            is SettingNode.RowValues -> node.label.takeIf { node.name == name }
        }
        if (found != null) return found
    }
    return null
}
