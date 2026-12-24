package app.treelune.core.versioning

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.MigrationDatabase
import app.treelune.core.look.TileShow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The migration 139 -> 140 run on the app's SQLite, over the tables it touches as they stood at
 * v139: each thing's tile, a zone's pieces by the kind of their thing, and the history's copies.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TileShowAtV140MigrationTest {

    private val former = """{"icon":"alone","with":"name","with_place":"beside","content":"summary_body"}"""

    private fun one(database: MigrationDatabase, sql: String): String =
        database.query(sql).use { cursor -> assertTrue(sql, cursor.moveToFirst()); cursor.getString(0) }
    private fun said(show: JSONObject) = TileShow.short(TileShow.read(show.toString())!!)

    @Test
    fun everyTile_andItsCopies_areTicked_aConfigThatDoesNotReadLeftAsItWas() {
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "tiles").apply { delete() }
        BundledSQLiteDriver().open(file.path).use { connection ->
            val database = MigrationDatabase(connection)
            val config = """{"name":"L","tile_size":"4x1","tile_show":$former}"""
            val piece = """[{"part":"title","x":0,"y":0,"width":2,"height":1,"layout":"icon"},{"part":"piece","x":2,"y":0,"width":2,"height":1,"thing":"r","show":{"icon":"alone","with":"action","with_place":"beside","content":"none"}}]"""
            listOf(
                "CREATE TABLE tool_instances (id TEXT NOT NULL PRIMARY KEY, tooltype TEXT NOT NULL, config_json TEXT NOT NULL)",
                "CREATE TABLE routines (id TEXT NOT NULL PRIMARY KEY, tile_size TEXT NOT NULL, tile_show TEXT NOT NULL, usage TEXT NOT NULL)",
                "CREATE TABLE zones (id TEXT NOT NULL PRIMARY KEY, tile_parts TEXT NOT NULL)",
                "CREATE TABLE history_rows (id INTEGER PRIMARY KEY AUTOINCREMENT, table_name TEXT NOT NULL, before TEXT, after TEXT)"
            ).forEach { database.execSQL(it) }
            listOf("variables", "tasks", "readouts").forEach { table ->
                database.execSQL("CREATE TABLE $table (id TEXT NOT NULL PRIMARY KEY, tile_size TEXT NOT NULL, tile_show TEXT NOT NULL)")
                database.execSQL("INSERT INTO $table VALUES (?, '4x1', ?)", arrayOf<Any?>(table, former))
            }
            database.execSQL("INSERT INTO tool_instances VALUES ('l', 'list', ?), ('broken', 'list', '{')", arrayOf<Any?>(config))
            database.execSQL("INSERT INTO routines VALUES ('r', '4x3', ?, 'alone_or_conversation')", arrayOf<Any?>(former))
            database.execSQL("INSERT INTO zones VALUES ('z', ?)", arrayOf<Any?>(piece))
            database.execSQL("INSERT INTO history_rows (table_name, before, after) VALUES ('tool_instances', NULL, ?)", arrayOf<Any?>(JSONObject().put("id", "l").put("tooltype", "list").put("config_json", config).toString()))
            database.execSQL("INSERT INTO history_rows (table_name, before, after) VALUES ('zones', ?, NULL)", arrayOf<Any?>(JSONObject().put("id", "z").put("tile_parts", piece).toString()))

            AppDatabase.MIGRATION_139_140.migrate(connection)

            fun column(table: String, id: String) = said(JSONObject(one(database, "SELECT tile_show FROM $table WHERE id = '$id'")))
            fun pieceOf(parts: String) = said(JSONArray(parts).getJSONObject(1).getJSONObject("show"))
            assertEquals("icon,name,summary buttons=add beside", said(JSONObject(one(database, "SELECT config_json FROM tool_instances WHERE id = 'l'")).getJSONObject("tile_show")))
            assertEquals("{", one(database, "SELECT config_json FROM tool_instances WHERE id = 'broken'"))
            assertEquals("icon,name,summary beside", column("variables", "variables"))
            assertEquals("icon,name,summary beside", column("readouts", "readouts"))
            assertEquals("icon,name,summary buttons=start beside", column("tasks", "tasks"))
            assertEquals("icon,name,summary,body buttons=start beside", column("routines", "r"))
            assertEquals("icon buttons=start beside", pieceOf(one(database, "SELECT tile_parts FROM zones")))
            val tool = JSONObject(one(database, "SELECT after FROM history_rows WHERE table_name = 'tool_instances'"))
            assertEquals("icon,name,summary buttons=add beside", said(JSONObject(tool.getString("config_json")).getJSONObject("tile_show")))
            assertEquals("icon buttons=start beside", pieceOf(JSONObject(one(database, "SELECT before FROM history_rows WHERE table_name = 'zones'")).getString("tile_parts")))
        }
        file.delete()
    }
}
