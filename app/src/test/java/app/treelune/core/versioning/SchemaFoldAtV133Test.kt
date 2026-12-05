package app.treelune.core.versioning

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** What v133 promises of a Schema's boxes: one folded only to fit becomes open, the others keep their folding. */
class SchemaFoldAtV133Test {

    @Test
    fun `a box folded only to fit loses its fold, the others keep theirs`() {
        val config = """{"nodes": [{"id": "a", "fold": "folded"}, {"id": "b", "fold": "open"}, {"id": "c", "fold": "fit"}, {"id": "d"}]}"""
        val nodes = JSONObject(SchemaFoldAtV133.toolConfig("schema", config)!!).getJSONArray("nodes")
        assertEquals("folded", nodes.getJSONObject(0).getString("fold"))
        assertEquals("open", nodes.getJSONObject(1).getString("fold"))
        assertFalse(nodes.getJSONObject(2).has("fold"))
        assertFalse(nodes.getJSONObject(3).has("fold"))
    }

    @Test
    fun `nothing changes in a schema without it, nor in another tool`() {
        assertNull(SchemaFoldAtV133.toolConfig("schema", """{"nodes": [{"id": "a", "fold": "folded"}, {"id": "d"}]}"""))
        assertNull(SchemaFoldAtV133.toolConfig("notes", """{"nodes": [{"id": "a", "fold": "fit"}]}"""))
    }
}
