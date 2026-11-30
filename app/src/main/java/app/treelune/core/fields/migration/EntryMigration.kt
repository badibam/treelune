package app.treelune.core.fields.migration

import app.treelune.core.fields.isJsonText
import app.treelune.core.fields.json

import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.fields.EntrySchemaGenerator
import app.treelune.core.fields.FieldContainer
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FixedField
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * What a change of a tool's config does to the entries already recorded
 * (docs/DATA.md).
 *
 * Nothing is declared for it: the fields the old config gives the entries are compared with the
 * ones the new config gives them, "data" (the tool type's fixed fields, from getEntryFields) and
 * "extra" (the user's fields) alike, and each change says which stored values keep their meaning
 * (MigrationPolicy). A value that loses it is removed; an entry that loses the value of a
 * required field of "data" is deleted, since it would no longer be a valid entry. Nothing is
 * invented: an entry lacking a value a field now requires takes the one whoever acts gave for
 * that field, and is counted when none was given. A name longer than the length the new config
 * gives names is cut to it; cut names that would share a unique name are named, never written.
 *
 * Pure: the caller loads the entries and writes the plan.
 */
object EntryMigration {

    /** The key a value that is no JSON goes under once its field holds JSON: `{"text": <value>}`. */
    const val JSON_WRAP_KEY = "text"

    /**
     * The fields a config gives the entries of its tool, and its names: how long one may be, and
     * whether no two entries share one (EntryFields.nameLength, nameUnique).
     */
    data class Fields(
        val data: List<FixedField>,
        val extra: List<FieldDefinition>,
        val nameLength: app.treelune.core.fields.TextLength = app.treelune.core.fields.TextLength.SHORT,
        val nameUnique: Boolean = false
    )

    /**
     * @property updated The kept entries whose content changes, rewritten
     * @property deleted The entries that lost the value of a required field
     * @property removedValues The values removed from the kept entries
     * @property filledValues The values given to kept entries for a field now required
     * @property missing For each field of "data" now required and given no value, the entries without one
     * @property reinterpreted The values kept but read under another meaning (a scale's other bounds)
     * @property changedMeaning The user's fields whose values a change of meaning touches (its type,
     *   a scale's bounds, the number of answers of a choice or of things a reference designates): those a new field can take instead
     * @property removals Among [deleted], what the tool type's own rules remove, one sentence per
     *   reason, its count in it (RemovedByConfig); the rest lost the value of a required field
     * @property removedByRules How many of [deleted] the [removals] count
     * @property namesCut The names cut to the new length of names, among [updated]
     * @property nameLimit The new length of names, in characters
     * @property nameCollisions The unique names two kept entries would share once cut: the plan
     *   cannot be applied while one remains
     * @property jsonWrapped The values of a JSON field that read as no JSON object or list, put in
     *   `{"text": <value>}`, among [updated]: a field turned JSON over texts it held, or one that
     *   was let through so before this rule
     * @property consequences What the change does besides, as its tool type says it (ToolTypeContract.configConsequences)
     */
    data class Plan(
        val updated: List<ToolDataEntity>,
        val deleted: List<ToolDataEntity>,
        val removedValues: Int,
        val filledValues: Int,
        val missing: Map<String, Int>,
        val reinterpreted: Int = 0,
        val changedMeaning: List<String> = emptyList(),
        val removals: List<String> = emptyList(),
        val removedByRules: Int = 0,
        val namesCut: Int = 0,
        val nameLimit: Int = 0,
        val nameCollisions: List<String> = emptyList(),
        val jsonWrapped: Int = 0,
        val consequences: List<String> = emptyList()
    ) {
        /** The entries deleted for the value of a required field they lost. */
        val deletedWithoutValue: Int get() = deleted.size - removedByRules

        /** Whether applying it loses something recorded. */
        val losesData: Boolean get() = removedValues > 0 || deleted.isNotEmpty() || namesCut > 0

        /** Whether it touches what is recorded, lost or read otherwise: only an explicit agreement lets it through. */
        val touchesPast: Boolean get() = losesData || reinterpreted > 0 || jsonWrapped > 0 || consequences.isNotEmpty()
    }

    /**
     * @param fill For a field of "data" now required, by name, the value an entry without one takes
     * @param entryInstance The tool instance of an entry a reference designates, null once deleted
     * @param renames The options the change renames: an entry that chose one takes its new value,
     *   and the option counts as neither removed nor added
     */
    fun plan(
        old: Fields,
        new: Fields,
        entries: List<ToolDataEntity>,
        fill: Map<String, Any> = emptyMap(),
        entryInstance: (String) -> String? = { null },
        renames: OptionRenames = OptionRenames.NONE
    ): Plan {
        // The old fields under the new names of their renamed options: compared with the new ones,
        // a renamed option is no option gone
        @Suppress("NAME_SHADOWING") val old = renames.fields(old)
        val dataChanges = FieldConfigComparator.compare(old.data.map { it.definition }, new.data.map { it.definition })
        val extraChanges = FieldConfigComparator.compare(old.extra, new.extra)
        val dataStrategies = MigrationPolicy.getStrategies(dataChanges)
        val extraStrategies = MigrationPolicy.getStrategies(extraChanges)
        val required = new.data.filter { it.required }.map { it.definition.name }

        val updated = mutableListOf<ToolDataEntity>()
        val deleted = mutableListOf<ToolDataEntity>()
        var removedValues = 0
        var filledValues = 0
        var reinterpreted = 0
        val meaningChanges = extraChanges.filter { it is FieldChange.TypeChanged || it is FieldChange.ScaleRangeChanged || it is FieldChange.ChoiceShapeChanged || it is FieldChange.ReferenceShapeChanged }
        val changedMeaning = mutableSetOf<String>()
        val missing = mutableMapOf<String, Int>()
        // A name longer than the new length is cut to it, the spaces it ends on dropped
        val nameLimit = new.nameLength.getLimit()
        var namesCut = 0
        // A JSON field holds a JSON object or list: what it holds otherwise is put in one, whatever
        // changed — the state of the entries against the config, as for names
        val jsonData = new.data.map { it.definition }.filter { it.json() }.map { it.name }
        val jsonExtra = new.extra.filter { it.json() }.map { it.name }
        var jsonWrapped = 0
        fun wrapped(values: Map<String, Any?>, fields: List<String>): Map<String, Any?> = values.mapValues { (key, value) ->
            if (key in fields && value != null && !isJsonText(value)) {
                jsonWrapped++
                JsonUtils.toJSONObject(mapOf(JSON_WRAP_KEY to value)).toString()
            } else value
        }

        entries.forEach { entry ->
            val state = entry.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
            val stored = JsonUtils.toMap(entry.data)
            val storedExtra = JsonUtils.toMap(entry.extra?.takeIf { it.isNotBlank() })
            // A value that chose a renamed option, under its new name, before the fields change
            val data = renames.values(app.treelune.core.fields.FieldContainer.DATA, stored)
            val extra = renames.values(app.treelune.core.fields.FieldContainer.EXTRA, storedExtra)

            val newData = wrapped(FieldDataMigrator.applyMigrationStrategies(data, dataChanges, dataStrategies, entryInstance), jsonData).toMutableMap()
            val newExtra = wrapped(FieldDataMigrator.applyMigrationStrategies(extra, extraChanges, extraStrategies, entryInstance), jsonExtra)

            // A running DURATION holds its value in the state until stopped: it counts as a value,
            // and it goes with the field when the field loses its values
            val newState = state?.let { JSONObject(it.toString()) }
            val removedData = removed(data, newData, state, newState, FieldContainer.DATA, dataChanges, dataStrategies)
            val removedExtra = removed(extra, newExtra, state, newState, FieldContainer.EXTRA, extraChanges, extraStrategies)

            if (removedData.any { it in required }) {
                deleted.add(entry)
                return@forEach
            }
            removedValues += removedData.size + removedExtra.size
            // A value kept through a change that reads it otherwise
            reinterpreted += (dataChanges.filter { FieldDataMigrator.reinterprets(it) }.count { change -> change.fieldName.let { newData[it] != null } } +
                extraChanges.filter { FieldDataMigrator.reinterprets(it) }.count { change -> change.fieldName.let { newExtra[it] != null } })
            meaningChanges.mapNotNull { it.fieldName }.filter { extra[it] != null }.forEach { changedMeaning += it }

            val name = entry.name?.let { if (it.length > nameLimit) it.take(nameLimit).trimEnd() else it }
            if (name != entry.name) namesCut++

            var filled = false
            required.filter { name -> newData[name] == null && startedAt(newState, FieldContainer.DATA, name) == null }
                .forEach { name ->
                    val given = fill[name]
                    if (given != null) {
                        newData[name] = given
                        filledValues++
                        filled = true
                    } else {
                        missing.merge(name, 1, Int::plus)
                    }
                }

            // A value converted to the field's new form is a change too
            if (removedData.isNotEmpty() || removedExtra.isNotEmpty() || filled || newData != stored || newExtra != storedExtra || name != entry.name) {
                updated.add(entry.copy(
                    name = name,
                    data = JsonUtils.toJSONObject(newData).toString(),
                    extra = newExtra.takeIf { it.isNotEmpty() }?.let { JsonUtils.toJSONObject(it).toString() },
                    state = newState?.takeIf { it.length() > 0 }?.toString()
                ))
            }
        }

        return Plan(updated, deleted, removedValues, filledValues, missing, reinterpreted, changedMeaning.toList(),
            namesCut = namesCut, nameLimit = nameLimit, nameCollisions = if (new.nameUnique) collisions(entries, deleted, updated) else emptyList(),
            jsonWrapped = jsonWrapped)
    }

    /**
     * The unique names the kept entries would share once [updated] is written, a cut name among
     * them: two entries that already shared one are no doing of the cut.
     */
    private fun collisions(entries: List<ToolDataEntity>, deleted: List<ToolDataEntity>, updated: List<ToolDataEntity>): List<String> {
        val gone = deleted.map { it.id }.toSet()
        val byId = updated.associateBy { it.id }
        val kept = entries.filter { it.id !in gone }.map { (byId[it.id] ?: it) to it }
        return kept.filter { (after, _) -> after.name != null }
            .groupBy { (after, _) -> app.treelune.core.fields.CoreFields.uniqueKey(after.name!!) }
            .values.filter { group -> group.size > 1 && group.any { (after, before) -> after.name != before.name } }
            .map { group -> group.first().first.name!! }
    }

    /**
     * The fields of [container] that had a value before and have none after, a stored one or a
     * running one; the running ones that lose their value are taken out of [newState].
     */
    private fun removed(
        before: Map<String, Any?>,
        after: Map<String, Any?>,
        state: JSONObject?,
        newState: JSONObject?,
        container: FieldContainer,
        changes: List<FieldChange>,
        strategies: Map<FieldChange, MigrationStrategy>
    ): Set<String> {
        val stored = before.keys.filter { before[it] != null && after[it] == null }.toSet()
        // A running field has no stored value to lose: whether it keeps its meaning is whether
        // the change strips the field outright (the type changed, the field is gone)
        val stripped = changes.filter { strategies[it] == MigrationStrategy.STRIP_FIELD }.mapNotNull { it.fieldName }.toSet()
        val running = stripped.filter { startedAt(state, container, it) != null }.toSet()
        running.forEach { name ->
            val byContainer = newState?.optJSONObject(EntrySchemaGenerator.RUNNING_KEY)
            byContainer?.optJSONObject(container.key)?.let { fields ->
                fields.remove(name)
                if (fields.length() == 0) byContainer.remove(container.key)
            }
            if (byContainer != null && byContainer.length() == 0) newState.remove(EntrySchemaGenerator.RUNNING_KEY)
        }
        return stored + running
    }

    private fun startedAt(state: JSONObject?, container: FieldContainer, field: String): Long? =
        app.treelune.core.fields.RunningDurations.startedAt(state, container, field)

    /** The field a change is about. */
    private val FieldChange.fieldName: String?
        get() = when (this) {
            is FieldChange.Added -> field.name
            is FieldChange.Removed -> name
            is FieldChange.TypeChanged -> name
            is FieldChange.ChoiceOptionsRemoved -> name
            is FieldChange.ScaleRangeChanged -> name
            is FieldChange.ChoiceShapeChanged -> name
            is FieldChange.ReferenceShapeChanged -> name
            is FieldChange.CosmeticChange -> name
            is FieldChange.ConfigRestricted -> name
            is FieldChange.ReferenceTargetNarrowed -> name
        }
}
