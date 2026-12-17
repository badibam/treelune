package app.treelune.core.fields

import app.treelune.core.tools.EntryGrouping
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The fields of a config being edited: one just added, without a name or a type yet, is left out
 * of what the form offers of the others, the form staying up.
 */
class DraftFieldsTest {

    private val choice = """{"name": "mood", "display_name": "Mood", "type": "CHOICE", "config": {"options": [{"value": "good"}, {"value": "bad"}]}}"""

    @Test
    fun aFieldJustAdded_isLeftOut_theOthersRead() {
        val draft = JSONArray("""[{}, {"type": "TEXT"}, {"display_name": "Half"}, {"display_name": "", "type": "CHOICE"}, $choice, {"display_name": "Odd", "type": "NOTHING"}]""")
        assertEquals(listOf("mood"), draft.draftFieldDefinitions().map { it.name })
        assertEquals(listOf("mood"), EntryGrouping.fields(JSONObject().put("extra_fields", draft)).map { it.name })
    }
}
