package app.treelune.core.fields.settings

import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The config a declaration's defaults make, in the JSON types its schema asks for (SettingDefaults). */
class SettingDefaultsTest {

    /**
     * A FILE field's kinds, several options by default, are a JSON array. Asked of the value held,
     * not of its text: the JVM's org.json writes a Kotlin list as an array where Android writes
     * the text "[IMAGE]", which the schema refuses.
     */
    @Test
    fun of_aDefaultOfSeveralOptions_isAnArray() {
        val config = SettingDefaults.of(FieldTypeSettings.configNodes(FieldType.FILE) { it })
        val kinds = config.get(FileField.KINDS)
        assertTrue("${kinds.javaClass.name} is no JSON array", kinds is JSONArray)
        assertEquals(listOf("IMAGE"), JsonUtils.toList(kinds))
        // A single option stays its own value
        assertEquals(FileField.COPIED, config.get(FileField.STORAGE))
    }
}
