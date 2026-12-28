package app.treelune.core.database

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import android.content.Context
import app.treelune.core.database.dao.ZoneDao
import app.treelune.core.database.dao.ToolInstanceDao
import app.treelune.core.database.dao.BaseToolDataDao
import app.treelune.core.database.dao.AppSettingsCategoryDao
import app.treelune.core.database.dao.LogDao
import app.treelune.core.database.dao.VariableDao
import app.treelune.core.database.entities.Zone
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.database.entities.AppSettingsCategory
import app.treelune.core.database.entities.LogEntry
import app.treelune.core.database.entities.VariableEntity
import app.treelune.core.ai.database.AIDao
import app.treelune.core.ai.database.AISessionEntity
import app.treelune.core.ai.database.SessionMessageEntity
import app.treelune.core.files.FileEntity
import app.treelune.core.files.FileDao
import app.treelune.core.ai.database.AIProviderConfigEntity
import app.treelune.core.ai.database.RoutineEntity
import app.treelune.core.ai.database.AITypeConverters
import app.treelune.core.ai.database.MessageTypeConverters
import app.treelune.core.utils.LogManager
import app.treelune.core.versioning.AILimitsAtV32
import app.treelune.core.versioning.AILimitsAtV34
import app.treelune.core.versioning.AILimitsAtV64
import app.treelune.core.versioning.AILimitsAtV98
import app.treelune.core.versioning.DateFieldBounds
import app.treelune.core.versioning.SettingsAtV33
import app.treelune.core.versioning.ChoiceOptionsAtV37
import app.treelune.core.versioning.FieldsAtV36
import app.treelune.core.versioning.NumericDecimalsAtV38
import app.treelune.core.versioning.ToolConfigsAtV39
import app.treelune.core.versioning.CatchUpAtV41
import app.treelune.core.versioning.FormatNullsAtV42
import app.treelune.core.versioning.ScheduleDatesAtV51
import app.treelune.core.versioning.ConditionsAtV52
import app.treelune.core.versioning.GridAtV53
import app.treelune.core.versioning.ZoneGridAtV54
import app.treelune.core.versioning.UiAppearanceAtV55
import app.treelune.core.versioning.UiSizeStepAtV56
import app.treelune.core.versioning.UiThemeModeAtV57
import app.treelune.core.versioning.UiHueShiftAtV58
import app.treelune.core.versioning.TextLengthAtV61
import app.treelune.core.versioning.GroupsAtV62
import app.treelune.core.versioning.TrackingUnitAtV43
import app.treelune.core.versioning.PointerAtV44
import app.treelune.core.versioning.EnrichmentTextAtV45
import app.treelune.core.versioning.PointerAtV46
import app.treelune.core.versioning.VariableValidationAtV49
import app.treelune.core.versioning.FormerDefaultIcons
import app.treelune.core.versioning.KeyCaseRenames
import app.treelune.core.ai.data.LegacyCatchUp

@Database(
    entities = [
        Zone::class,
        ToolInstance::class,
        ToolDataEntity::class,
        AppSettingsCategory::class,
        AISessionEntity::class,
        SessionMessageEntity::class,
        AIProviderConfigEntity::class,
        RoutineEntity::class,
        LogEntry::class,
        VariableEntity::class,
        FileEntity::class,
        app.treelune.core.mcp.McpClientEntity::class,
        app.treelune.core.mcp.McpTokenEntity::class,
        app.treelune.core.identities.IdentityEntity::class,
        app.treelune.core.history.HistoryStepEntity::class,
        app.treelune.core.history.HistoryRowEntity::class,
        app.treelune.core.apis.ApiEntity::class,
        app.treelune.core.tasks.TaskEntity::class,
        app.treelune.core.tasks.TaskRunEntity::class,
        app.treelune.core.events.EventEntity::class,
        app.treelune.core.triggers.ConditionJudgementEntity::class,
        app.treelune.core.readouts.ReadoutEntity::class,
        app.treelune.core.widgets.WidgetEntity::class,
        app.treelune.core.background.BackgroundEntity::class,
        app.treelune.core.background.BackgroundStateEntity::class
        // Note: Tool entities will be added dynamically
        // via build system and ToolTypeRegistry
    ],
    version = AppDatabase.VERSION,
    exportSchema = false
)
@androidx.room.TypeConverters(
    AITypeConverters::class,
    MessageTypeConverters::class
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun zoneDao(): ZoneDao
    abstract fun toolInstanceDao(): ToolInstanceDao
    abstract fun toolDataDao(): BaseToolDataDao
    abstract fun appSettingsCategoryDao(): AppSettingsCategoryDao
    abstract fun aiDao(): AIDao
    abstract fun logDao(): LogDao
    abstract fun variableDao(): VariableDao
    abstract fun fileDao(): FileDao
    abstract fun mcpDao(): app.treelune.core.mcp.McpDao
    abstract fun identityDao(): app.treelune.core.identities.IdentityDao
    abstract fun historyDao(): app.treelune.core.history.HistoryDao
    abstract fun apiDao(): app.treelune.core.apis.ApiDao
    abstract fun taskDao(): app.treelune.core.tasks.TaskDao
    abstract fun eventDao(): app.treelune.core.events.EventDao
    abstract fun readoutDao(): app.treelune.core.readouts.ReadoutDao
    abstract fun conditionJudgementDao(): app.treelune.core.triggers.ConditionJudgementDao
    abstract fun widgetDao(): app.treelune.core.widgets.WidgetDao
    abstract fun backgroundDao(): app.treelune.core.background.BackgroundDao

    companion object {
        /**
         * Database schema version, which the @Database annotation above reads. Backups record
         * it, and an import transforms its data from the version it records.
         */
        const val VERSION = 145

        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * Room database migrations
         *
         * Architecture:
         * - Migrations are explicit and manual (no discovery pattern)
         * - Each migration handles SQL schema changes only
         * - JSON data transformations handled by JsonTransformers (not Room)
         * - Minimum supported version: 9 (older versions require clean install)
         *
         * Migration history:
         * - v9 → v10: No schema changes
         * - v10 → v11: Fix SchedulePattern JSON serialization
         * - v11 → v12: Add log_entries table for in-app logging
         */

        private val MIGRATION_9_10 = object : ConnectionMigration(9, 10) {
            override fun migrate(database: MigrationDatabase) {
                // Empty migration - no schema changes in this version
                // Version bump only for consistency with app versioning
                LogManager.database("MIGRATION 9->10: No schema changes")
            }
        }

        private val MIGRATION_10_11 = object : ConnectionMigration(10, 11) {
            override fun migrate(database: MigrationDatabase) {
                // Fix SchedulePattern serialization format in JSONs
                // Old format: "type":"com.assistant.core.utils.SchedulePattern.SpecificDates"
                // New format: "type":"SpecificDates"
                // This migration updates all schedule JSONs in automations and tool_data

                LogManager.database("MIGRATION 10->11: Fixing SchedulePattern type names in JSONs")

                // 1. Update automations table (schedule column)
                // Check if table exists first (could be fresh install or renamed table)
                val tableExistsCursor = database.query(
                    "SELECT name FROM sqlite_master WHERE type='table' AND (name='automations' OR name='ai_automations')"
                )
                val tableName = if (tableExistsCursor.moveToFirst()) {
                    tableExistsCursor.getString(0)
                } else {
                    null
                }
                tableExistsCursor.close()

                var routineCount = 0
                if (tableName != null) {
                    val routineCursor = database.query(
                        "SELECT id, schedule FROM $tableName WHERE schedule IS NOT NULL AND schedule LIKE '%com.assistant.core.utils.SchedulePattern%'"
                    )
                    while (routineCursor.moveToNext()) {
                        val id = routineCursor.getString(0)
                        val oldSchedule = routineCursor.getString(1)

                        val newSchedule = app.treelune.core.versioning.JsonTransformers.fixSchedulePatternTypes(oldSchedule)
                        database.execSQL(
                            "UPDATE $tableName SET schedule = ? WHERE id = ?",
                            arrayOf(newSchedule, id)
                        )
                        routineCount++
                    }
                    routineCursor.close()
                } else {
                    LogManager.database("MIGRATION 10->11: No automations table found (fresh install or already migrated)")
                }
                LogManager.database("MIGRATION 10->11: Fixed $routineCount automation schedules")

                // 2. Update tool_data table (data column, for Messages tool with schedule field)
                val toolDataCursor = database.query(
                    "SELECT id, data FROM tool_data WHERE data IS NOT NULL AND data LIKE '%com.assistant.core.utils.SchedulePattern%'"
                )
                var toolDataCount = 0
                while (toolDataCursor.moveToNext()) {
                    val id = toolDataCursor.getString(0)
                    val oldData = toolDataCursor.getString(1)

                    val newData = app.treelune.core.versioning.JsonTransformers.fixSchedulePatternTypes(oldData)
                    database.execSQL(
                        "UPDATE tool_data SET data = ? WHERE id = ?",
                        arrayOf(newData, id)
                    )
                    toolDataCount++
                }
                toolDataCursor.close()
                LogManager.database("MIGRATION 10->11: Fixed $toolDataCount tool_data entries")

                LogManager.database("MIGRATION 10->11: SchedulePattern type names migration complete")
            }
        }

        /**
         * Migration 11 -> 12: Add log_entries table
         * For in-app error logging and debugging
         *
         * Note: Column order MUST match exactly the field declaration order in LogEntry.kt
         * Room is strict about column ordering
         */
        private val MIGRATION_11_12 = object : ConnectionMigration(11, 12) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 11->12: Creating log_entries table")

                // Drop table if it exists (clean slate for migration)
                database.execSQL("DROP TABLE IF EXISTS log_entries")

                // Create table with columns in EXACT order of LogEntry.kt fields
                // Order: id, timestamp, level, tag, message, throwableMessage
                database.execSQL("""
                    CREATE TABLE log_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        level TEXT NOT NULL,
                        tag TEXT NOT NULL,
                        message TEXT NOT NULL,
                        throwableMessage TEXT
                    )
                """.trimIndent())

                // Create index on timestamp for efficient queries
                database.execSQL("""
                    CREATE INDEX index_log_entries_timestamp
                    ON log_entries(timestamp)
                """.trimIndent())

                LogManager.database("MIGRATION 11->12: log_entries table created successfully")
            }
        }

        /**
         * Migration 12 → 13: Clean segments_texts from transcription metadata
         *
         * Problem: segments_texts in transcription_metadata duplicates the full text
         * already stored in the field, doubling data size unnecessarily.
         *
         * Solution: Remove segments_texts from all transcription_metadata in tool_data
         */
        private val MIGRATION_12_13 = object : ConnectionMigration(12, 13) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 12->13: Starting - Cleaning segments_texts from transcription metadata", "INFO")

                // Get all tool_data entries with transcription_metadata
                val cursor = database.query(
                    "SELECT id, data FROM tool_data WHERE data LIKE '%transcription_metadata%'"
                )

                val totalEntries = cursor.count
                LogManager.database("MIGRATION 12->13: Found $totalEntries entries with transcription_metadata", "INFO")

                var cleanedCount = 0
                var errorCount = 0

                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val dataJson = cursor.getString(1)

                    try {
                        val dataObj = org.json.JSONObject(dataJson)
                        val metadata = dataObj.optJSONObject("transcription_metadata")

                        if (metadata != null) {
                            // Iterate through all fields in metadata
                            val fieldNames = metadata.keys()
                            var modified = false
                            var fieldsCleanedInEntry = 0

                            while (fieldNames.hasNext()) {
                                val fieldName = fieldNames.next()
                                val fieldMetadata = metadata.optJSONObject(fieldName)

                                // Remove segments_texts if present
                                if (fieldMetadata?.has("segments_texts") == true) {
                                    fieldMetadata.remove("segments_texts")
                                    modified = true
                                    fieldsCleanedInEntry++
                                }
                            }

                            // Update DB if modified
                            if (modified) {
                                database.execSQL(
                                    "UPDATE tool_data SET data = ? WHERE id = ?",
                                    arrayOf(dataObj.toString(), id)
                                )
                                cleanedCount++
                                LogManager.database("MIGRATION 12->13: Cleaned $fieldsCleanedInEntry field(s) in entry $id", "DEBUG")
                            }
                        }
                    } catch (e: Exception) {
                        errorCount++
                        LogManager.database("MIGRATION 12->13: Failed to clean entry $id: ${e.message}", "ERROR", e)
                    }
                }
                cursor.close()

                LogManager.database("MIGRATION 12->13: Completed - Cleaned $cleanedCount entries ($errorCount errors)", "INFO")
            }
        }

        /**
         * Migration 13 → 14: Add tool_executions table
         *
         * Problem: Messages tool stores execution history in JSON array within tool_data.data
         * - Unlimited growth in JSON
         * - Heavy impact on AI tokens (POINTER/USE enrichments send full history)
         * - Not reusable for other tooltypes (Goals, Alerts, Questionnaires)
         * - Difficult to query/filter/paginate
         *
         * Solution: Separate table tool_executions for execution history
         * - Migrates existing Messages executions to new table
         * - Removes executions array from Messages tool_data
         */
        private val MIGRATION_13_14 = object : ConnectionMigration(13, 14) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 13->14: Starting - Creating tool_executions table", "INFO")

                // 1. Create tool_executions table
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS tool_executions (
                        id TEXT PRIMARY KEY NOT NULL,
                        tool_instance_id TEXT NOT NULL,
                        tooltype TEXT NOT NULL,
                        template_data_id TEXT NOT NULL,
                        scheduled_time INTEGER,
                        execution_time INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        snapshot_data TEXT NOT NULL,
                        execution_result TEXT NOT NULL,
                        triggered_by TEXT NOT NULL,
                        metadata TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        FOREIGN KEY(tool_instance_id) REFERENCES tool_instances(id) ON DELETE CASCADE,
                        FOREIGN KEY(template_data_id) REFERENCES tool_data(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                // 2. Create indexes (matching Entity @Index definitions with Room naming)
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_executions_tool_instance_id ON tool_executions(tool_instance_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_executions_template_data_id ON tool_executions(template_data_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_executions_execution_time ON tool_executions(execution_time)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_executions_status ON tool_executions(status)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_executions_tool_instance_id_execution_time ON tool_executions(tool_instance_id, execution_time)")

                LogManager.database("MIGRATION 13->14: tool_executions table created with indexes", "INFO")

                // 3. Update Messages tool instances config to add execution_schema_id
                val configCursor = database.query(
                    "SELECT id, config_json FROM tool_instances WHERE tool_type = 'messages'"
                )

                var configUpdateCount = 0
                while (configCursor.moveToNext()) {
                    val instanceId = configCursor.getString(0)
                    val configJson = configCursor.getString(1)

                    try {
                        val configObj = org.json.JSONObject(configJson)

                        // Add execution_schema_id if not already present
                        if (!configObj.has("execution_schema_id")) {
                            configObj.put("execution_schema_id", "messages_execution")

                            database.execSQL(
                                "UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf(configObj.toString(), instanceId)
                            )
                            configUpdateCount++
                        }
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 13->14: Failed to update config for instance $instanceId: ${e.message}", "ERROR", e)
                    }
                }
                configCursor.close()

                LogManager.database("MIGRATION 13->14: Updated $configUpdateCount Messages instance configs with execution_schema_id", "INFO")

                // 4. Migrate existing Messages executions from tool_data to tool_executions
                val cursor = database.query(
                    "SELECT id, tool_instance_id, data FROM tool_data WHERE tooltype = 'messages' AND data LIKE '%executions%'"
                )

                var migratedCount = 0
                var errorCount = 0

                while (cursor.moveToNext()) {
                    val templateDataId = cursor.getString(0)
                    val toolInstanceId = cursor.getString(1)
                    val dataJson = cursor.getString(2)

                    try {
                        val dataObj = org.json.JSONObject(dataJson)
                        val executions = dataObj.optJSONArray("executions")

                        if (executions != null && executions.length() > 0) {
                            // Migrate each execution to tool_executions table
                            for (i in 0 until executions.length()) {
                                val execution = executions.getJSONObject(i)

                                // Extract execution fields
                                val executionId = java.util.UUID.randomUUID().toString()
                                val executionTime = execution.optLong("timestamp", System.currentTimeMillis())
                                val status = if (execution.optBoolean("read", false)) "completed" else "pending"

                                // Build snapshot_data (template content at execution time)
                                val snapshotData = org.json.JSONObject().apply {
                                    put("title", dataObj.optString("title", ""))
                                    put("content", dataObj.optString("content", ""))
                                    put("priority", dataObj.optString("priority", "default"))
                                }.toString()

                                // Build execution_result
                                val executionResult = org.json.JSONObject().apply {
                                    put("read", execution.optBoolean("read", false))
                                    put("archived", execution.optBoolean("archived", false))
                                    put("notification_sent", true) // Assume sent if in history
                                }.toString()

                                // Build metadata
                                val metadata = org.json.JSONObject().apply {
                                    // Empty for now, can store errors or additional context later
                                }.toString()

                                // Insert into tool_executions
                                database.execSQL(
                                    """INSERT INTO tool_executions
                                        (id, tool_instance_id, tooltype, template_data_id, scheduled_time, execution_time,
                                         status, snapshot_data, execution_result, triggered_by, metadata, created_at, updated_at)
                                       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                                    arrayOf<Any?>(
                                        executionId,
                                        toolInstanceId,
                                        "messages",
                                        templateDataId,
                                        null, // scheduled_time unknown for historical data
                                        executionTime,
                                        status,
                                        snapshotData,
                                        executionResult,
                                        "SCHEDULE", // Assume scheduled since Messages use scheduling
                                        metadata,
                                        executionTime, // created_at = execution_time (best guess)
                                        executionTime  // updated_at = execution_time
                                    )
                                )
                                migratedCount++
                            }

                            // Remove executions array from tool_data using transformer
                            // This ensures consistency between migration and backup imports
                            val cleanedData = app.treelune.core.versioning.JsonTransformers.transformToolData(
                                dataObj.toString(),
                                "messages",
                                13,
                                14
                            )
                            database.execSQL(
                                "UPDATE tool_data SET data = ? WHERE id = ?",
                                arrayOf(cleanedData, templateDataId)
                            )
                        }
                    } catch (e: Exception) {
                        errorCount++
                        LogManager.database("MIGRATION 13->14: Failed to migrate executions for template $templateDataId: ${e.message}", "ERROR", e)
                    }
                }
                cursor.close()

                LogManager.database("MIGRATION 13->14: Completed - Migrated $migratedCount executions ($errorCount errors)", "INFO")
            }
        }

        /**
         * Migration 14 → 15: Remove schema_id from Messages data.properties
         *
         * Problem: Messages tool had schema_id in data.properties, inconsistent with other tooltypes
         * - Tracking, Journal, Note tools don't have schema_id in data.properties
         * - schema_id should only exist at entry root level (systemManaged)
         * - Having it in data.properties is confusing and redundant
         *
         * Solution: Remove schema_id from data object for all Messages entries
         * - Uses JsonTransformers.transformToolData() for consistent transformation
         * - Only affects Messages tooltype entries
         */
        private val MIGRATION_14_15 = object : ConnectionMigration(14, 15) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 14->15: Starting - Removing schema_id from Messages data.properties", "INFO")

                // Get all Messages tool_data entries
                val cursor = database.query(
                    "SELECT id, data FROM tool_data WHERE tooltype = 'messages'"
                )

                val totalEntries = cursor.count
                LogManager.database("MIGRATION 14->15: Found $totalEntries Messages entries", "INFO")

                var cleanedCount = 0
                var errorCount = 0

                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val dataJson = cursor.getString(1)

                    try {
                        // Use JsonTransformers to apply transformation v14->v15
                        val transformedJson = app.treelune.core.versioning.JsonTransformers.transformToolData(
                            json = dataJson,
                            tooltype = "messages",
                            fromVersion = 14,
                            toVersion = 15
                        )

                        // Update only if transformation actually changed the data
                        if (transformedJson != dataJson) {
                            database.execSQL(
                                "UPDATE tool_data SET data = ? WHERE id = ?",
                                arrayOf(transformedJson, id)
                            )
                            cleanedCount++
                            LogManager.database("MIGRATION 14->15: Cleaned schema_id from entry $id", "DEBUG")
                        }
                    } catch (e: Exception) {
                        errorCount++
                        LogManager.database("MIGRATION 14->15: Failed to clean entry $id: ${e.message}", "ERROR", e)
                    }
                }
                cursor.close()

                LogManager.database("MIGRATION 14->15: Completed - Cleaned $cleanedCount entries ($errorCount errors)", "INFO")
            }
        }

        /**
         * Migration 15 → 16: Add updatedAt column to automations table
         *
         * Problem: RoutineScheduler uses lastExecutionTime to calculate next execution
         * - When automation is disabled then re-enabled, it may execute for all missed periods
         * - No way to track when automation config/schedule was last modified
         *
         * Solution: Add updatedAt timestamp to track last modification
         * - Set on create, update, enable, disable operations
         * - RoutineScheduler uses max(lastExecutionTime, updatedAt) as reference
         * - Skips executions that would have occurred before last modification
         * - For existing automations at migration time: set to now (safe default)
         */
        private val MIGRATION_15_16 = object : ConnectionMigration(15, 16) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 15->16: Starting - Adding updatedAt to automations + appStateSnapshot to ai_sessions", "INFO")

                // 1. Add updatedAt column to automations with default value 0
                database.execSQL("""
                    ALTER TABLE automations
                    ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0
                """)

                // 2. Set updatedAt = now for existing automations
                // Rationale: Safer to start fresh from migration time than risk executing missed periods
                val now = System.currentTimeMillis()
                database.execSQL("""
                    UPDATE automations
                    SET updatedAt = $now
                    WHERE updatedAt = 0
                """)

                val cursorRoutines = database.query("SELECT COUNT(*) FROM automations")
                val routinesCount = if (cursorRoutines.moveToFirst()) cursorRoutines.getInt(0) else 0
                cursorRoutines.close()

                LogManager.database("MIGRATION 15->16: Updated $routinesCount automations with updatedAt = now", "INFO")

                // 3. Add appStateSnapshot column to ai_sessions (nullable, default NULL)
                database.execSQL("""
                    ALTER TABLE ai_sessions
                    ADD COLUMN appStateSnapshot TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 15->16: Completed - Added appStateSnapshot column to ai_sessions", "INFO")
            }
        }

        /**
         * Migration 16 → 17: Replace tokensUsed with tokensJson and costJson in ai_sessions
         *
         * Problem: tokensUsed: Int? doesn't capture token breakdown (uncached input, cache write, cache read, output)
         * - Cannot display detailed token usage
         * - Cannot calculate accurate costs
         * - Requires recalculation from messages every time
         *
         * Solution: Store comprehensive token and cost breakdowns
         * - tokensJson: Always available (from API responses)
         * - costJson: Calculated when model prices available
         * - Incremental updates when messages added
         */
        private val MIGRATION_16_17 = object : ConnectionMigration(16, 17) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 16->17: Starting - Replacing tokensUsed with tokensJson and costJson", "INFO")

                // 1. Add new columns (nullable, will be populated incrementally as sessions run)
                database.execSQL("""
                    ALTER TABLE ai_sessions
                    ADD COLUMN tokensJson TEXT DEFAULT NULL
                """)

                database.execSQL("""
                    ALTER TABLE ai_sessions
                    ADD COLUMN costJson TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 16->17: Added tokensJson and costJson columns", "INFO")

                // 2. Drop old tokensUsed column
                // SQLite doesn't support DROP COLUMN directly before version 3.35.0
                // Use table recreation pattern for compatibility

                // Create new table with correct schema
                database.execSQL("""
                    CREATE TABLE ai_sessions_new (
                        id TEXT PRIMARY KEY NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        requireValidation INTEGER NOT NULL DEFAULT 0,
                        phase TEXT NOT NULL DEFAULT 'IDLE',
                        waitingContextJson TEXT DEFAULT NULL,
                        totalRoundtrips INTEGER NOT NULL DEFAULT 0,
                        lastEventTime INTEGER NOT NULL DEFAULT 0,
                        lastUserInteractionTime INTEGER NOT NULL DEFAULT 0,
                        automationId TEXT DEFAULT NULL,
                        scheduledExecutionTime INTEGER DEFAULT NULL,
                        providerId TEXT NOT NULL,
                        providerSessionId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        lastActivity INTEGER NOT NULL,
                        isActive INTEGER NOT NULL,
                        endReason TEXT DEFAULT NULL,
                        appStateSnapshot TEXT DEFAULT NULL,
                        tokensJson TEXT DEFAULT NULL,
                        costJson TEXT DEFAULT NULL
                    )
                """)

                // Copy data from old table to new table (excluding tokensUsed)
                database.execSQL("""
                    INSERT INTO ai_sessions_new (
                        id, name, type, requireValidation, phase, waitingContextJson,
                        totalRoundtrips, lastEventTime, lastUserInteractionTime,
                        automationId, scheduledExecutionTime, providerId, providerSessionId,
                        createdAt, lastActivity, isActive, endReason, appStateSnapshot,
                        tokensJson, costJson
                    )
                    SELECT
                        id, name, type, requireValidation, phase, waitingContextJson,
                        totalRoundtrips, lastEventTime, lastUserInteractionTime,
                        automationId, scheduledExecutionTime, providerId, providerSessionId,
                        createdAt, lastActivity, isActive, endReason, appStateSnapshot,
                        NULL, NULL
                    FROM ai_sessions
                """)

                // Drop old table
                database.execSQL("DROP TABLE ai_sessions")

                // Rename new table
                database.execSQL("ALTER TABLE ai_sessions_new RENAME TO ai_sessions")

                // Recreate indexes
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_isActive ON ai_sessions(isActive)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_type ON ai_sessions(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_lastActivity ON ai_sessions(lastActivity)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_automationId ON ai_sessions(automationId)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_phase ON ai_sessions(phase)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_endReason ON ai_sessions(endReason)")

                val cursorSessions = database.query("SELECT COUNT(*) FROM ai_sessions")
                val sessionsCount = if (cursorSessions.moveToFirst()) cursorSessions.getInt(0) else 0
                cursorSessions.close()

                LogManager.database("MIGRATION 16->17: Migrated $sessionsCount sessions (tokensUsed removed, tokensJson and costJson added)", "INFO")
                LogManager.database("MIGRATION 16->17: Completed - Token and cost data will be populated incrementally as sessions execute", "INFO")
            }
        }

        /**
         * Migration 17 → 18: Add groups system for zones and tools
         *
         * Problem: No organizational structure for tools and automations within zones
         * - Users need to group related tools/automations together
         * - Similar need at app level for grouping zones
         *
         * Solution: Two-level groups system
         * - Zone level: tool_groups (JSON array) for organizing tools and automations
         * - App level: zone_groups (in app_config JSON) for organizing zones
         * - Tool instances: group field (in config JSON via BaseSchemas)
         * - Routines: group column (nullable string)
         *
         * Implementation:
         * 1. Add tool_groups column to zones table (JSON array of group names)
         * 2. Add group column to automations table (nullable string reference)
         * 3. zone_groups will be added to app_config JSON by AppConfigService (no ALTER needed)
         * 4. Tool instances group field already handled by config JSON (no ALTER needed)
         */
        private val MIGRATION_17_18 = object : ConnectionMigration(17, 18) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 17->18: Starting - Adding groups system", "INFO")

                // 1. Add tool_groups column to zones (JSON array of group names)
                database.execSQL("""
                    ALTER TABLE zones
                    ADD COLUMN tool_groups TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 17->18: Added tool_groups column to zones", "INFO")

                // 2. Add group column to zones (nullable string linking to zone_groups in app_config)
                database.execSQL("""
                    ALTER TABLE zones
                    ADD COLUMN `group` TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 17->18: Added group column to zones", "INFO")

                // 3. Add group column to automations (nullable string linking to zone's tool_groups)
                database.execSQL("""
                    ALTER TABLE automations
                    ADD COLUMN `group` TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 17->18: Added group column to automations", "INFO")

                // 4. Add seedId column to ai_sessions (for CHAT sessions created from automation button)
                database.execSQL("""
                    ALTER TABLE ai_sessions
                    ADD COLUMN seedId TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 17->18: Added seedId column to ai_sessions", "INFO")

                // 5. Add custom_fields column to tool_data (JSON object for custom field values)
                database.execSQL("""
                    ALTER TABLE tool_data
                    ADD COLUMN custom_fields TEXT DEFAULT NULL
                """)

                LogManager.database("MIGRATION 17->18: Added custom_fields column to tool_data", "INFO")

                // Count affected records for logging
                val zonesCount = database.query("SELECT COUNT(*) FROM zones").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }
                val routinesCount = database.query("SELECT COUNT(*) FROM automations").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }
                val sessionsCount = database.query("SELECT COUNT(*) FROM ai_sessions").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }
                val toolDataCount = database.query("SELECT COUNT(*) FROM tool_data").use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }

                LogManager.database("MIGRATION 17->18: Completed - $zonesCount zones, $routinesCount automations, $sessionsCount sessions, and $toolDataCount tool_data entries ready", "INFO")
            }
        }

        /**
         * Migration 18 → 19: Remove transcription system
         *
         * Problem: Transcription is being moved to external app
         * - TranscriptionProviderConfigEntity table no longer needed
         * - transcription_metadata field in tool_data no longer needed
         *
         * Solution: Drop transcription-related database objects
         * - Drop transcription_provider_config table
         * - Remove transcription_metadata from all tool_data entries
         */
        private val MIGRATION_18_19 = object : ConnectionMigration(18, 19) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 18->19: Starting - Removing transcription system", "INFO")

                // 1. Drop transcription_provider_config table (if exists)
                database.execSQL("DROP TABLE IF EXISTS transcription_provider_config")
                LogManager.database("MIGRATION 18->19: Dropped transcription_provider_config table", "INFO")

                // 2. Remove transcription_metadata from all tool_data entries
                val cursor = database.query(
                    "SELECT id, data FROM tool_data WHERE data LIKE '%transcription_metadata%'"
                )

                val totalEntries = cursor.count
                LogManager.database("MIGRATION 18->19: Found $totalEntries entries with transcription_metadata", "INFO")

                var cleanedCount = 0
                var errorCount = 0

                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val dataJson = cursor.getString(1)

                    try {
                        val dataObj = org.json.JSONObject(dataJson)

                        // Remove transcription_metadata if present
                        if (dataObj.has("transcription_metadata")) {
                            dataObj.remove("transcription_metadata")

                            database.execSQL(
                                "UPDATE tool_data SET data = ? WHERE id = ?",
                                arrayOf(dataObj.toString(), id)
                            )
                            cleanedCount++
                            LogManager.database("MIGRATION 18->19: Cleaned transcription_metadata from entry $id", "DEBUG")
                        }
                    } catch (e: Exception) {
                        errorCount++
                        LogManager.database("MIGRATION 18->19: Failed to clean entry $id: ${e.message}", "ERROR", e)
                    }
                }
                cursor.close()

                LogManager.database("MIGRATION 18->19: Completed - Cleaned $cleanedCount entries ($errorCount errors)", "INFO")
            }
        }

        private val MIGRATION_19_20 = object : ConnectionMigration(19, 20) {
            override fun migrate(database: MigrationDatabase) {
                LogManager.database("MIGRATION 19->20: Version bump only - data migration handled in post-migration", "INFO")
                // No schema changes - just version bump
                // Actual data migration (filling null format values) happens in post-migration
                // after Room initialization, where we have access to Context for system detection
            }
        }

        private val MIGRATION_20_21 = object : ConnectionMigration(20, 21) {
            override fun migrate(database: MigrationDatabase) {
                // Messages refonte: a Messages instance is now one notification template, its
                // config holds what used to be a tool_data template entry, and its tool_data
                // holds the occurrences that used to be tool_executions rows.
                //
                // Nothing is converted. Pre-existing Messages instances were multi-template and
                // their configs cannot satisfy the new schema; the user chose a clean slate over
                // a conversion nobody would trust.
                //
                // tool_executions itself is not dropped here: the entity still exists at this
                // version, and Room validates the schema against its entities at startup.

                val dataCursor = database.query("SELECT COUNT(*) FROM tool_data WHERE tooltype = 'messages'")
                val deletedEntries = if (dataCursor.moveToFirst()) dataCursor.getInt(0) else 0
                dataCursor.close()

                val instanceCursor = database.query("SELECT COUNT(*) FROM tool_instances WHERE tool_type = 'messages'")
                val deletedInstances = if (instanceCursor.moveToFirst()) instanceCursor.getInt(0) else 0
                instanceCursor.close()

                database.execSQL("DELETE FROM tool_executions WHERE tooltype = 'messages'")
                database.execSQL("DELETE FROM tool_data WHERE tooltype = 'messages'")
                database.execSQL("DELETE FROM tool_instances WHERE tool_type = 'messages'")

                LogManager.database(
                    "MIGRATION 20->21: Removed $deletedInstances Messages instance(s) and $deletedEntries entry(ies) - clean slate for the refonte",
                    "INFO"
                )
            }
        }

        private val MIGRATION_21_22 = object : ConnectionMigration(21, 22) {
            override fun migrate(database: MigrationDatabase) {
                // The execution plane is gone. Occurrences are ordinary tool_data entries, so
                // there is no third place where a tool records what it produced.
                //
                // Dropping the table here rather than with the data deletion of 20->21: Room
                // validates the schema against its entities at startup, so the table can only
                // go once ToolExecutionEntity does, and both happen at this version.
                // SQLite drops a table's indexes with the table, so the five created by 13->14
                // need no statement of their own.
                database.execSQL("DROP TABLE IF EXISTS tool_executions")

                LogManager.database("MIGRATION 21->22: tool_executions dropped", "INFO")
            }
        }

        /**
         * Migration 22 -> 23: Add catchUpWindowMinutes to automations
         *
         * A scheduled automation used to catch up on every occurrence it had missed, with no
         * limit: reopened after 47 days, a daily one ran 47 times in a row. The window says how
         * late an occurrence may be and still run; null means no limit.
         *
         * Existing automations are read by the LegacyCatchUp rule: no window, most recent
         * occurrence only. The column is nullable, so the window needs no statement -- an added
         * column is NULL everywhere. dismissOlderInstances does: it has been stored all along
         * with a value nothing could set, and left at false it would keep the old behaviour
         * under the new setting. Only scheduled automations are touched, since the two settings
         * mean nothing for a manual or event-driven one.
         */
        private val MIGRATION_22_23 = object : ConnectionMigration(22, 23) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("""
                    ALTER TABLE automations
                    ADD COLUMN catchUpWindowMinutes INTEGER DEFAULT NULL
                """)

                val dismissOlder = if (LegacyCatchUp.DISMISS_OLDER) 1 else 0
                database.execSQL("""
                    UPDATE automations
                    SET dismissOlderInstances = $dismissOlder
                    WHERE scheduleJson IS NOT NULL
                """)

                val cursor = database.query("SELECT COUNT(*) FROM automations WHERE scheduleJson IS NOT NULL")
                val count = if (cursor.moveToFirst()) cursor.getInt(0) else 0
                cursor.close()

                LogManager.database("MIGRATION 22->23: $count scheduled automation(s) read as unlimited window, most recent only", "INFO")
            }
        }

        private val MIGRATION_23_24 = object : ConnectionMigration(23, 24) {
            override fun migrate(database: MigrationDatabase) {
                // Rename tool_instances.tool_type to tooltype, the single name the app now uses
                // for a tool's type. SQLite before 3.25 has no RENAME COLUMN, and minSdk 26 ships
                // 3.19, so the table is recreated. The foreign key on zone_id is part of the
                // schema Room checks at open, so the new table carries it.
                database.execSQL("""
                    CREATE TABLE tool_instances_new (
                        id TEXT NOT NULL,
                        zone_id TEXT NOT NULL,
                        tooltype TEXT NOT NULL,
                        config_json TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        order_index INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(zone_id) REFERENCES zones(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """)

                database.execSQL("""
                    INSERT INTO tool_instances_new (
                        id, zone_id, tooltype, config_json, enabled, order_index, created_at, updated_at
                    )
                    SELECT
                        id, zone_id, tool_type, config_json, enabled, order_index, created_at, updated_at
                    FROM tool_instances
                """)

                database.execSQL("DROP TABLE tool_instances")
                database.execSQL("ALTER TABLE tool_instances_new RENAME TO tool_instances")

                val cursor = database.query("SELECT COUNT(*) FROM tool_instances")
                val count = if (cursor.moveToFirst()) cursor.getInt(0) else 0
                cursor.close()

                LogManager.database("MIGRATION 23->24: $count tool instance(s) moved to the tooltype column", "INFO")
            }
        }

        private val MIGRATION_24_25 = object : ConnectionMigration(24, 25) {
            override fun migrate(database: MigrationDatabase) {
                // ai_provider_configs moves its columns to snake_case, the naming rule the whole
                // project follows. No RENAME COLUMN before SQLite 3.25 and minSdk 26 ships 3.19,
                // so the table is recreated; its two indices are recreated under the names Room
                // derives from the new column names.
                database.execSQL("""
                    CREATE TABLE ai_provider_configs_new (
                        provider_id TEXT NOT NULL,
                        display_name TEXT NOT NULL,
                        config_json TEXT NOT NULL,
                        is_configured INTEGER NOT NULL,
                        is_active INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY(provider_id)
                    )
                """)

                database.execSQL("""
                    INSERT INTO ai_provider_configs_new (
                        provider_id, display_name, config_json, is_configured, is_active, created_at, updated_at
                    )
                    SELECT
                        providerId, displayName, configJson, isConfigured, isActive, createdAt, updatedAt
                    FROM ai_provider_configs
                """)

                database.execSQL("DROP TABLE ai_provider_configs")
                database.execSQL("ALTER TABLE ai_provider_configs_new RENAME TO ai_provider_configs")

                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_ai_provider_configs_provider_id ON ai_provider_configs(provider_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_provider_configs_is_active ON ai_provider_configs(is_active)")

                val cursor = database.query("SELECT COUNT(*) FROM ai_provider_configs")
                val count = if (cursor.moveToFirst()) cursor.getInt(0) else 0
                cursor.close()

                LogManager.database("MIGRATION 24->25: $count provider config(s) moved to snake_case columns", "INFO")
            }
        }

        private val MIGRATION_25_26 = object : ConnectionMigration(25, 26) {
            override fun migrate(database: MigrationDatabase) {
                // The three remaining AI tables move their columns to snake_case, the naming rule
                // the whole project follows. SQLite before 3.25 has no RENAME COLUMN and minSdk 26
                // ships 3.19, so each table is recreated with its indices. ai_sessions comes first
                // and session_messages last, so the foreign key between them lands on the final
                // table; Room defers foreign key checks to the end of the migration transaction.

                database.execSQL("""
                    CREATE TABLE ai_sessions_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        require_validation INTEGER NOT NULL,
                        phase TEXT NOT NULL,
                        waiting_context_json TEXT,
                        total_roundtrips INTEGER NOT NULL,
                        last_event_time INTEGER NOT NULL,
                        last_user_interaction_time INTEGER NOT NULL,
                        automation_id TEXT,
                        seed_id TEXT,
                        scheduled_execution_time INTEGER,
                        provider_id TEXT NOT NULL,
                        provider_session_id TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        last_activity INTEGER NOT NULL,
                        is_active INTEGER NOT NULL,
                        end_reason TEXT,
                        tokens_json TEXT,
                        cost_json TEXT,
                        app_state_snapshot TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO ai_sessions_new
                    SELECT id, name, type, requireValidation, phase, waitingContextJson,
                           totalRoundtrips, lastEventTime, lastUserInteractionTime,
                           automationId, seedId, scheduledExecutionTime, providerId,
                           providerSessionId, createdAt, lastActivity, isActive, endReason,
                           tokensJson, costJson, appStateSnapshot
                    FROM ai_sessions
                """)
                database.execSQL("DROP TABLE ai_sessions")
                database.execSQL("ALTER TABLE ai_sessions_new RENAME TO ai_sessions")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_is_active ON ai_sessions(is_active)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_type ON ai_sessions(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_last_activity ON ai_sessions(last_activity)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_automation_id ON ai_sessions(automation_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_phase ON ai_sessions(phase)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_end_reason ON ai_sessions(end_reason)")

                database.execSQL("""
                    CREATE TABLE automations_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        zone_id TEXT NOT NULL,
                        seed_session_id TEXT NOT NULL,
                        schedule_json TEXT,
                        trigger_ids_json TEXT NOT NULL,
                        catch_up_window_minutes INTEGER,
                        dismiss_older_instances INTEGER NOT NULL,
                        provider_id TEXT NOT NULL,
                        is_enabled INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        last_execution_id TEXT,
                        execution_history_json TEXT NOT NULL,
                        `group` TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO automations_new
                    SELECT id, name, zoneId, seedSessionId, scheduleJson, triggerIdsJson,
                           catchUpWindowMinutes, dismissOlderInstances, providerId, isEnabled,
                           createdAt, updatedAt, lastExecutionId, executionHistoryJson, `group`
                    FROM automations
                """)
                database.execSQL("DROP TABLE automations")
                database.execSQL("ALTER TABLE automations_new RENAME TO automations")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_automations_zone_id ON automations(zone_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_automations_is_enabled ON automations(is_enabled)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_automations_seed_session_id ON automations(seed_session_id)")

                database.execSQL("""
                    CREATE TABLE session_messages_new (
                        id TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        sender TEXT NOT NULL,
                        rich_content_json TEXT,
                        text_content TEXT,
                        ai_message_json TEXT,
                        ai_message_parsed_json TEXT,
                        system_message_json TEXT,
                        execution_metadata_json TEXT,
                        exclude_from_prompt INTEGER NOT NULL,
                        input_tokens INTEGER NOT NULL,
                        cache_write_tokens INTEGER NOT NULL,
                        cache_read_tokens INTEGER NOT NULL,
                        output_tokens INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(session_id) REFERENCES ai_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """)
                database.execSQL("""
                    INSERT INTO session_messages_new
                    SELECT id, sessionId, timestamp, sender, richContentJson, textContent,
                           aiMessageJson, aiMessageParsedJson, systemMessageJson,
                           executionMetadataJson, excludeFromPrompt, inputTokens,
                           cacheWriteTokens, cacheReadTokens, outputTokens
                    FROM session_messages
                """)
                database.execSQL("DROP TABLE session_messages")
                database.execSQL("ALTER TABLE session_messages_new RENAME TO session_messages")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_session_messages_session_id ON session_messages(session_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_session_messages_timestamp ON session_messages(timestamp)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_session_messages_sender ON session_messages(sender)")

                val cursor = database.query("SELECT (SELECT COUNT(*) FROM ai_sessions), (SELECT COUNT(*) FROM automations), (SELECT COUNT(*) FROM session_messages)")
                val counts = if (cursor.moveToFirst()) "${cursor.getInt(0)} session(s), ${cursor.getInt(1)} automation(s), ${cursor.getInt(2)} message(s)" else "no row"
                cursor.close()

                LogManager.database("MIGRATION 25->26: $counts moved to snake_case columns", "INFO")
            }
        }

        private val MIGRATION_26_27 = object : ConnectionMigration(26, 27) {
            override fun migrate(database: MigrationDatabase) {
                // The columns are in snake_case; the JSON they hold is not yet. A session's waiting
                // context, a stored AI message, a tool's config and the app settings all carry the
                // old key names, and the code that reads them now looks for the new ones.
                // KeyCaseRenames says what became what, and is the same map the backup import uses.
                val columns = KeyCaseRenames.JSON_COLUMNS

                var rewritten = 0
                for ((table, key, jsonColumns) in columns) {
                    for (column in jsonColumns) {
                        val cursor = database.query(
                            "SELECT $key, $column FROM $table WHERE $column IS NOT NULL AND $column != ''"
                        )
                        while (cursor.moveToNext()) {
                            val rowKey = cursor.getString(0)
                            val before = cursor.getString(1)
                            val after = try {
                                KeyCaseRenames.rename(before)
                            } catch (e: Exception) {
                                // A column that does not hold JSON, or holds something malformed:
                                // leave it exactly as it is rather than write a guess over it.
                                LogManager.database("MIGRATION 26->27: $table.$column of $rowKey left as is (${e.message})", "WARN")
                                before
                            }
                            if (after != before) {
                                database.execSQL(
                                    "UPDATE $table SET $column = ? WHERE $key = ?",
                                    arrayOf(after, rowKey)
                                )
                                rewritten++
                            }
                        }
                        cursor.close()
                    }
                }

                LogManager.database("MIGRATION 26->27: $rewritten stored JSON value(s) rewritten with snake_case keys", "INFO")
            }
        }

        private val MIGRATION_27_28 = object : ConnectionMigration(27, 28) {
            override fun migrate(database: MigrationDatabase) {
                // Migration 26->27 left behind every document that does not begin with a brace.
                // A model's reply is stored exactly as it came and usually arrives wrapped in a
                // markdown fence, so those rows kept their old key names while the prompt asks
                // for the new ones -- the model then reads its own past replies in one spelling
                // and is told to answer in another. KeyCaseRenames now converts a wrapped
                // document too, so the same columns are passed over again.
                val columns = KeyCaseRenames.JSON_COLUMNS

                var rewritten = 0
                for ((table, key, jsonColumns) in columns) {
                    for (column in jsonColumns) {
                        val cursor = database.query(
                            "SELECT $key, $column FROM $table WHERE $column IS NOT NULL AND $column != ''"
                        )
                        while (cursor.moveToNext()) {
                            val rowKey = cursor.getString(0)
                            val before = cursor.getString(1)
                            val after = try {
                                KeyCaseRenames.rename(before)
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 27->28: $table.$column of $rowKey left as is (${e.message})", "WARN")
                                before
                            }
                            if (after != before) {
                                database.execSQL(
                                    "UPDATE $table SET $column = ? WHERE $key = ?",
                                    arrayOf(after, rowKey)
                                )
                                rewritten++
                            }
                        }
                        cursor.close()
                    }
                }

                LogManager.database("MIGRATION 27->28: $rewritten wrapped JSON value(s) rewritten with snake_case keys", "INFO")
            }
        }

        private val MIGRATION_28_29 = object : ConnectionMigration(28, 29) {
            override fun migrate(database: MigrationDatabase) {
                // The min/max bounds of a DATE or DATETIME custom field never constrained a
                // value, and they are gone from the schema. They have to leave the stored
                // configs with it: the config schema refuses a property it does not declare, so
                // a config carrying one would stop passing the validation it used to pass.
                var removed = 0
                val cursor = database.query(
                    "SELECT id, config_json FROM tool_instances WHERE config_json IS NOT NULL AND config_json != ''"
                )
                while (cursor.moveToNext()) {
                    val rowId = cursor.getString(0)
                    val before = cursor.getString(1)
                    try {
                        val config = org.json.JSONObject(before)
                        val stripped = DateFieldBounds.strip(config)
                        if (stripped > 0) {
                            database.execSQL(
                                "UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf(config.toString(), rowId)
                            )
                            removed += stripped
                        }
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 28->29: tool_instances.config_json of $rowId left as is (${e.message})", "WARN")
                    }
                }
                cursor.close()

                LogManager.database("MIGRATION 28->29: $removed dead date bound(s) removed", "INFO")
            }
        }

        private val MIGRATION_29_30 = object : ConnectionMigration(29, 30) {
            override fun migrate(database: MigrationDatabase) {
                // Zones get the icon the zone schema and the prompt always offered, and that
                // nothing could store. Existing zones have none; they show without one until
                // it is chosen.
                database.execSQL("ALTER TABLE zones ADD COLUMN icon_name TEXT")

                var renamed = 0
                val cursor = database.query(
                    "SELECT id, config_json FROM tool_instances WHERE config_json IS NOT NULL AND config_json != ''"
                )
                while (cursor.moveToNext()) {
                    val rowId = cursor.getString(0)
                    try {
                        val config = org.json.JSONObject(cursor.getString(1))
                        if (FormerDefaultIcons.rename(config)) {
                            database.execSQL(
                                "UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf(config.toString(), rowId)
                            )
                            renamed++
                        }
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 29->30: tool_instances.config_json of $rowId left as is (${e.message})", "WARN")
                    }
                }
                cursor.close()

                LogManager.database("MIGRATION 29->30: icon_name column added to zones, $renamed former default icon(s) renamed", "INFO")
            }
        }

        private val MIGRATION_35_36 = object : ConnectionMigration(35, 36) {
            override fun migrate(database: MigrationDatabase) {
                // One field system: see FieldsAtV36. tool_data's custom_fields column becomes
                // extra and the table gains state. SQLite before 3.25 has no RENAME COLUMN and
                // minSdk 26 ships 3.19, so the table is recreated, with the foreign key and the
                // indices Room checks at open.
                database.execSQL("""
                    CREATE TABLE tool_data_new (
                        id TEXT NOT NULL,
                        tool_instance_id TEXT NOT NULL,
                        tooltype TEXT NOT NULL,
                        timestamp INTEGER,
                        name TEXT,
                        data TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        extra TEXT,
                        state TEXT,
                        PRIMARY KEY(id),
                        FOREIGN KEY(tool_instance_id) REFERENCES tool_instances(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """)
                database.execSQL("""
                    INSERT INTO tool_data_new (id, tool_instance_id, tooltype, timestamp, name, data, created_at, updated_at, extra, state)
                    SELECT id, tool_instance_id, tooltype, timestamp, name, data, created_at, updated_at, custom_fields, NULL
                    FROM tool_data
                """)
                database.execSQL("DROP TABLE tool_data")
                database.execSQL("ALTER TABLE tool_data_new RENAME TO tool_data")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_data_tool_instance_id ON tool_data(tool_instance_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_data_timestamp ON tool_data(timestamp)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_data_tooltype ON tool_data(tooltype)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_tool_data_tool_instance_id_timestamp ON tool_data(tool_instance_id, timestamp)")

                // Configs, read before they are rewritten: an entry is rewritten against its
                // tool's config as it stood at v35.
                // A numeric tracking tool's units are read from its entries too.
                val entriesData = mutableMapOf<String, MutableList<org.json.JSONObject>>()
                database.query("SELECT tool_instance_id, data FROM tool_data").use { cursor ->
                    while (cursor.moveToNext()) {
                        try {
                            entriesData.getOrPut(cursor.getString(0)) { mutableListOf() }.add(org.json.JSONObject(cursor.getString(1)))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 35->36: unreadable entry data of tool ${cursor.getString(0)}, its units not read: ${e.message}", "ERROR", e)
                        }
                    }
                }
                val configsAtV35 = mutableMapOf<String, org.json.JSONObject>()
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged; its
                        // entries cannot be rewritten against it and stay as they were too.
                        try {
                            val config = org.json.JSONObject(cursor.getString(2))
                            database.execSQL(
                                "UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf(FieldsAtV36.config(cursor.getString(1), config, entriesData[id] ?: emptyList()).toString(), id)
                            )
                            configsAtV35[id] = config
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 35->36: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }

                // Entries. A row that cannot be read stays as it was and is logged, never deleted.
                var rewritten = 0
                var failed = 0
                database.query("SELECT id, tool_instance_id, tooltype, name, data, extra FROM tool_data").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            val entry = FieldsAtV36.entry(
                                cursor.getString(2),
                                FieldsAtV36.Entry(
                                    name = if (cursor.isNull(3)) null else cursor.getString(3),
                                    data = org.json.JSONObject(cursor.getString(4)),
                                    extra = if (cursor.isNull(5)) null else org.json.JSONObject(cursor.getString(5)),
                                    state = null
                                ),
                                configsAtV35.getValue(cursor.getString(1))
                            )
                            database.execSQL(
                                "UPDATE tool_data SET name = ?, data = ?, extra = ?, state = ? WHERE id = ?",
                                arrayOf(entry.name, entry.data.toString(), entry.extra?.toString(), entry.state?.toString(), id)
                            )
                            rewritten++
                        } catch (e: Exception) {
                            failed++
                            LogManager.database("MIGRATION 35->36: entry $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }

                LogManager.database("MIGRATION 35->36: ${configsAtV35.size} config(s), $rewritten entr(ies) rewritten, $failed left as they were", "INFO")
            }
        }

        /** Stored filters become conditions, {"left", "op", "right"}: see ConditionsAtV52. */
        /**
         * A zone stands at grid_x and grid_y in the grid of its zone group on the home screen,
         * shown in its display_mode: see ZoneGridAtV54. order_index goes; the table is recreated
         * under another name and renamed last, as at 39->40, so the foreign keys onto it stay.
         */
        private val MIGRATION_53_54 = object : ConnectionMigration(53, 54) {
            override fun migrate(database: MigrationDatabase) {
                val mainScreen = database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.MAIN_SCREEN)).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
                val zones = database.query("SELECT id, `group` FROM zones ORDER BY order_index, rowid").use { cursor ->
                    buildList { while (cursor.moveToNext()) add(ZoneGridAtV54.Zone(cursor.getString(0), if (cursor.isNull(1)) null else cursor.getString(1))) }
                }
                val placed = ZoneGridAtV54.place(zones, ZoneGridAtV54.zoneGroups(mainScreen))

                database.execSQL("""
                    CREATE TABLE zones_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT,
                        icon_name TEXT,
                        active INTEGER NOT NULL,
                        display_mode TEXT NOT NULL,
                        grid_x INTEGER NOT NULL,
                        grid_y INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        tool_groups TEXT,
                        `group` TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO zones_new (id, name, description, icon_name, active, display_mode, grid_x, grid_y, created_at, updated_at, tool_groups, `group`)
                    SELECT id, name, description, icon_name, active, '${ZoneGridAtV54.MODE}', 0, 0, created_at, updated_at, tool_groups, `group` FROM zones
                """)
                for ((id, row) in placed) {
                    database.execSQL("UPDATE zones_new SET grid_y = ? WHERE id = ?", arrayOf<Any?>(row, id))
                }
                database.execSQL("DROP TABLE zones")
                database.execSQL("ALTER TABLE zones_new RENAME TO zones")
                LogManager.database("MIGRATION 53->54: ${placed.size} zone(s) placed in their grids", "INFO")
            }
        }

        /**
         * A tool stands at grid_x and grid_y in the grid of its group section, its config holding
         * its display mode: see GridAtV53. order_index goes; no DROP COLUMN before SQLite 3.35,
         * so the table is recreated under another name and renamed last, as zones was at 39->40.
         */
        private val MIGRATION_52_53 = object : ConnectionMigration(52, 53) {
            override fun migrate(database: MigrationDatabase) {
                val zoneGroups = database.query("SELECT id, tool_groups FROM zones").use { cursor ->
                    buildMap { while (cursor.moveToNext()) put(cursor.getString(0), if (cursor.isNull(1)) null else cursor.getString(1)) }
                }
                val tools = database.query("SELECT id, zone_id, tooltype, config_json FROM tool_instances ORDER BY zone_id, order_index, rowid").use { cursor ->
                    buildList { while (cursor.moveToNext()) add(GridAtV53.Tool(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3))) }
                }
                // Every tool needs a place: one whose mode cannot be known fails the migration
                val placed = GridAtV53.place(tools, zoneGroups)

                database.execSQL("""
                    CREATE TABLE tool_instances_new (
                        id TEXT NOT NULL,
                        zone_id TEXT NOT NULL,
                        tooltype TEXT NOT NULL,
                        config_json TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        grid_x INTEGER NOT NULL,
                        grid_y INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(zone_id) REFERENCES zones(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """)
                database.execSQL("""
                    INSERT INTO tool_instances_new (id, zone_id, tooltype, config_json, enabled, grid_x, grid_y, created_at, updated_at)
                    SELECT id, zone_id, tooltype, config_json, enabled, 0, 0, created_at, updated_at FROM tool_instances
                """)
                for ((id, place) in placed) {
                    database.execSQL(
                        "UPDATE tool_instances_new SET config_json = ?, grid_x = ?, grid_y = ? WHERE id = ?",
                        arrayOf<Any?>(place.configJson, place.gridX, place.gridY, id)
                    )
                }
                database.execSQL("DROP TABLE tool_instances")
                database.execSQL("ALTER TABLE tool_instances_new RENAME TO tool_instances")
                LogManager.database("MIGRATION 52->53: ${placed.size} tool(s) placed in their grids", "INFO")
            }
        }

        private val MIGRATION_51_52 = object : ConnectionMigration(51, 52) {
            override fun migrate(database: MigrationDatabase) {
                // A row that cannot be read stays as it was and is logged
                var rewritten = 0
                database.query("SELECT id, rich_content_json FROM session_messages WHERE rich_content_json LIKE '%POINTER%'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            ConditionsAtV52.richContent(cursor.getString(1))?.let { next ->
                                database.execSQL("UPDATE session_messages SET rich_content_json = ? WHERE id = ?", arrayOf<Any?>(next, id))
                                rewritten++
                            }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 51->52: pointers of message $id left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                database.query("SELECT id, definition_json FROM variables").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            ConditionsAtV52.definition(cursor.getString(1))?.let { next ->
                                database.execSQL("UPDATE variables SET definition_json = ? WHERE id = ?", arrayOf<Any?>(next, id))
                                rewritten++
                            }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 51->52: terms of variable $id left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 51->52: $rewritten message(s) and variable(s) with their filters as conditions", "INFO")
            }
        }

        /** A schedule is its pattern alone, without start and end dates: see ScheduleDatesAtV51. */
        private val MIGRATION_50_51 = object : ConnectionMigration(50, 51) {
            override fun migrate(database: MigrationDatabase) {
                // A row that cannot be read stays as it was and is logged
                var rewritten = 0
                database.query("SELECT id, schedule_json FROM automations WHERE schedule_json IS NOT NULL AND schedule_json != ''").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            database.execSQL("UPDATE automations SET schedule_json = ? WHERE id = ?",
                                arrayOf<Any?>(ScheduleDatesAtV51.schedule(cursor.getString(1)), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 50->51: schedule of automation $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val tooltype = cursor.getString(1)
                        if (tooltype !in ScheduleDatesAtV51.SCHEDULED_TOOLTYPES) continue
                        try {
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf<Any?>(ScheduleDatesAtV51.toolConfig(tooltype, cursor.getString(2)), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 50->51: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 50->51: $rewritten schedule(s) without start and end dates", "INFO")
            }
        }

        /** Files joined to messages, kept with their session: see AttachedFileEntity. */
        private val MIGRATION_49_50 = object : ConnectionMigration(49, 50) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS attached_files (
                        id TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        mime_type TEXT NOT NULL,
                        size_bytes INTEGER NOT NULL,
                        line_count INTEGER NOT NULL,
                        content TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(session_id) REFERENCES ai_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_attached_files_session_id ON attached_files(session_id)")
                LogManager.database("MIGRATION 49->50: attached_files table created", "INFO")
            }
        }

        /** The interface settings gain the appearance and the size step: see UiAppearanceAtV55. */
        private val MIGRATION_54_55 = object : ConnectionMigration(54, 55) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT category, settings FROM app_settings_categories").use { cursor ->
                    while (cursor.moveToNext()) {
                        val category = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged
                        try {
                            val settings = UiAppearanceAtV55.settings(category, org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 54->55: settings of $category left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 54->55: interface appearance and size step added", "INFO")
            }
        }

        /** The size step counts from the former −1: see UiSizeStepAtV56. */
        private val MIGRATION_55_56 = object : ConnectionMigration(55, 56) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT category, settings FROM app_settings_categories").use { cursor ->
                    while (cursor.moveToNext()) {
                        val category = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged
                        try {
                            val settings = UiSizeStepAtV56.settings(category, org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 55->56: settings of $category left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 55->56: size step moved up by one", "INFO")
            }
        }

        /** Images joined to messages, kept with their session. */
        private val MIGRATION_58_59 = object : ConnectionMigration(58, 59) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS attached_images (
                        id TEXT NOT NULL,
                        session_id TEXT NOT NULL,
                        size_bytes INTEGER NOT NULL,
                        width INTEGER NOT NULL,
                        height INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(session_id) REFERENCES ai_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_attached_images_session_id ON attached_images(session_id)")
                LogManager.database("MIGRATION 58->59: attached_images table created", "INFO")
            }
        }

        /** The MCP server's OAuth clients and tokens (docs/EXTERNAL_ACCESS.md): two new tables, empty. */
        private val MIGRATION_59_60 = object : ConnectionMigration(59, 60) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS mcp_clients (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        redirect_uris TEXT NOT NULL,
                        secret_hash TEXT,
                        created_at INTEGER NOT NULL,
                        last_used_at INTEGER,
                        PRIMARY KEY(id)
                    )
                """.trimIndent())
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS mcp_tokens (
                        hash TEXT NOT NULL,
                        client_id TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        expires_at INTEGER NOT NULL,
                        PRIMARY KEY(hash),
                        FOREIGN KEY(client_id) REFERENCES mcp_clients(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_mcp_tokens_client_id ON mcp_tokens(client_id)")
                LogManager.database("MIGRATION 59->60: mcp_clients and mcp_tokens tables created", "INFO")
            }
        }

        /** A group held is null or one that exists: see GroupsAtV62. */
        private val MIGRATION_61_62 = object : ConnectionMigration(61, 62) {
            override fun migrate(database: MigrationDatabase) {
                val homeGroups = GroupsAtV62.zoneGroups(
                    database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.MAIN_SCREEN)).use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                )

                // The zones' groups, and the tool groups each zone has
                var emptied = 0
                val toolGroups = mutableMapOf<String, List<String>>()
                database.query("SELECT id, `group`, tool_groups FROM zones").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val group = if (cursor.isNull(1)) null else cursor.getString(1)
                        if (group != null && GroupsAtV62.kept(group, homeGroups) == null) {
                            database.execSQL("UPDATE zones SET `group` = NULL WHERE id = ?", arrayOf<Any?>(id))
                            emptied++
                        }
                        // A zone whose tool groups cannot be read leaves its tools, automations and
                        // variables as they were, and is logged
                        try {
                            toolGroups[id] = GroupsAtV62.toolGroups(if (cursor.isNull(2)) null else cursor.getString(2))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 61->62: tool groups of zone $id unreadable, its members left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }

                database.query("SELECT id, zone_id, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = org.json.JSONObject(cursor.getString(2))
                            val groups = toolGroups[cursor.getString(1)] ?: continue
                            val kept = GroupsAtV62.toolConfig(config, groups)
                            if (kept.has("group") != config.has("group")) {
                                database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(kept.toString(), id))
                                emptied++
                            }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 61->62: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }

                for (table in listOf("automations", "variables")) {
                    database.query("SELECT id, zone_id, `group` FROM $table WHERE `group` IS NOT NULL").use { cursor ->
                        while (cursor.moveToNext()) {
                            val groups = toolGroups[cursor.getString(1)] ?: continue
                            if (GroupsAtV62.kept(cursor.getString(2), groups) == null) {
                                database.execSQL("UPDATE $table SET `group` = NULL WHERE id = ?", arrayOf<Any?>(cursor.getString(0)))
                                emptied++
                            }
                        }
                    }
                }
                LogManager.database("MIGRATION 61->62: $emptied group(s) that did not exist emptied", "INFO")
            }
        }

        /**
         * Textures (docs/THEMES.md, « What a theme is in the app »): a zone's column, empty, and the interface
         * settings' intensity, subtle (UiTextureIntensityAtV75). A tool's texture is a key of its
         * config, absent until chosen.
         */
        private val MIGRATION_74_75 = object : ConnectionMigration(74, 75) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE zones ADD COLUMN texture TEXT")
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.UI)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 74->75: zones.texture added; no interface settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.UiTextureIntensityAtV75.rewrite(app.treelune.core.database.entities.AppSettingCategories.UI, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), app.treelune.core.database.entities.AppSettingCategories.UI))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 74->75: zones.texture added; interface settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 74->75: zones.texture added, interface settings gain texture_intensity, subtle", "INFO")
            }
        }

        /**
         * What waits for the user among the sessions (docs/BRICKS.md, « Waiting »): when each
         * was last seen, a routine's summary, and whether a routine signals its end. Every past
         * session seen at its last activity, every routine signalling its end: nothing starts
         * waiting with the update.
         */
        private val MIGRATION_75_76 = object : ConnectionMigration(75, 76) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN seen_at INTEGER")
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN summary TEXT")
                database.execSQL("UPDATE ai_sessions SET seen_at = last_activity")
                database.execSQL("ALTER TABLE automations ADD COLUMN notify_end TEXT NOT NULL DEFAULT 'always'")
                LogManager.database("MIGRATION 75->76: sessions seen at their last activity, routines signalling their end", "INFO")
            }
        }

        /**
         * Incarnations (docs/AI.md, « Identities »): the identities' table, empty, and the
         * identity of a zone, a routine and a session, none: everything speaks as before.
         */
        private val MIGRATION_76_77 = object : ConnectionMigration(76, 77) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `identities` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `icon_name` TEXT NOT NULL, `icon_color` TEXT, `language` TEXT NOT NULL, `languages_json` TEXT NOT NULL, `published_at` TEXT, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                database.execSQL("ALTER TABLE zones ADD COLUMN identity_id TEXT")
                database.execSQL("ALTER TABLE automations ADD COLUMN identity_id TEXT")
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN identity_id TEXT")
                LogManager.database("MIGRATION 76->77: identities added, none; zones, routines and sessions without one", "INFO")
            }
        }

        /**
         * The identity file a public format (docs/IDENTITY_FILE.md): each identity remembers when
         * it was imported, and each of its texts whether it is as its file gave it, rather than
         * the address its producer gave (IdentitiesAtV78).
         */
        /** A goal's timing chosen first, once or recurring, with only the settings it reads (GoalTimingAtV79). */
        private val MIGRATION_78_79 = object : ConnectionMigration(78, 79) {
            override fun migrate(database: MigrationDatabase) {
                var count = 0
                database.query("SELECT id, config_json, created_at FROM tool_instances WHERE tooltype = 'goal'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = org.json.JSONObject(cursor.getString(1))
                            val next = app.treelune.core.versioning.GoalTimingAtV79.config("goal", config, cursor.getLong(2))
                            if (next === config) continue
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(next.toString(), id))
                            count++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 78->79: config of goal $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 78->79: $count goal(s) given their timing, once or recurring", "INFO")
            }
        }

        private val MIGRATION_77_78 = object : ConnectionMigration(77, 78) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE identities ADD COLUMN imported_at INTEGER")
                val cursor = database.query("SELECT id, languages_json, published_at, updated_at FROM identities")
                var count = 0
                cursor.use {
                    while (it.moveToNext()) {
                        val publishedAt = if (it.isNull(2)) null else it.getString(2)
                        database.execSQL("UPDATE identities SET languages_json = ?, imported_at = ? WHERE id = ?", arrayOf<Any?>(
                            app.treelune.core.versioning.IdentitiesAtV78.languages(it.getString(1)),
                            app.treelune.core.versioning.IdentitiesAtV78.importedAt(publishedAt, it.getLong(3)),
                            it.getString(0)))
                        count++
                    }
                }
                LogManager.database("MIGRATION 77->78: $count identities given their import's mark, the addresses dropped", "INFO")
            }
        }

        /**
         * AI providers created by the user (docs/AI.md, « Provider abstraction », ProvidersAtV80): the fixed
         * ids configured become providers of their kind, under their name, the active one the
         * default; a routine and a session may have none. Refused while the foreign keys are on:
         * rebuilding the sessions' table would then delete every message with it.
         */
        private val MIGRATION_79_80 = object : ConnectionMigration(79, 80) {
            override fun migrate(database: MigrationDatabase) {
                database.query("PRAGMA foreign_keys").use { cursor ->
                    check(!(cursor.moveToFirst() && cursor.getInt(0) == 1)) { "MIGRATION 79->80: foreign keys on, the sessions' messages would go with their table" }
                }
                app.treelune.core.versioning.ProvidersAtV80.STATEMENTS.forEach { database.execSQL(it) }
                val providers = database.query("SELECT COUNT(*) FROM ai_provider_configs").use { if (it.moveToFirst()) it.getInt(0) else 0 }
                val without = database.query("SELECT COUNT(*) FROM automations WHERE provider_id IS NULL").use { if (it.moveToFirst()) it.getInt(0) else 0 }
                LogManager.database("MIGRATION 79->80: $providers providers kept, $without routines without one", "INFO")
            }
        }

        /** The interface settings gain « Home screen title », on: see UiHomeTitleAtV81. */
        private val MIGRATION_80_81 = object : ConnectionMigration(80, 81) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.UI)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 80->81: no interface settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.UiHomeTitleAtV81.rewrite(app.treelune.core.database.entities.AppSettingCategories.UI, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), app.treelune.core.database.entities.AppSettingCategories.UI))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 80->81: interface settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 80->81: interface settings gain home_title, on", "INFO")
            }
        }

        /** One table for the images of messages and of entries: see ImagesAtV82. */
        private val MIGRATION_81_82 = object : ConnectionMigration(81, 82) {
            override fun migrate(database: MigrationDatabase) {
                app.treelune.core.versioning.ImagesAtV82.STATEMENTS.forEach { database.execSQL(it) }
                val count = database.query("SELECT COUNT(*) FROM images").use { if (it.moveToFirst()) it.getInt(0) else 0 }
                LogManager.database("MIGRATION 81->82: attached_images becomes images, $count message images kept as JPEG", "INFO")
            }
        }

        /** The history of writes (HistoryAtV83): its two tables, empty, and its depth in the data settings. */
        private val MIGRATION_82_83 = object : ConnectionMigration(82, 83) {
            override fun migrate(database: MigrationDatabase) {
                app.treelune.core.versioning.HistoryAtV83.STATEMENTS.forEach { database.execSQL(it) }
                val category = app.treelune.core.database.entities.AppSettingCategories.DATA
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(category)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 82->83: the history of writes, empty; no data settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.HistoryAtV83.dataSettings(category, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 82->83: the history of writes, empty; data settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 82->83: the history of writes, empty, kept 30 days and 500 MB", "INFO")
            }
        }

        /** An Agenda's whole-day events start at the start of the user's day, no longer at midnight: see AllDayAtV85. */
        private val MIGRATION_84_85 = object : ConnectionMigration(84, 85) {
            override fun migrate(database: MigrationDatabase) {
                val format = database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.FORMAT)).use { cursor ->
                    if (cursor.moveToFirst()) org.json.JSONObject(cursor.getString(0)) else null
                }
                val calendar = PointerAtV44.Calendar.of(format)
                var moved = 0
                database.query("SELECT id, timestamp, data, state FROM tool_data WHERE tooltype = 'agenda' AND timestamp IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // An entry that cannot be read stays as it was and is logged
                        try {
                            val state = if (cursor.isNull(3)) null else cursor.getString(3)
                            val next = app.treelune.core.versioning.AllDayAtV85.entry(cursor.getLong(1), org.json.JSONObject(cursor.getString(2)), state, calendar) ?: continue
                            database.execSQL("UPDATE tool_data SET timestamp = ?, state = ? WHERE id = ?", arrayOf<Any?>(next.timestamp, next.state, id))
                            moved++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 84->85: entry $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 84->85: $moved whole-day event(s) moved to the start of their day", "INFO")
            }
        }

        /** A duration field's precision and form become its units: see DurationUnitsAtV86. */
        private val MIGRATION_85_86 = object : ConnectionMigration(85, 86) {
            override fun migrate(database: MigrationDatabase) {
                val units = app.treelune.core.versioning.DurationUnitsAtV86
                var rewritten = 0
                // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                fun each(sql: String, update: String, transform: (android.database.Cursor) -> String?) {
                    database.query(sql).use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            try {
                                transform(cursor)?.let { database.execSQL(update, arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 85->86: row $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                each("SELECT id, tooltype, config_json FROM tool_instances", "UPDATE tool_instances SET config_json = ? WHERE id = ?") {
                    units.toolConfig(it.getString(1), it.getString(2))
                }
                each("SELECT id, definition_json FROM variables", "UPDATE variables SET definition_json = ? WHERE id = ?") {
                    units.text(it.getString(1))
                }
                units.MESSAGE_COLUMNS.forEach { column ->
                    each("SELECT id, $column FROM session_messages WHERE $column IS NOT NULL", "UPDATE session_messages SET $column = ? WHERE id = ?") {
                        units.messageText(it.getString(1))
                    }
                }
                listOf("tool_instances", "variables", "session_messages").forEach { table ->
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { units.historyCopy(table, it) }
                }
                LogManager.database("MIGRATION 85->86: $rewritten row(s) given their duration units", "INFO")
            }
        }

        /** A tool can own images, those its config holds: see ImagesAtV87. No other table names images. */
        private val MIGRATION_86_87 = object : ConnectionMigration(86, 87) {
            override fun migrate(database: MigrationDatabase) {
                app.treelune.core.versioning.ImagesAtV87.STATEMENTS.forEach { database.execSQL(it) }
                LogManager.database("MIGRATION 86->87: images gain tool_instance_id", "INFO")
            }
        }

        /** A variable becomes a tile of its section, among the tools: see VariablesAtV88. */
        private val MIGRATION_87_88 = object : ConnectionMigration(87, 88) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.VariablesAtV88
                // A tool whose config cannot be read is left out of the placing, logged
                val tools = database.query("SELECT id, zone_id, config_json, grid_y FROM tool_instances").use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            try {
                                add(v.toolRow(cursor.getString(1), cursor.getString(2), cursor.getInt(3)))
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 87->88: tool ${cursor.getString(0)} left out of the placing: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                val lines = database.query("SELECT id, zone_id, `group`, order_index FROM variables").use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(app.treelune.core.versioning.VariablesAtV88.Line(cursor.getString(0), cursor.getString(1), if (cursor.isNull(2)) null else cursor.getString(2), cursor.getInt(3)))
                    }
                }
                val placed = v.placed(lines, tools)
                v.CREATE.forEach { database.execSQL(it) }
                database.execSQL(
                    "INSERT INTO variables_new (id, zone_id, name, label, description, `group`, icon_name, icon_color, texture, display_mode, grid_x, grid_y, definition_json, created_at, updated_at) " +
                        "SELECT id, zone_id, name, name, NULL, `group`, ?, NULL, NULL, ?, 0, 0, definition_json, created_at, updated_at FROM variables",
                    arrayOf<Any?>(v.ICON, v.MODE)
                )
                placed.forEach { (id, row) -> database.execSQL("UPDATE variables_new SET grid_y = ? WHERE id = ?", arrayOf<Any?>(row, id)) }
                v.REPLACE.forEach { database.execSQL(it) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "variables") { v.copy(it, placed[it.optString("id")] ?: 0) }
                LogManager.database("MIGRATION 87->88: ${lines.size} variable(s) placed among their section's tools", "INFO")
            }
        }

        /** A routine becomes a tile of its section, among the tools and the variables: see RoutinesAtV89. */
        private val MIGRATION_88_89 = object : ConnectionMigration(88, 89) {
            override fun migrate(database: MigrationDatabase) {
                val a = app.treelune.core.versioning.RoutinesAtV89
                // A tool whose config cannot be read is left out of the placing, logged
                val tiles = buildList {
                    database.query("SELECT id, zone_id, config_json, grid_y FROM tool_instances").use { cursor ->
                        while (cursor.moveToNext()) {
                            try {
                                val config = org.json.JSONObject(cursor.getString(2))
                                add(a.below(cursor.getString(1), config.optString("group"), cursor.getInt(3), config.getString("display_mode")))
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 88->89: tool ${cursor.getString(0)} left out of the placing: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                    database.query("SELECT zone_id, `group`, grid_y, display_mode FROM variables").use { cursor ->
                        while (cursor.moveToNext()) add(a.below(cursor.getString(0), if (cursor.isNull(1)) null else cursor.getString(1), cursor.getInt(2), cursor.getString(3)))
                    }
                }
                val routines = database.query("SELECT id, zone_id, `group`, created_at FROM automations").use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(app.treelune.core.versioning.RoutinesAtV89.Routine(cursor.getString(0), cursor.getString(1),
                            if (cursor.isNull(2)) null else cursor.getString(2), cursor.getLong(3)))
                    }
                }
                a.STATEMENTS.forEach { database.execSQL(it) }
                a.placed(routines, tiles).forEach { (id, row) -> database.execSQL("UPDATE automations SET grid_y = ? WHERE id = ?", arrayOf<Any?>(row, id)) }
                LogManager.database("MIGRATION 88->89: ${routines.size} routine(s) placed among their section's tools", "INFO")
            }
        }

        /**
         * A routine's run records what started it (AISessionEntity.triggeredBy): the runs already
         * there cannot say, and are taken as planned, as they were shown.
         */
        private val MIGRATION_89_90 = object : ConnectionMigration(89, 90) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN triggered_by TEXT")
                database.execSQL("UPDATE ai_sessions SET triggered_by = 'SCHEDULED' WHERE type = 'AUTOMATION'")
            }
        }

        /** A number's step, which nothing read, leaves every field: see NumericStepAtV91. */
        private val MIGRATION_90_91 = object : ConnectionMigration(90, 91) {
            override fun migrate(database: MigrationDatabase) {
                val step = app.treelune.core.versioning.NumericStepAtV91
                var rewritten = 0
                // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                fun each(sql: String, update: String, transform: (android.database.Cursor) -> String?) {
                    database.query(sql).use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            try {
                                transform(cursor)?.let { database.execSQL(update, arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 90->91: row $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                each("SELECT id, tooltype, config_json FROM tool_instances", "UPDATE tool_instances SET config_json = ? WHERE id = ?") {
                    step.toolConfig(it.getString(1), it.getString(2))
                }
                each("SELECT id, definition_json FROM variables", "UPDATE variables SET definition_json = ? WHERE id = ?") {
                    step.text(it.getString(1))
                }
                app.treelune.core.versioning.DurationUnitsAtV86.MESSAGE_COLUMNS.forEach { column ->
                    each("SELECT id, $column FROM session_messages WHERE $column IS NOT NULL", "UPDATE session_messages SET $column = ? WHERE id = ?") {
                        step.messageText(it.getString(1))
                    }
                }
                listOf("tool_instances", "variables", "session_messages").forEach { table ->
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { step.historyCopy(table, it) }
                }
                LogManager.database("MIGRATION 90->91: $rewritten row(s) without a number's step", "INFO")
            }
        }

        /**
         * The images and the texts joined to messages become one table of files: see FilesAtV92.
         * Each text's content is written into its file before its row, so an interruption leaves
         * only files no row names, which the startup sweep removes.
         */
        private fun migration91to92(context: Context) = object : ConnectionMigration(91, 92) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.FilesAtV92
                v.CREATE.forEach { database.execSQL(it) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "files") { v.copy(it) }
                var texts = 0
                database.query("SELECT id, session_id, name, size_bytes, line_count, content, created_at FROM attached_files").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        app.treelune.core.files.Files.write(
                            app.treelune.core.files.Files.sessionFile(context, id, app.treelune.core.files.FileFormat.TEXT),
                            cursor.getString(5).toByteArray(Charsets.UTF_8)
                        )
                        database.execSQL(v.INSERT_TEXT, arrayOf<Any?>(id, cursor.getString(1), cursor.getString(2), cursor.getLong(3), cursor.getInt(4), cursor.getLong(6)))
                        texts++
                    }
                }
                database.execSQL(v.DROP_TEXTS)
                LogManager.database("MIGRATION 91->92: images and $texts joined text(s) in files", "INFO")
            }
        }

        /** An IMAGE field becomes a FILE field taking images: see FileFieldAtV93. */
        private val MIGRATION_92_93 = object : ConnectionMigration(92, 93) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.FileFieldAtV93
                var rewritten = 0
                // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                fun each(sql: String, update: String, transform: (String) -> String?) {
                    database.query(sql).use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            try {
                                transform(cursor.getString(1))?.let { database.execSQL(update, arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 92->93: row $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                each("SELECT id, config_json FROM tool_instances", "UPDATE tool_instances SET config_json = ? WHERE id = ?", v::text)
                each("SELECT id, definition_json FROM variables", "UPDATE variables SET definition_json = ? WHERE id = ?", v::text)
                app.treelune.core.versioning.DurationUnitsAtV86.MESSAGE_COLUMNS.forEach { column ->
                    each("SELECT id, $column FROM session_messages WHERE $column IS NOT NULL", "UPDATE session_messages SET $column = ? WHERE id = ?", v::messageText)
                }
                listOf("tool_instances", "variables", "session_messages").forEach { table ->
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.historyCopy(table, it) }
                }
                LogManager.database("MIGRATION 92->93: $rewritten row(s) with their image fields as file fields", "INFO")
            }
        }

        /** A Sequence step's images become a term, beside its sound or video: see StepFilesAtV94. */
        private val MIGRATION_93_94 = object : ConnectionMigration(93, 94) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.StepFilesAtV94
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 93->94: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.historyCopy(it) }
                LogManager.database("MIGRATION 93->94: $rewritten sequence(s) with their steps' images as terms", "INFO")
            }
        }

        /** A Sequence step's end becomes its length and whether the next step comes by itself: see StepEndsAtV95. */
        private val MIGRATION_94_95 = object : ConnectionMigration(94, 95) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.StepEndsAtV95
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 94->95: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.historyCopy(it) }
                LogManager.database("MIGRATION 94->95: $rewritten sequence(s) with their steps' length and auto_next", "INFO")
            }
        }

        /** The APIs the app calls (docs/CORE.md, « APIs »): their table, empty. */
        private val MIGRATION_95_96 = object : ConnectionMigration(95, 96) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `apis` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `config_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_apis_name` ON `apis` (`name`)")
                LogManager.database("MIGRATION 95->96: apis added, none", "INFO")
            }
        }

        /** The Tasks (docs/CORE.md, « Tasks ») and their runs: their tables, empty. */
        private val MIGRATION_96_97 = object : ConnectionMigration(96, 97) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` TEXT NOT NULL, `zone_id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT, `icon_name` TEXT NOT NULL, `icon_color` TEXT, `texture` TEXT, `display_mode` TEXT NOT NULL, `group` TEXT, `grid_x` INTEGER NOT NULL, `grid_y` INTEGER NOT NULL, `is_enabled` INTEGER NOT NULL, `schedule_json` TEXT, `catch_up` TEXT, `catch_up_window` INTEGER, `dismiss_older_instances` INTEGER NOT NULL, `notify_end` TEXT NOT NULL, `steps_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_zone_id` ON `tasks` (`zone_id`)")
                database.execSQL("CREATE TABLE IF NOT EXISTS `task_runs` (`id` TEXT NOT NULL, `task_id` TEXT NOT NULL, `trigger` TEXT NOT NULL, `scheduled_at` INTEGER NOT NULL, `started_at` INTEGER NOT NULL, `ended_at` INTEGER, `state` TEXT NOT NULL, `step` INTEGER NOT NULL, `results_json` TEXT NOT NULL, `wait_json` TEXT, `seen_at` INTEGER, PRIMARY KEY(`id`), FOREIGN KEY(`task_id`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_task_runs_task_id` ON `task_runs` (`task_id`)")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_task_runs_state` ON `task_runs` (`state`)")
                LogManager.database("MIGRATION 96->97: tasks and their runs added, none", "INFO")
            }
        }

        /**
         * The chains of runs (docs/CORE.md, « Chains »): a Task's run and a routine's say which chain
         * they continue, every run so far starting its own; ai_limits gains the cap per chain, see
         * AILimitsAtV98.
         */
        private val MIGRATION_97_98 = object : ConnectionMigration(97, 98) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN chain_id TEXT")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_sessions_chain_id` ON `ai_sessions` (`chain_id`)")
                database.execSQL("ALTER TABLE task_runs ADD COLUMN chain_id TEXT")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_task_runs_chain_id` ON `task_runs` (`chain_id`)")
                // Settings that cannot be read are left as they are; reading them then fails with the reason.
                database.query("SELECT settings FROM app_settings_categories WHERE category = 'ai_limits'").use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 97->98: chain_id added, no ai_limits stored", "INFO")
                        return
                    }
                    try {
                        val rewritten = AILimitsAtV98.rewrite(org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = 'ai_limits'", arrayOf(rewritten.toString()))
                        LogManager.database("MIGRATION 97->98: chain_id added, ai_limits rewritten to $rewritten", "INFO")
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 97->98: chain_id added, ai_limits left as is (${e.message})", "ERROR")
                    }
                }
            }
        }

        /**
         * A Task's triggers (docs/CORE.md, « Triggers »), none so far; a run keeps the entry a
         * trigger gave it, none so far.
         */
        private val MIGRATION_98_99 = object : ConnectionMigration(98, 99) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE tasks ADD COLUMN triggers_json TEXT")
                database.execSQL("ALTER TABLE task_runs ADD COLUMN received_json TEXT")
                LogManager.database("MIGRATION 98->99: tasks.triggers_json and task_runs.received_json added, none", "INFO")
            }
        }

        /**
         * A routine's triggers (docs/CORE.md, « Triggers »), in the column that held trigger ids
         * nothing ever gave: renamed, every routine started by nothing but its schedule, its
         * history copies following.
         */
        private val MIGRATION_99_100 = object : ConnectionMigration(99, 100) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE automations RENAME COLUMN trigger_ids_json TO triggers_json")
                database.execSQL("UPDATE automations SET triggers_json = '[]'")
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "automations") { copy ->
                    copy.apply { remove("trigger_ids_json"); put("triggers_json", "[]") }
                }
                LogManager.database("MIGRATION 99->100: automations.trigger_ids_json now triggers_json, none", "INFO")
            }
        }

        /** The events of the zones (docs/CORE.md, « Events »), none so far. */
        private val MIGRATION_100_101 = object : ConnectionMigration(100, 101) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `events` (`id` TEXT NOT NULL, `zone_id` TEXT NOT NULL, `name` TEXT NOT NULL, `values_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`zone_id`) REFERENCES `zones`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_events_zone_id` ON `events` (`zone_id`)")
                LogManager.database("MIGRATION 100->101: events added, none", "INFO")
            }
        }

        /** The event a routine's or a Task's run that ends well emits (docs/CORE.md, « Events »), none so far. */
        private val MIGRATION_101_102 = object : ConnectionMigration(101, 102) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE automations ADD COLUMN emit_event TEXT")
                database.execSQL("ALTER TABLE tasks ADD COLUMN emit_event TEXT")
                LogManager.database("MIGRATION 101->102: automations.emit_event and tasks.emit_event added, none", "INFO")
            }
        }

        /** An event's description (docs/CORE.md, « Events »), none so far. */
        private val MIGRATION_102_103 = object : ConnectionMigration(102, 103) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE events ADD COLUMN description TEXT")
                LogManager.database("MIGRATION 102->103: events.description added, none", "INFO")
            }
        }

        /** The last judgement of the conditions a trigger names (ConditionTriggers), none so far. */
        private val MIGRATION_103_104 = object : ConnectionMigration(103, 104) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `condition_judgements` (`owner_kind` TEXT NOT NULL, `owner_id` TEXT NOT NULL, `condition_key` TEXT NOT NULL, `verdict` INTEGER, `judged_at` INTEGER NOT NULL, `failure` TEXT, `failed_since` INTEGER, PRIMARY KEY(`owner_kind`, `owner_id`, `condition_key`))")
                LogManager.database("MIGRATION 103->104: condition_judgements added, none", "INFO")
            }
        }

        /** A goal as a routine: an optional schedule, « Launch now » beside it, the one-off gone (GoalLaunchAtV105). */
        private val MIGRATION_104_105 = object : ConnectionMigration(104, 105) {
            override fun migrate(database: MigrationDatabase) {
                val withAttempts = mutableSetOf<String>()
                database.query("SELECT DISTINCT tool_instance_id FROM tool_data WHERE tooltype = 'goal'").use { cursor ->
                    while (cursor.moveToNext()) withAttempts.add(cursor.getString(0))
                }
                var count = 0
                database.query("SELECT id, config_json, created_at FROM tool_instances WHERE tooltype = 'goal'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = org.json.JSONObject(cursor.getString(1))
                            val next = app.treelune.core.versioning.GoalLaunchAtV105.config("goal", config, cursor.getLong(2), id in withAttempts)
                            if (next === config) continue
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(next.toString(), id))
                            count++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 104->105: config of goal $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { app.treelune.core.versioning.GoalLaunchAtV105.historyCopy(it) { id -> id in withAttempts } }
                LogManager.database("MIGRATION 104->105: $count goal(s) with an optional schedule, the one-off gone", "INFO")
            }
        }

        /** A monthly schedule runs on several days of the month: see MonthlyDaysAtV106. */
        private val MIGRATION_105_106 = object : ConnectionMigration(105, 106) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.MonthlyDaysAtV106
                var rewritten = 0
                for ((table, column) in v.COLUMNS) {
                    database.query("SELECT id, $column FROM $table WHERE $column IS NOT NULL AND $column != ''").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                            try {
                                v.rewrite(cursor.getString(1))?.let { database.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 105->106: $table $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.historyCopy(table, it) }
                }
                LogManager.database("MIGRATION 105->106: $rewritten monthly schedule(s) with their days as a list", "INFO")
            }
        }

        /** A Questionnaire's config without its message to the AI: see QuestionnaireAiMessageAtV112. */
        private val MIGRATION_111_112 = object : ConnectionMigration(111, 112) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.QuestionnaireAiMessageAtV112
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 111->112: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.historyCopy(it) }
                LogManager.database("MIGRATION 111->112: $rewritten questionnaire(s) without their message to the AI", "INFO")
            }
        }

        /**
         * A readout's whole sentence is its body, its core its summary: a tile that showed its
         * sentence shows its body (ReadoutBodyAtV137); a zone's icon and name laid at v136 become
         * its title (ZoneTitleAtV137). The history's copies follow.
         */
        /** An Agenda's whole-day events keep their date: see WholeDaysAtV145. */
        internal val MIGRATION_144_145 = object : ConnectionMigration(144, 145) {
            override fun migrate(database: MigrationDatabase) {
                val format = database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.FORMAT)).use { cursor ->
                    if (cursor.moveToFirst()) org.json.JSONObject(cursor.getString(0)) else null
                }
                val calendar = PointerAtV44.Calendar.of(format)
                var kept = 0
                database.query("SELECT id, timestamp, data, state FROM tool_data WHERE tooltype = 'agenda' AND timestamp IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // An entry that cannot be read stays as it was and is logged
                        try {
                            val state = if (cursor.isNull(3)) null else cursor.getString(3)
                            val next = app.treelune.core.versioning.WholeDaysAtV145.state(cursor.getLong(1), org.json.JSONObject(cursor.getString(2)), state, calendar) ?: continue
                            database.execSQL("UPDATE tool_data SET state = ? WHERE id = ?", arrayOf<Any?>(next, id))
                            kept++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 144->145: entry $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 144->145: $kept whole-day event(s) keep their date", "INFO")
            }
        }

        /** Each Study tool says its rhythm: see StudyRhythmAtV144. The history's copies follow. */
        internal val MIGRATION_143_144 = object : ConnectionMigration(143, 144) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.StudyRhythmAtV144
                var rewritten = 0
                database.query("SELECT id, config_json FROM tool_instances WHERE tooltype = ?", arrayOf<Any?>(v.TOOLTYPE)).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it is; reading it then fails with the reason
                        try {
                            v.config(cursor.getString(1))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 143->144: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.row(it) }
                LogManager.database("MIGRATION 143->144: $rewritten Study tool(s) say their rhythm", "INFO")
            }
        }

        /** Each shortcut of a Study tool gets its id: see StudyShortcutsAtV143. The history's copies follow. */
        internal val MIGRATION_142_143 = object : ConnectionMigration(142, 143) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.StudyShortcutsAtV143
                var rewritten = 0
                database.query("SELECT id, config_json FROM tool_instances WHERE tooltype = ?", arrayOf<Any?>(v.TOOLTYPE)).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it is; reading it then fails with the reason
                        try {
                            v.config(cursor.getString(1))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 142->143: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.row(it) }
                LogManager.database("MIGRATION 142->143: $rewritten Study tool(s) have their shortcuts' ids", "INFO")
            }
        }

        /** The lists a Task sends an API from a Study tool's answers read its view: see StudyListsAtV142. The history's copies follow. */
        internal val MIGRATION_141_142 = object : ConnectionMigration(141, 142) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.StudyListsAtV142
                val tools = mutableSetOf<String>()
                database.query("SELECT id FROM tool_instances WHERE tooltype = ?", arrayOf<Any?>(v.TOOLTYPE)).use { cursor -> while (cursor.moveToNext()) tools += cursor.getString(0) }
                var rewritten = 0
                if (tools.isNotEmpty()) {
                    database.query("SELECT id, steps_json FROM tasks").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            // Steps that cannot be read stay as they are; reading them then fails with the reason
                            try {
                                v.steps(cursor.getString(1), tools)?.let { database.execSQL("UPDATE tasks SET steps_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 141->142: steps of task $id left as they were: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, "tasks") { v.row(it, tools) }
                }
                LogManager.database("MIGRATION 141->142: $rewritten task(s) send a Study tool's answers from its view", "INFO")
            }
        }

        /** The interface settings lose « One column »: see UiOneColumnAtV141. */
        internal val MIGRATION_140_141 = object : ConnectionMigration(140, 141) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.UI)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 140->141: no interface settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.UiOneColumnAtV141.rewrite(app.treelune.core.database.entities.AppSettingCategories.UI, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), app.treelune.core.database.entities.AppSettingCategories.UI))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 140->141: interface settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 140->141: one_column out of the interface settings", "INFO")
            }
        }

        /**
         * What a thing's tile shows is ticked, its buttons among it, where it was four choices and
         * one gesture: see TileShowAtV140. The history's copies follow.
         */
        internal val MIGRATION_139_140 = object : ConnectionMigration(139, 140) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.TileShowAtV140
                val things = mutableMapOf<String, app.treelune.core.versioning.TileShowAtV140.Thing>()
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        things[id] = v.tool(cursor.getString(1))
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 139->140: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                v.THING_TABLES.forEach { table ->
                    database.query("SELECT id, tile_size, tile_show${if (table == "routines") ", usage" else ""} FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            val row = org.json.JSONObject().put("tile_size", cursor.getString(1)).put("tile_show", cursor.getString(2))
                            if (table == "routines") row.put("usage", cursor.getString(3))
                            things[id] = v.thing(table, row)
                            val before = row.getString("tile_show")
                            val after = v.thingRow(row, table).getString("tile_show")
                            if (after != before) { database.execSQL("UPDATE $table SET tile_show = ? WHERE id = ?", arrayOf<Any?>(after, id)); rewritten++ }
                        }
                    }
                }
                database.query("SELECT id, tile_parts FROM zones").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        v.zoneParts(cursor.getString(1), things)?.let { database.execSQL("UPDATE zones SET tile_parts = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.toolRow(it) }
                v.THING_TABLES.forEach { table -> app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.thingRow(it, table) } }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { v.zoneRow(it, things) }
                LogManager.database("MIGRATION 139->140: $rewritten tile(s) set by what they showed", "INFO")
            }
        }

        /**
         * The backgrounds of the tiles (docs/BACKGROUNDS.md): what each holds, under
         * its owner, covered by the history; their base values and programs launched apart. Both empty.
         */
        internal val MIGRATION_138_139 = object : ConnectionMigration(138, 139) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.StudyAtV139
                val decks = mutableMapOf<String, String>()
                database.query("SELECT id, config_json FROM tool_instances WHERE tooltype = ?", arrayOf<Any?>(v.FORMER)).use { cursor ->
                    while (cursor.moveToNext()) decks[cursor.getString(0)] = cursor.getString(1)
                }
                // The steps that touched a review go: their copies, taken row by row, cannot be put together
                database.execSQL("CREATE TEMP TABLE study_steps AS SELECT DISTINCT step_id FROM history_rows WHERE table_name = 'tool_data' AND (before LIKE '%\"tooltype\":\"flashcards\"%' OR after LIKE '%\"tooltype\":\"flashcards\"%')")
                database.execSQL("DELETE FROM history_rows WHERE step_id IN (SELECT step_id FROM study_steps)")
                database.execSQL("DELETE FROM history_steps WHERE id IN (SELECT step_id FROM study_steps)")
                database.execSQL("DROP TABLE study_steps")

                val readers = app.treelune.core.versioning.StudyAtV139.Readers(decks.keys)
                var rewritten = 0
                fun rewrite(table: String, column: String, where: String, transform: (String) -> String?) {
                    database.query("SELECT id, $column FROM $table WHERE $column IS NOT NULL AND $where").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            try {
                                cursor.getString(1).takeIf { it.isNotEmpty() }?.let(transform)?.let { database.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 138->139: $table $id $column left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                if (decks.isNotEmpty()) {
                    v.COLUMNS.forEach { (table, columns) -> columns.forEach { rewrite(table, it, "1 = 1", readers::json) } }
                    rewrite(v.MESSAGES, v.RICH_CONTENT, "1 = 1", readers::richContent)
                    rewrite("tool_instances", "config_json", "tooltype != 'flashcards'", readers::json)
                    rewrite("tool_data", "state", "tooltype IN ('sequence', 'path')", readers::state)
                }
                var cards = 0
                for ((id, config) in decks) {
                    database.execSQL("UPDATE tool_instances SET tooltype = ?, config_json = ? WHERE id = ?", arrayOf<Any?>(v.TYPE, v.config(config, readers.asked.filter { it.toolId == id }), id))
                    val rows = mutableListOf<org.json.JSONObject>()
                    database.query("SELECT id, timestamp, data, state, created_at, updated_at FROM tool_data WHERE tool_instance_id = ?", arrayOf<Any?>(id)).use { cursor ->
                        while (cursor.moveToNext()) rows += org.json.JSONObject().put("id", cursor.getString(0)).put("timestamp", if (cursor.isNull(1)) org.json.JSONObject.NULL else cursor.getLong(1))
                            .put("data", cursor.getString(2)).put("state", if (cursor.isNull(3)) org.json.JSONObject.NULL else cursor.getString(3)).put("created_at", cursor.getLong(4)).put("updated_at", cursor.getLong(5))
                    }
                    // A review that does not read throws here, and the whole migration is given up
                    val entries = v.entries(rows)
                    val kept = entries.map { it.getString("id") }.toSet()
                    rows.map { it.getString("id") }.filter { it !in kept }.forEach { database.execSQL("DELETE FROM tool_data WHERE id = ?", arrayOf<Any?>(it)) }
                    entries.forEach { entry ->
                        database.execSQL("UPDATE tool_data SET tooltype = ?, timestamp = NULL, data = ?, state = ?, updated_at = ? WHERE id = ?",
                            arrayOf<Any?>(v.TYPE, entry.getString("data"), entry.getString("state"), entry.getLong("updated_at"), entry.getString("id")))
                    }
                    cards += entries.size
                }
                (v.COLUMNS.keys + "tool_data").forEach { table -> app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { readers.row(table, it) } }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.toolRow(it, readers) }
                LogManager.database("MIGRATION 138->139: ${decks.size} Flashcards tool(s) become Study, $cards card(s), $rewritten column(s) that read them", "INFO")
            }
        }

        /** The tiles' backgrounds, and what their programs keep. */
        private val MIGRATION_137_138 = object : ConnectionMigration(137, 138) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `backgrounds` (`owner` TEXT NOT NULL, `background` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`owner`))")
                database.execSQL("CREATE TABLE IF NOT EXISTS `background_states` (`owner` TEXT NOT NULL, `state` TEXT NOT NULL, PRIMARY KEY(`owner`))")
                LogManager.database("MIGRATION 137->138: backgrounds added, none", "INFO")
            }
        }

        private val MIGRATION_136_137 = object : ConnectionMigration(136, 137) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.ReadoutBodyAtV137
                val readouts = mutableSetOf<String>()
                var rewritten = 0
                database.query("SELECT id, tile_show FROM readouts").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        readouts += id
                        val show = org.json.JSONObject(cursor.getString(1))
                        v.show(show)?.let { database.execSQL("UPDATE readouts SET tile_show = ? WHERE id = ?", arrayOf<Any?>(it.toString(), id)); rewritten++ }
                    }
                }
                val title = app.treelune.core.versioning.ZoneTitleAtV137
                database.query("SELECT id, tile_parts FROM zones").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val titled = title.zoneParts(cursor.getString(1)) ?: cursor.getString(1)
                        val parts = v.zoneParts(titled, readouts) ?: titled
                        if (parts != cursor.getString(1)) { database.execSQL("UPDATE zones SET tile_parts = ? WHERE id = ?", arrayOf<Any?>(parts, id)); rewritten++ }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "readouts") { v.readoutRow(it) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { v.zoneRow(title.zoneRow(it), readouts) }
                LogManager.database("MIGRATION 136->137: $rewritten readout tile(s) showing their sentence as their body", "INFO")
            }
        }

        /**
         * A thing's tile is set by four choices the app lays (`tile_show`), no longer laid by hand;
         * a zone's keeps its blocks, its header become its icon and its name, each thing's parts one
         * piece: see TileShowAtV136. The history's copies follow.
         */
        private val MIGRATION_135_136 = object : ConnectionMigration(135, 136) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.TileShowAtV136
                val values = mutableSetOf<String>()
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        if (v.valueSecond("tool_instances", cursor.getString(1))) values += id
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 135->136: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                v.THING_TABLES.forEach { table ->
                    database.execSQL("ALTER TABLE $table RENAME COLUMN tile_parts TO tile_show")
                    database.query("SELECT id, tile_size, tile_show FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            if (v.valueSecond(table)) values += id
                            val (size, show) = v.thing(cursor.getString(1), cursor.getString(2), v.valueSecond(table))
                            database.execSQL("UPDATE $table SET tile_size = ?, tile_show = ? WHERE id = ?", arrayOf<Any?>(size, show.toString(), id))
                            rewritten++
                        }
                    }
                }
                database.query("SELECT id, tile_size, tile_parts FROM zones").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val parts = v.zone(cursor.getString(1), cursor.getString(2)) { it in values }
                        database.execSQL("UPDATE zones SET tile_parts = ? WHERE id = ?", arrayOf<Any?>(parts.toString(), id))
                        rewritten++
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.toolRow(it) }
                v.THING_TABLES.forEach { table -> app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.thingRow(it, table) } }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { v.zoneRow(it) { id -> id in values } }
                LogManager.database("MIGRATION 135->136: $rewritten tile(s) set by their choices", "INFO")
            }
        }

        /**
         * The time of day a formula places in a day is placed in the day of an instant it is
         * given: `today_at(t)` becomes `day_at(t, now())` in a variable's values: see DayAtAtV135.
         * The history's copies follow.
         */
        private val MIGRATION_134_135 = object : ConnectionMigration(134, 135) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.DayAtAtV135
                var rewritten = 0
                database.query("SELECT id, definition_json FROM variables").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A definition that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.definition(cursor.getString(1))?.let { database.execSQL("UPDATE variables SET definition_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 134->135: variable $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "variables") { v.row(it) }
                LogManager.database("MIGRATION 134->135: $rewritten variable(s) placing a time in the day read by now()", "INFO")
            }
        }

        /**
         * A tile's parts (TileParts) take the place of its forms: its size in width × height
         * alone, and what it shows laid on its cells, a zone's pieces among them: see
         * TilePartsAtV134. The history's copies follow.
         */
        private val MIGRATION_133_134 = object : ConnectionMigration(133, 134) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.TilePartsAtV134
                (v.THING_TABLES + "zones").forEach { table -> database.execSQL("ALTER TABLE $table ADD COLUMN tile_parts TEXT NOT NULL DEFAULT '[]'") }
                val things = mutableMapOf<String, app.treelune.core.versioning.TilePartsAtV134.Thing>()
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        things[id] = v.tool(cursor.getString(1))
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 133->134: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                database.query("SELECT id, definition_json FROM variables").use { cursor -> while (cursor.moveToNext()) things[cursor.getString(0)] = v.variable(cursor.getString(1)) }
                database.query("SELECT id FROM routines").use { cursor -> while (cursor.moveToNext()) things[cursor.getString(0)] = v.ROUTINE }
                database.query("SELECT id FROM tasks").use { cursor -> while (cursor.moveToNext()) things[cursor.getString(0)] = v.TASK }
                database.query("SELECT id FROM readouts").use { cursor -> while (cursor.moveToNext()) things[cursor.getString(0)] = v.READOUT }
                v.THING_TABLES.forEach { table ->
                    database.query("SELECT id, tile_size FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            val former = cursor.getString(1)
                            database.execSQL("UPDATE $table SET tile_size = ?, tile_parts = ? WHERE id = ?",
                                arrayOf<Any?>(v.size(former), v.thingParts(former, things.getValue(id)).toString(), id))
                            rewritten++
                        }
                    }
                }
                database.query("SELECT id, tile_size, tile_pieces, tile_pieces_icons FROM zones").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val former = cursor.getString(1)
                        val parts = v.zoneParts(former, if (cursor.isNull(2)) null else cursor.getString(2), cursor.getInt(3) != 0) { things[it] ?: v.UNKNOWN }
                        database.execSQL("UPDATE zones SET tile_size = ?, tile_parts = ? WHERE id = ?", arrayOf<Any?>(v.size(former), parts.toString(), id))
                        rewritten++
                    }
                }
                database.execSQL("ALTER TABLE zones DROP COLUMN tile_pieces")
                database.execSQL("ALTER TABLE zones DROP COLUMN tile_pieces_icons")
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.toolRow(it) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "variables") { v.thingRow(it, v.variable(it.optString("definition_json", "{}"))) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "routines") { v.thingRow(it, v.ROUTINE) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tasks") { v.thingRow(it, v.TASK) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "readouts") { v.thingRow(it, v.READOUT) }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { v.zoneRow(it) { id -> things[id] ?: v.UNKNOWN } }
                LogManager.database("MIGRATION 133->134: $rewritten tile(s) given their parts", "INFO")
            }
        }

        /** A Schema box folded only to fit becomes open, the app never folding one to fit: see SchemaFoldAtV133. */
        private val MIGRATION_132_133 = object : ConnectionMigration(132, 133) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.SchemaFoldAtV133
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances WHERE tooltype = 'schema'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 132->133: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.historyCopy(it) }
                LogManager.database("MIGRATION 132->133: $rewritten schema(s) without boxes folded to fit", "INFO")
            }
        }

        /** The Goal tool type taken out, its tools, entries, files and history steps with it: see GoalRemovedAtV132. */
        internal val MIGRATION_131_132 = object : ConnectionMigration(131, 132) {
            override fun migrate(database: MigrationDatabase) {
                val removed = app.treelune.core.versioning.GoalRemovedAtV132.migrate(database)
                LogManager.database("MIGRATION 131->132: ${removed.tools} Goal(s) and ${removed.entries} attempt(s) removed, ${removed.steps} history step(s) with them", "INFO")
            }
        }

        /** A Path's kind names its default state, the last without a rule until then: see PathDefaultStateAtV131. The history's copies of a config follow. */
        private val MIGRATION_130_131 = object : ConnectionMigration(130, 131) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.PathDefaultStateAtV131
                var changed = 0
                database.query("SELECT id, config_json FROM tool_instances WHERE tooltype = 'path'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            v.config(cursor.getString(1))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); changed++ }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 130->131: Path $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.row(it) }
                LogManager.database("MIGRATION 130->131: $changed Path(s) given their default states", "INFO")
            }
        }

        /**
         * A Path's runs say their status, those done keeping their config: see PathRunsAtV130. The
         * history's copies of a config or of what reads a Path follow; those of a Path's entries
         * stay as they are, a copy of a run done being put back without its config kept, shown with
         * the Path's.
         */
        private val MIGRATION_129_130 = object : ConnectionMigration(129, 130) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.PathRunsAtV130
                val paths = mutableListOf<Pair<String, String>>()
                v.COLUMNS.forEach { (table, columns) ->
                    val type = if (table == "tool_instances") ", tooltype" else ""
                    database.query("SELECT id, ${columns.joinToString(", ")}$type FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            columns.forEachIndexed { i, column ->
                                val json = if (cursor.isNull(i + 1)) return@forEachIndexed else cursor.getString(i + 1).takeIf { it.isNotEmpty() } ?: return@forEachIndexed
                                try {
                                    val tooltype = if (type.isEmpty()) null else cursor.getString(columns.size + 1)
                                    val changed = if (tooltype != null) v.config(tooltype, json) else v.json(json)
                                    changed?.let { database.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf<Any?>(it, id)) }
                                    if (tooltype == "path") paths += id to (changed ?: json)
                                } catch (e: Exception) {
                                    LogManager.database("MIGRATION 129->130: $table $id $column left as it was: ${e.message}", "ERROR", e)
                                }
                            }
                        }
                    }
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.row(table, it) }
                }
                var frozen = 0
                for ((path, config) in paths) {
                    val states = mutableMapOf<String, String>()
                    database.query("SELECT id, state FROM tool_data WHERE tool_instance_id = ? AND state IS NOT NULL", arrayOf<Any?>(path)).use { cursor ->
                        while (cursor.moveToNext()) states[cursor.getString(0)] = cursor.getString(1)
                    }
                    v.states(config, states).forEach { (id, state) -> database.execSQL("UPDATE tool_data SET state = ? WHERE id = ?", arrayOf<Any?>(state, id)); frozen++ }
                }
                LogManager.database("MIGRATION 129->130: ${paths.size} Path(s), $frozen stage(s) of runs done marked", "INFO")
            }
        }

        /** A fallback choice among the AI providers, in the settings and on a routine (ProviderFallback): none at first. */
        private val MIGRATION_128_129 = object : ConnectionMigration(128, 129) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE ai_provider_configs ADD COLUMN is_fallback INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE routines ADD COLUMN fallback_provider_id TEXT")
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN fallback_provider_id TEXT")
                LogManager.database("MIGRATION 128->129: fallback providers added, none", "INFO")
            }
        }

        /** The widgets of the phone's home screen (WidgetEntity): their table, empty. */
        private val MIGRATION_127_128 = object : ConnectionMigration(127, 128) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `widgets` (`app_widget_id` INTEGER NOT NULL, `tile_pieces` TEXT, `names` INTEGER NOT NULL, PRIMARY KEY(`app_widget_id`))")
                LogManager.database("MIGRATION 127->128: widgets added, none", "INFO")
            }
        }

        /**
         * A piece of a zone's tile has a form and the gesture it shows, in place of its summary, the
         * history's copies with them: see TilePieceFormsAtV127. A thing deleted since is found in the
         * history's copies, an undo bringing it back on its zone's tile.
         */
        private val MIGRATION_126_127 = object : ConnectionMigration(126, 127) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.TilePieceFormsAtV127
                val gestures = mutableMapOf<String, String>()
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) v.gestureOfTool(cursor.getString(1), cursor.getString(2))?.let { gestures[cursor.getString(0)] = it }
                }
                listOf("tasks", "routines").forEach { table ->
                    database.query("SELECT id FROM $table").use { cursor -> while (cursor.moveToNext()) gestures[cursor.getString(0)] = v.START }
                }
                database.query("SELECT DISTINCT row_id FROM history_rows WHERE table_name IN ('tasks', 'routines')").use { cursor ->
                    while (cursor.moveToNext()) gestures[cursor.getString(0)] = v.START
                }
                // The latest copy of a tool no longer there
                database.query("SELECT row_id, before FROM history_rows WHERE table_name = 'tool_instances' AND before IS NOT NULL " +
                    "AND row_id NOT IN (SELECT id FROM tool_instances) ORDER BY id").use { cursor ->
                    while (cursor.moveToNext()) {
                        try {
                            val copy = org.json.JSONObject(cursor.getString(1))
                            if (copy.has("tooltype") && copy.has("config_json"))
                                v.gestureOfTool(copy.getString("tooltype"), copy.getString("config_json"))?.let { gestures[cursor.getString(0)] = it }
                        } catch (e: org.json.JSONException) {
                            LogManager.database("MIGRATION 126->127: copy of tool ${cursor.getString(0)} not read: ${e.message}", "ERROR", e)
                        }
                    }
                }
                var rewritten = 0
                database.query("SELECT id, tile_pieces FROM zones WHERE tile_pieces IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        database.execSQL("UPDATE zones SET tile_pieces = ? WHERE id = ?", arrayOf<Any?>(v.pieces(cursor.getString(1), gestures), cursor.getString(0)))
                        rewritten++
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { v.zone(it, gestures) }
                LogManager.database("MIGRATION 126->127: the tile pieces of $rewritten zone(s) given their form", "INFO")
            }
        }

        /** The connector's data threshold at the former default lowered: see ExternalAccessDataAtV126. */
        private val MIGRATION_125_126 = object : ConnectionMigration(125, 126) {
            override fun migrate(database: MigrationDatabase) {
                val category = app.treelune.core.database.entities.AppSettingCategories.EXTERNAL_ACCESS
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(category)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 125->126: no external access settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.ExternalAccessDataAtV126.rewrite(category, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 125->126: external access settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 125->126: the connector's data threshold at the former default lowered", "INFO")
            }
        }

        /** A variable's tile lays its values by halves or on the whole width: its column `item_width`, none set. */
        private val MIGRATION_124_125 = object : ConnectionMigration(124, 125) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE variables ADD COLUMN item_width TEXT")
                LogManager.database("MIGRATION 124->125: variables.item_width added", "INFO")
            }
        }

        /**
         * A variable is a list of values, each with a key, which whatever reads it names: each
         * definition, each formula's `{var:ID}` and each term `{"variable"}` given the key `value`,
         * the history's copies with them: see VariableValuesAtV124.
         */
        private val MIGRATION_123_124 = object : ConnectionMigration(123, 124) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.VariableValuesAtV124
                var rewritten = 0
                (v.COLUMNS + ("variables" to listOf("definition_json"))).forEach { (table, columns) ->
                    database.query("SELECT id, ${columns.joinToString(", ")} FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            columns.forEachIndexed { i, column ->
                                val json = if (cursor.isNull(i + 1)) return@forEachIndexed else cursor.getString(i + 1).takeIf { it.isNotEmpty() } ?: return@forEachIndexed
                                try {
                                    (if (table == "variables") v.definition(json) else v.json(json))
                                        ?.let { database.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                                } catch (e: Exception) {
                                    LogManager.database("MIGRATION 123->124: $table $id $column left as it was: ${e.message}", "ERROR", e)
                                }
                            }
                        }
                    }
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.row(table, it) }
                }
                LogManager.database("MIGRATION 123->124: $rewritten column(s) with their variables' values named", "INFO")
            }
        }

        /**
         * A tile may be hidden from its page (docs/UI.md, « Hidden tiles »): a
         * column `hidden` on each table of what a page's grid holds, none hidden, the history's
         * copies with it.
         */
        private val MIGRATION_122_123 = object : ConnectionMigration(122, 123) {
            override fun migrate(database: MigrationDatabase) {
                HIDDEN_TABLES.forEach { table ->
                    database.execSQL("ALTER TABLE $table ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { copy -> copy.apply { if (!has("hidden")) put("hidden", 0) } }
                }
                LogManager.database("MIGRATION 122->123: ${HIDDEN_TABLES.size} tables with their tiles' hidden column", "INFO")
            }
        }

        /** The tables whose rows are tiles of a page, each with its column `hidden` from v123. */
        private val HIDDEN_TABLES = listOf("zones", "tool_instances", "variables", "routines", "tasks", "readouts")

        /** A Schema box's `folded` become `fold`, one of three values: see SchemaFoldAtV122. */
        private val MIGRATION_121_122 = object : ConnectionMigration(121, 122) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.SchemaFoldAtV122
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.toolConfig(cursor.getString(1), cursor.getString(2))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 121->122: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.historyCopy(it) }
                LogManager.database("MIGRATION 121->122: $rewritten schema(s) with their boxes' folding in three values", "INFO")
            }
        }

        /**
         * A variable's series is a view of the variable, which a selection names: each selection of a
         * variable gets `"view": "series"`, the history's copies with them: see SeriesViewAtV121.
         */
        private val MIGRATION_120_121 = object : ConnectionMigration(120, 121) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.SeriesViewAtV121
                var rewritten = 0
                v.COLUMNS.forEach { (table, columns) ->
                    database.query("SELECT id, ${columns.joinToString(", ")} FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            columns.forEachIndexed { i, column ->
                                val json = if (cursor.isNull(i + 1)) return@forEachIndexed else cursor.getString(i + 1).takeIf { it.isNotEmpty() } ?: return@forEachIndexed
                                try {
                                    v.json(json)?.let { database.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                                } catch (e: Exception) {
                                    LogManager.database("MIGRATION 120->121: $table $id $column left as it was: ${e.message}", "ERROR", e)
                                }
                            }
                        }
                    }
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.row(table, it) }
                }
                LogManager.database("MIGRATION 120->121: $rewritten column(s) with their series named as a view", "INFO")
            }
        }

        /**
         * A readout reaches its zone's tile only as a piece of the tile: each readout that ticked
         * the place `zone_tile` joins its zone's `tile_pieces`, the place leaving its settings, the
         * history's copies with them: see ReadoutTilePiecesAtV120. A zone's tile draws its pieces in
         * text or in icons: its column `tile_pieces_icons`, in text for every zone.
         *
         * A zone no longer names an identity: a conversation routine with one does what its card
         * did. The column goes, the history's copies without it; what the zones named is not kept.
         *
         * A file says whether it is a link (`linked`), a link's address being optional: every row
         * with a `uri` is one. The history's copies say it too, since a copy holding a `uri`
         * without it would be put back as a kept file with an address, which FileEntity refuses.
         */
        private val MIGRATION_119_120 = object : ConnectionMigration(119, 120) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE zones ADD COLUMN tile_pieces_icons INTEGER NOT NULL DEFAULT 0")
                val v = app.treelune.core.versioning.ReadoutTilePiecesAtV120
                val moved = mutableListOf<app.treelune.core.versioning.ReadoutTilePiecesAtV120.Readout>()
                database.query("SELECT id, zone_id, \"group\", grid_x, grid_y, settings_json FROM readouts").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val settings = v.settings(cursor.getString(5)) ?: continue
                        database.execSQL("UPDATE readouts SET settings_json = ? WHERE id = ?", arrayOf<Any?>(settings, id))
                        moved += app.treelune.core.versioning.ReadoutTilePiecesAtV120.Readout(id, cursor.getString(1),
                            if (cursor.isNull(2)) null else cursor.getString(2), cursor.getInt(3), cursor.getInt(4))
                    }
                }
                val byZone = moved.groupBy { it.zoneId }
                byZone.forEach { (zoneId, readouts) ->
                    database.query("SELECT tile_pieces, tool_groups FROM zones WHERE id = ?", arrayOf<Any?>(zoneId)).use { cursor ->
                        if (!cursor.moveToNext()) return@use
                        val pieces = v.pieces(if (cursor.isNull(0)) null else cursor.getString(0), if (cursor.isNull(1)) null else cursor.getString(1), readouts)
                        database.execSQL("UPDATE zones SET tile_pieces = ? WHERE id = ?", arrayOf<Any?>(pieces, zoneId))
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "readouts") { copy ->
                    copy.optString("settings_json").takeIf { copy.has("settings_json") && !copy.isNull("settings_json") }
                        ?.let { v.settings(it) }?.let { copy.put("settings_json", it) }
                    copy
                }
                // A zone put back as it was before keeps the readouts on its tile
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { copy ->
                    byZone[copy.optString("id")]?.let { readouts ->
                        copy.put("tile_pieces", v.pieces(copy.optString("tile_pieces").takeIf { copy.has("tile_pieces") && !copy.isNull("tile_pieces") },
                            copy.optString("tool_groups").takeIf { copy.has("tool_groups") && !copy.isNull("tool_groups") }, readouts) ?: org.json.JSONObject.NULL)
                    }
                    copy
                }
                database.execSQL("ALTER TABLE zones DROP COLUMN identity_id")
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "zones") { copy -> copy.apply { remove("identity_id") } }
                database.execSQL("ALTER TABLE files ADD COLUMN linked INTEGER NOT NULL DEFAULT 0")
                database.execSQL("UPDATE files SET linked = 1 WHERE uri IS NOT NULL")
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "files") { copy ->
                    copy.put("linked", if (copy.has("uri") && !copy.isNull("uri")) 1 else 0)
                }
                LogManager.database("MIGRATION 119->120: ${moved.size} readout(s) moved into their zone's tile pieces, zones.identity_id dropped, files.linked added", "INFO")
            }
        }

        /** A zone's tile lists pieces of the zone: its column `tile_pieces`, empty for every zone. */
        private val MIGRATION_118_119 = object : ConnectionMigration(118, 119) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE zones ADD COLUMN tile_pieces TEXT")
                LogManager.database("MIGRATION 118->119: zones.tile_pieces added", "INFO")
            }
        }

        /** A routine's usage `both` becomes `alone_or_conversation`, beside the new `conversation_or_alone`: see RoutineUsagesAtV118. */
        private val MIGRATION_117_118 = object : ConnectionMigration(117, 118) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.RoutineUsagesAtV118
                database.execSQL("UPDATE ${v.TABLE} SET ${v.KEY} = ? WHERE ${v.KEY} = ?", arrayOf<Any?>(v.CURRENT, v.FORMER))
                app.treelune.core.versioning.HistoryCopies.rewrite(database, v.TABLE) { v.values(it) }
                LogManager.database("MIGRATION 117->118: routine usage both became alone_or_conversation", "INFO")
            }
        }

        /**
         * A tile's display mode becomes its size: the column renamed
         * `tile_size` in the tables that keep it, the key in a tool's config, each mode the size it
         * had, the history's copies with them: see TileSizesAtV117.
         */
        private val MIGRATION_116_117 = object : ConnectionMigration(116, 117) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.TileSizesAtV117
                val cases = app.treelune.core.versioning.TileSizesAtV117.MODES.entries.joinToString(" ") { (mode, size) -> "WHEN '$mode' THEN '$size'" }
                v.TABLES.forEach { table ->
                    database.execSQL("ALTER TABLE $table RENAME COLUMN ${v.FORMER} TO ${v.KEY}")
                    database.execSQL("UPDATE $table SET ${v.KEY} = CASE ${v.KEY} $cases ELSE ${v.KEY} END")
                }
                var rewritten = 0
                database.query("SELECT id, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.config(cursor.getString(1))?.let { database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 116->117: tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                v.TABLES.forEach { table -> app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.values(it) } }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tool_instances") { v.tool(it) }
                LogManager.database("MIGRATION 116->117: display modes became tile sizes, $rewritten tool(s)", "INFO")
            }
        }

        /** Selections say their order, readings their first entry: see SelectionSortAtV116. */
        private val MIGRATION_115_116 = object : ConnectionMigration(115, 116) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.SelectionSortAtV116
                val tools = app.treelune.core.versioning.SelectionSortAtV116.Tools(buildMap {
                    database.query("SELECT id, tooltype FROM tool_instances").use { cursor -> while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) }
                })
                var rewritten = 0
                /** Each [columns] of [table] rewritten by [transform] (null: unchanged); a row that cannot be read stays as it was and is logged. */
                fun rewrite(table: String, columns: List<String>, transform: (column: String, json: String, row: Map<String, String?>) -> String?) {
                    database.query("SELECT id, ${columns.joinToString(", ")}${if (table == "tool_instances") ", tooltype" else ""} FROM $table").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            val row = (0 until cursor.columnCount).associate { cursor.getColumnName(it) to (if (cursor.isNull(it)) null else cursor.getString(it)) }
                            columns.forEach { column ->
                                val json = row[column]?.takeIf { it.isNotEmpty() } ?: return@forEach
                                try {
                                    transform(column, json, row)?.let { database.execSQL("UPDATE $table SET $column = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                                } catch (e: Exception) {
                                    LogManager.database("MIGRATION 115->116: $table $id $column left as it was: ${e.message}", "ERROR", e)
                                }
                            }
                        }
                    }
                }
                rewrite("tool_instances", listOf("config_json")) { _, json, row -> v.config(row["tooltype"] ?: "", json, tools) }
                v.COLUMNS.forEach { (table, columns) -> rewrite(table, columns) { _, json, _ -> v.json(json, tools) } }
                rewrite("session_messages", listOf("rich_content_json")) { _, json, _ -> v.richContent(json, tools) }
                // A Session started: its run holds its steps' readings
                database.query("SELECT id, state FROM tool_data WHERE tooltype = 'sequence' AND state LIKE '%reduction%'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            v.entryState(cursor.getString(1), tools)?.let { database.execSQL("UPDATE tool_data SET state = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 115->116: tool_data $id state left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                (v.COLUMNS.keys + "tool_instances" + "tool_data").forEach { table -> app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.row(table, it, tools) } }
                LogManager.database("MIGRATION 115->116: $rewritten column(s) with their selections' order and their readings' reductions", "INFO")
            }
        }

        /** A routine's usage: alone, as a conversation, or both, every routine so far both. */
        private val MIGRATION_114_115 = object : ConnectionMigration(114, 115) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE routines ADD COLUMN usage TEXT NOT NULL DEFAULT 'both'")
                database.execSQL("ALTER TABLE routines ADD COLUMN invited_for INTEGER")
                database.execSQL("ALTER TABLE routines ADD COLUMN invitation_waiting INTEGER NOT NULL DEFAULT 0")
                LogManager.database("MIGRATION 114->115: routines' usage added, every routine run alone and opened as a conversation", "INFO")
            }
        }

        /** An API says its kind, every one so far a web service: see ApiKindAtV114. */
        private val MIGRATION_113_114 = object : ConnectionMigration(113, 114) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.ApiKindAtV114
                var rewritten = 0
                database.query("SELECT id, config_json FROM apis").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.config(cursor.getString(1))?.let { database.execSQL("UPDATE apis SET config_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 113->114: API $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "apis") { v.api(it) }
                LogManager.database("MIGRATION 113->114: $rewritten API(s) said to be web services", "INFO")
            }
        }

        /** A file's link to a file of the phone, none: every file kept so far is a copy (docs/DATA.md, « Linked files »). */
        private val MIGRATION_112_113 = object : ConnectionMigration(112, 113) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE files ADD COLUMN uri TEXT")
                LogManager.database("MIGRATION 112->113: files' uri added, every file a copy", "INFO")
            }
        }

        /** A zone's columns of gathered readouts, none: it follows the home screen's. */
        private val MIGRATION_110_111 = object : ConnectionMigration(110, 111) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE zones ADD COLUMN readout_columns TEXT")
                LogManager.database("MIGRATION 110->111: zones' readout_columns added, following the home screen", "INFO")
            }
        }

        /** A readout's short form, its core: see ReadoutCoreAtV110. */
        private val MIGRATION_109_110 = object : ConnectionMigration(109, 110) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.ReadoutCoreAtV110
                var rewritten = 0
                database.query("SELECT id, settings_json FROM readouts").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.settings(cursor.getString(1))?.let { database.execSQL("UPDATE readouts SET settings_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 109->110: readout $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "readouts") { v.readout(it) }
                LogManager.database("MIGRATION 109->110: $rewritten readout(s) with their sentence as their core", "INFO")
            }
        }

        /** The readouts of the zones (docs/DATA.md, « Readouts »), none so far. */
        private val MIGRATION_108_109 = object : ConnectionMigration(108, 109) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS `readouts` (`id` TEXT NOT NULL, `zone_id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT, `icon_name` TEXT NOT NULL, `icon_color` TEXT, `texture` TEXT, `display_mode` TEXT NOT NULL, `group` TEXT, `grid_x` INTEGER NOT NULL, `grid_y` INTEGER NOT NULL, `settings_json` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`zone_id`) REFERENCES `zones`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                database.execSQL("CREATE INDEX IF NOT EXISTS `index_readouts_zone_id` ON `readouts` (`zone_id`)")
                LogManager.database("MIGRATION 108->109: readouts added, none", "INFO")
            }
        }

        /** What a Task's step joins to a routine's message is a list of blocks: see RunRoutineBlocksAtV108. Internal: RunRoutineBlocksAtV108MigrationTest runs it. */
        internal val MIGRATION_107_108 = object : ConnectionMigration(107, 108) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.RunRoutineBlocksAtV108
                var rewritten = 0
                database.query("SELECT id, steps_json FROM tasks WHERE steps_json IS NOT NULL AND steps_json != ''").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged: reading it then fails with the reason
                        try {
                            v.steps(cursor.getString(1))?.let { database.execSQL("UPDATE tasks SET steps_json = ? WHERE id = ?", arrayOf<Any?>(it, id)); rewritten++ }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 107->108: task $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                app.treelune.core.versioning.HistoryCopies.rewrite(database, "tasks") { v.task(it) }
                LogManager.database("MIGRATION 107->108: $rewritten Task(s) with their routine steps' blocks", "INFO")
            }
        }

        /** The routines' stored names say routine where they said automation: see RoutinesAtV107. Internal: RoutinesAtV107MigrationTest runs it. */
        internal val MIGRATION_106_107 = object : ConnectionMigration(106, 107) {
            override fun migrate(database: MigrationDatabase) {
                val v = app.treelune.core.versioning.RoutinesAtV107
                // The table and the sessions' column renamed, their indices under the names Room gives them
                database.execSQL("ALTER TABLE ${v.OLD_TABLE} RENAME TO ${v.NEW_TABLE}")
                database.execSQL("ALTER TABLE ai_sessions RENAME COLUMN automation_id TO routine_id")
                for ((old, create) in v.INDICES) {
                    database.execSQL("DROP INDEX IF EXISTS `$old`")
                    database.execSQL(create)
                }
                database.execSQL("UPDATE ai_sessions SET type = ? WHERE type = ?", arrayOf<Any?>(v.NEW_SESSION_TYPE, v.OLD_SESSION_TYPE))
                // The JSON columns that name a routine, a row that cannot be read staying as it was and logged
                var rewritten = 0
                fun rewriteColumn(table: String, key: String, column: String, rewrite: (String, String) -> String?) {
                    database.query("SELECT $key, $column FROM $table WHERE $column IS NOT NULL AND $column != ''").use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            try {
                                rewrite(id, cursor.getString(1))?.let { database.execSQL("UPDATE $table SET $column = ? WHERE $key = ?", arrayOf<Any?>(it, id)); rewritten++ }
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 106->107: $table $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                rewriteColumn("session_messages", "id", "system_message_json") { _, json -> v.systemMessage(json) }
                rewriteColumn("tasks", "id", "steps_json") { _, json -> v.steps(json) }
                rewriteColumn("app_settings_categories", "category", "settings") { category, json -> v.settings(category, json) }
                // The history's copies, the routines' under their table's new name
                database.execSQL("UPDATE history_rows SET table_name = ? WHERE table_name = ?", arrayOf<Any?>(v.NEW_TABLE, v.OLD_TABLE))
                for (table in listOf("ai_sessions", "session_messages", "tasks", "app_settings_categories")) {
                    app.treelune.core.versioning.HistoryCopies.rewrite(database, table) { v.historyCopy(table, it) }
                }
                LogManager.database("MIGRATION 106->107: the routines' names renamed, $rewritten JSON value(s) rewritten", "INFO")
            }
        }

        /** The connector gains its own data threshold: see ExternalAccessDataAtV84. */
        private val MIGRATION_83_84 = object : ConnectionMigration(83, 84) {
            override fun migrate(database: MigrationDatabase) {
                val category = app.treelune.core.database.entities.AppSettingCategories.EXTERNAL_ACCESS
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(category)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 83->84: no external access settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.ExternalAccessDataAtV84.rewrite(category, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 83->84: external access settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 83->84: external access settings gain the connector's data threshold", "INFO")
            }
        }

        /** A conversation's own reasoning (SessionReasoning): two columns, empty, every session following its provider as before. */
        private val MIGRATION_73_74 = object : ConnectionMigration(73, 74) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN reasoning_thinking_off INTEGER")
                database.execSQL("ALTER TABLE ai_sessions ADD COLUMN reasoning_effort TEXT")
                LogManager.database("MIGRATION 73->74: sessions given their own reasoning, none set", "INFO")
            }
        }

        /** The counter tracking tools made numeric (CounterAtV73), their entries given the counter's unit. */
        private val MIGRATION_72_73 = object : ConnectionMigration(72, 73) {
            override fun migrate(database: MigrationDatabase) {
                val units = mutableMapOf<String, String>()
                var tools = 0
                database.query("SELECT id, config_json FROM tool_instances WHERE tooltype = 'tracking'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = org.json.JSONObject(cursor.getString(1))
                            val next = app.treelune.core.versioning.CounterAtV73.config("tracking", config)
                            if (next === config) continue
                            app.treelune.core.versioning.CounterAtV73.counterUnit("tracking", config)?.let { units[id] = it }
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf<Any?>(next.toString(), id))
                            tools++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 72->73: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                var entries = 0
                units.forEach { (toolId, unit) ->
                    database.query("SELECT id, data FROM tool_data WHERE tool_instance_id = ?", arrayOf<Any?>(toolId)).use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            // An entry that cannot be read stays as it was and is logged
                            try {
                                val data = app.treelune.core.versioning.CounterAtV73.entryData(org.json.JSONObject(cursor.getString(1)), unit)
                                database.execSQL("UPDATE tool_data SET data = ? WHERE id = ?", arrayOf<Any?>(data.toString(), id))
                                entries++
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 72->73: entry $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                LogManager.database("MIGRATION 72->73: $tools counter(s) made numeric, $entries entry(ies) given their unit", "INFO")
            }
        }

        /**
         * The secret settings sealed (SecretsAtV72): every AI provider's API key, the relay's secret.
         * A config that cannot be read stays as it is; reading it then fails with the reason.
         */
        private val MIGRATION_71_72 = object : ConnectionMigration(71, 72) {
            override fun migrate(database: MigrationDatabase) {
                val box = app.treelune.core.secrets.SecretBox.of()
                var sealed = 0
                database.query("SELECT provider_id, config_json FROM ai_provider_configs").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            val config = app.treelune.core.versioning.SecretsAtV72.providerConfig(org.json.JSONObject(cursor.getString(1)), box)
                            database.execSQL("UPDATE ai_provider_configs SET config_json = ? WHERE provider_id = ?", arrayOf<Any?>(config.toString(), id))
                            sealed++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 71->72: config of provider $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                val category = app.treelune.core.database.entities.AppSettingCategories.EXTERNAL_ACCESS
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(category)).use { cursor ->
                    if (cursor.moveToFirst()) {
                        try {
                            val settings = app.treelune.core.versioning.SecretsAtV72.appSettings(category, org.json.JSONObject(cursor.getString(0)), box)
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 71->72: external access settings left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 71->72: the secrets of $sealed provider config(s) and of the external access sealed", "INFO")
            }
        }

        /** A connector client's access mask (docs/AI.md, « Levels »): a new column, an empty list, every client reaching everything as before. */
        private val MIGRATION_70_71 = object : ConnectionMigration(70, 71) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE mcp_clients ADD COLUMN access_json TEXT NOT NULL DEFAULT '[]'")
                LogManager.database("MIGRATION 70->71: mcp_clients.access_json added, empty", "INFO")
            }
        }

        /** An automation's access mask (docs/AI.md, « Levels »): a new column, an empty list, every automation reaching everything as before. */
        private val MIGRATION_69_70 = object : ConnectionMigration(69, 70) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE automations ADD COLUMN access_json TEXT NOT NULL DEFAULT '[]'")
                LogManager.database("MIGRATION 69->70: automations.access_json added, empty", "INFO")
            }
        }

        /**
         * Validation by levels (docs/AI.md, « Levels », ValidationAtV69): the app's settings keep
         * one switch, a zone gains its own (on when one of its tools had its config validated), a
         * tool loses validate_config and management, a session's switch becomes three boxes. SQLite
         * before 3.35 cannot drop a column: ai_sessions is rebuilt.
         */
        private val MIGRATION_68_69 = object : ConnectionMigration(68, 69) {
            override fun migrate(database: MigrationDatabase) {
                val category = app.treelune.core.database.entities.AppSettingCategories.VALIDATION_CONFIG
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(category)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 68->69: no validation settings stored, the defaults are written on first read", "INFO")
                    } else {
                        // Settings that cannot be read stay as they are; reading them then fails with the reason
                        try {
                            val settings = app.treelune.core.versioning.ValidationAtV69.appSettings(category, org.json.JSONObject(cursor.getString(0)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 68->69: validation settings left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }

                database.execSQL("ALTER TABLE zones ADD COLUMN validate INTEGER NOT NULL DEFAULT 0")
                val protectedZones = mutableSetOf<String>()
                var rewritten = 0
                database.query("SELECT id, zone_id, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            val config = org.json.JSONObject(cursor.getString(2))
                            if (app.treelune.core.versioning.ValidationAtV69.protectsZone(config)) protectedZones.add(cursor.getString(1))
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf<Any?>(app.treelune.core.versioning.ValidationAtV69.toolConfig(config).toString(), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 68->69: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                protectedZones.forEach { database.execSQL("UPDATE zones SET validate = 1 WHERE id = ?", arrayOf<Any?>(it)) }

                database.execSQL("""
                    CREATE TABLE ai_sessions_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        validate_app INTEGER NOT NULL,
                        validate_zones INTEGER NOT NULL,
                        validate_data INTEGER NOT NULL,
                        phase TEXT NOT NULL,
                        total_roundtrips INTEGER NOT NULL,
                        last_event_time INTEGER NOT NULL,
                        last_user_interaction_time INTEGER NOT NULL,
                        automation_id TEXT,
                        scheduled_execution_time INTEGER,
                        provider_id TEXT NOT NULL,
                        provider_session_id TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        last_activity INTEGER NOT NULL,
                        is_active INTEGER NOT NULL,
                        end_reason TEXT,
                        app_state_snapshot TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO ai_sessions_new
                    SELECT id, name, type, require_validation, require_validation, require_validation, phase,
                           total_roundtrips, last_event_time, last_user_interaction_time, automation_id,
                           scheduled_execution_time, provider_id, provider_session_id, created_at,
                           last_activity, is_active, end_reason, app_state_snapshot
                    FROM ai_sessions
                """)
                // session_messages references ai_sessions and needs nothing: foreign keys are not
                // enforced while a migration runs, and the name stays the same
                database.execSQL("DROP TABLE ai_sessions")
                database.execSQL("ALTER TABLE ai_sessions_new RENAME TO ai_sessions")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_is_active ON ai_sessions(is_active)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_type ON ai_sessions(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_last_activity ON ai_sessions(last_activity)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_automation_id ON ai_sessions(automation_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_phase ON ai_sessions(phase)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_end_reason ON ai_sessions(end_reason)")

                LogManager.database("MIGRATION 68->69: validation by levels, $rewritten tool config(s) rewritten, ${protectedZones.size} zone(s) protected, session switches split", "INFO")
            }
        }

        /** The interface settings gain « One column », off: see UiOneColumnAtV67. */
        private val MIGRATION_66_67 = object : ConnectionMigration(66, 67) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.UI)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 66->67: no interface settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.UiOneColumnAtV67.rewrite(app.treelune.core.database.entities.AppSettingCategories.UI, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), app.treelune.core.database.entities.AppSettingCategories.UI))
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 66->67: interface settings left as they were: ${e.message}", "ERROR", e)
                        return
                    }
                }
                LogManager.database("MIGRATION 66->67: interface settings gain one_column, off", "INFO")
            }
        }

        /** The external access settings gain the access mode: see ExternalAccessModeAtV68. */
        private val MIGRATION_67_68 = object : ConnectionMigration(67, 68) {
            override fun migrate(database: MigrationDatabase) {
                val category = app.treelune.core.database.entities.AppSettingCategories.EXTERNAL_ACCESS
                database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(category)).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 67->68: no external access settings stored, the defaults are written on first read", "INFO")
                        return
                    }
                    // Settings that cannot be read stay as they are; reading them then fails with the reason
                    try {
                        val settings = app.treelune.core.versioning.ExternalAccessModeAtV68.rewrite(category, org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        LogManager.database("MIGRATION 67->68: external access mode set to ${settings.optString(app.treelune.core.config.AppSettings.ACCESS_MODE)}", "INFO")
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 67->68: external access settings left as they were: ${e.message}", "ERROR", e)
                    }
                }
            }
        }

        /**
         * An MCP token names the refresh token its pair was handed out for, until the pair is used
         * (StoredToken.replaces): a new column, empty, every token held replacing nothing.
         */
        private val MIGRATION_65_66 = object : ConnectionMigration(65, 66) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE mcp_tokens ADD COLUMN replaces TEXT")
                LogManager.database("MIGRATION 65->66: mcp_tokens.replaces added", "INFO")
            }
        }

        /** Every questionnaire entry has its status: one with none is filled (QuestionnaireStateAtV65). */
        private val MIGRATION_64_65 = object : ConnectionMigration(64, 65) {
            override fun migrate(database: MigrationDatabase) {
                var given = 0
                database.query("SELECT id, state FROM tool_data WHERE tooltype = ?", arrayOf<Any?>(app.treelune.core.versioning.QuestionnaireStateAtV65.TOOLTYPE)).use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        try {
                            val state = if (cursor.isNull(1)) null else cursor.getString(1)
                            app.treelune.core.versioning.QuestionnaireStateAtV65.state(app.treelune.core.versioning.QuestionnaireStateAtV65.TOOLTYPE, state)?.let {
                                database.execSQL("UPDATE tool_data SET state = ? WHERE id = ?", arrayOf<Any?>(it, id))
                                given++
                            }
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 64->65: state of entry $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 64->65: $given questionnaire entr(ies) without a status now filled", "INFO")
            }
        }

        /** A zone's icon colour (docs/ICONS.md): a new column, empty, every icon staying neutral. */
        private val MIGRATION_63_64 = object : ConnectionMigration(63, 64) {
            override fun migrate(database: MigrationDatabase) {
                // ai_limits gains the threshold of the tools sent always: see AILimitsAtV64.
                // Settings that cannot be read are left as they are; reading them then fails with the reason.
                database.query("SELECT settings FROM app_settings_categories WHERE category = 'ai_limits'").use { cursor ->
                    if (!cursor.moveToFirst()) {
                        LogManager.database("MIGRATION 63->64: no ai_limits stored, the defaults are written on first read", "INFO")
                        return
                    }
                    try {
                        val rewritten = AILimitsAtV64.rewrite(org.json.JSONObject(cursor.getString(0)))
                        database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = 'ai_limits'", arrayOf(rewritten.toString()))
                        LogManager.database("MIGRATION 63->64: ai_limits rewritten to $rewritten", "INFO")
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 63->64: ai_limits left as is (${e.message})", "ERROR")
                    }
                }
            }
        }

        private val MIGRATION_62_63 = object : ConnectionMigration(62, 63) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("ALTER TABLE zones ADD COLUMN icon_color TEXT")
                LogManager.database("MIGRATION 62->63: zones.icon_color added", "INFO")
            }
        }

        /** The former text types left in users' fields become a TEXT with its length: see TextLengthAtV61. */
        private val MIGRATION_60_61 = object : ConnectionMigration(60, 61) {
            override fun migrate(database: MigrationDatabase) {
                var rewritten = 0
                database.query("SELECT id, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = TextLengthAtV61.config(org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf(config.toString(), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 60->61: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 60->61: $rewritten config(s) rewritten", "INFO")
            }
        }

        /** A theme's palette family gives way to a hue shift: see UiHueShiftAtV58. */
        private val MIGRATION_57_58 = object : ConnectionMigration(57, 58) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT category, settings FROM app_settings_categories").use { cursor ->
                    while (cursor.moveToNext()) {
                        val category = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged
                        try {
                            val settings = UiHueShiftAtV58.settings(category, org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 57->58: settings of $category left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 57->58: palette family replaced by a hue shift", "INFO")
            }
        }

        /** The appearance becomes a theme, a palette family and a mode: see UiThemeModeAtV57. */
        private val MIGRATION_56_57 = object : ConnectionMigration(56, 57) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT category, settings FROM app_settings_categories").use { cursor ->
                    while (cursor.moveToNext()) {
                        val category = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged
                        try {
                            val settings = UiThemeModeAtV57.settings(category, org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 56->57: settings of $category left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 56->57: appearance split into theme, palette and mode", "INFO")
            }
        }

        /** The AI's changes to variables get their own validation switch: see VariableValidationAtV49. */
        private val MIGRATION_48_49 = object : ConnectionMigration(48, 49) {
            override fun migrate(database: MigrationDatabase) {
                database.query("SELECT category, settings FROM app_settings_categories").use { cursor ->
                    while (cursor.moveToNext()) {
                        val category = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged
                        try {
                            val settings = VariableValidationAtV49.settings(category, org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 48->49: settings of $category left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 48->49: variables' validation switch added", "INFO")
            }
        }

        /**
         * A chat opened prefilled takes its content as the draft of its composer: the seed a
         * session pointed to goes. SQLite before 3.35 cannot drop a column, so the table is rebuilt.
         */
        private val MIGRATION_47_48 = object : ConnectionMigration(47, 48) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("""
                    CREATE TABLE ai_sessions_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        require_validation INTEGER NOT NULL,
                        phase TEXT NOT NULL,
                        total_roundtrips INTEGER NOT NULL,
                        last_event_time INTEGER NOT NULL,
                        last_user_interaction_time INTEGER NOT NULL,
                        automation_id TEXT,
                        scheduled_execution_time INTEGER,
                        provider_id TEXT NOT NULL,
                        provider_session_id TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        last_activity INTEGER NOT NULL,
                        is_active INTEGER NOT NULL,
                        end_reason TEXT,
                        app_state_snapshot TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO ai_sessions_new
                    SELECT id, name, type, require_validation, phase, total_roundtrips,
                           last_event_time, last_user_interaction_time, automation_id,
                           scheduled_execution_time, provider_id, provider_session_id, created_at,
                           last_activity, is_active, end_reason, app_state_snapshot
                    FROM ai_sessions
                """)
                // session_messages references ai_sessions and needs nothing: foreign keys are not
                // enforced during a migration (see 34 -> 35, rebuilt the same way)
                database.execSQL("DROP TABLE ai_sessions")
                database.execSQL("ALTER TABLE ai_sessions_new RENAME TO ai_sessions")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_is_active ON ai_sessions(is_active)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_type ON ai_sessions(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_last_activity ON ai_sessions(last_activity)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_automation_id ON ai_sessions(automation_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_phase ON ai_sessions(phase)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_end_reason ON ai_sessions(end_reason)")
                LogManager.database("MIGRATION 47->48: seed_id dropped from ai_sessions", "INFO")
            }
        }

        /** The variables of the core, each in a zone and deleted with it, named once in the app. */
        private val MIGRATION_46_47 = object : ConnectionMigration(46, 47) {
            override fun migrate(database: MigrationDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS variables (
                        id TEXT NOT NULL,
                        zone_id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        `group` TEXT,
                        order_index INTEGER NOT NULL,
                        definition_json TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        PRIMARY KEY(id),
                        FOREIGN KEY(zone_id) REFERENCES zones(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                database.execSQL("CREATE INDEX IF NOT EXISTS index_variables_zone_id ON variables(zone_id)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_variables_name ON variables(name)")
                LogManager.database("MIGRATION 46->47: variables table created", "INFO")
            }
        }

        /**
         * A pointer holds a selection of the core, its period apart and its relative dates as
         * objects with their edge: see PointerAtV46. Which field is a date is read from the
         * tool's config, hence the context.
         */
        private fun migration45to46(context: Context) = object : ConnectionMigration(45, 46) {
            override fun migrate(database: MigrationDatabase) {
                val fieldTypes = { toolInstanceId: String ->
                    database.query("SELECT tooltype, config_json FROM tool_instances WHERE id = ?", arrayOf<Any?>(toolInstanceId)).use { cursor ->
                        if (cursor.moveToFirst()) PointerAtV46.fieldTypes(cursor.getString(0), cursor.getString(1), context) else null
                    }
                }
                var rewritten = 0
                database.query("SELECT id, rich_content_json FROM session_messages WHERE rich_content_json LIKE '%POINTER%'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A message or a pointer that cannot be read stays as it was and is logged
                        try {
                            val next = PointerAtV46.richContent(cursor.getString(1), fieldTypes) { e ->
                                LogManager.database("MIGRATION 45->46: a pointer of message $id left as it was: ${e.message}", "ERROR", e)
                            } ?: continue
                            database.execSQL("UPDATE session_messages SET rich_content_json = ? WHERE id = ?", arrayOf<Any?>(next, id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 45->46: message $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 45->46: $rewritten message(s) with their pointers as selections", "INFO")
            }
        }

        private val MIGRATION_44_45 = object : ConnectionMigration(44, 45) {
            override fun migrate(database: MigrationDatabase) {
                // A message stores its segments alone, their texts written when read: see EnrichmentTextAtV45
                var rewritten = 0
                database.query("SELECT id, rich_content_json FROM session_messages WHERE rich_content_json IS NOT NULL").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A message that cannot be read stays as it was and is logged
                        try {
                            val next = EnrichmentTextAtV45.richContent(cursor.getString(1)) ?: continue
                            database.execSQL("UPDATE session_messages SET rich_content_json = ? WHERE id = ?", arrayOf<Any?>(next, id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 44->45: message $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 44->45: $rewritten message(s) without their stored texts", "INFO")
            }
        }

        private val MIGRATION_43_44 = object : ConnectionMigration(43, 44) {
            override fun migrate(database: MigrationDatabase) {
                // A pointer names its target by id and its period as filters: see PointerAtV44
                val format = database.query("SELECT settings FROM app_settings_categories WHERE category = ?", arrayOf<Any?>(app.treelune.core.database.entities.AppSettingCategories.FORMAT)).use { cursor ->
                    if (cursor.moveToFirst()) org.json.JSONObject(cursor.getString(0)) else null
                }
                val calendar = PointerAtV44.Calendar.of(format)
                var rewritten = 0
                database.query("SELECT id, rich_content_json FROM session_messages WHERE rich_content_json LIKE '%POINTER%'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A message or a pointer that cannot be read stays as it was and is logged
                        try {
                            val next = PointerAtV44.richContent(cursor.getString(1), calendar) { e ->
                                LogManager.database("MIGRATION 43->44: a pointer of message $id left as it was: ${e.message}", "ERROR", e)
                            } ?: continue
                            database.execSQL("UPDATE session_messages SET rich_content_json = ? WHERE id = ?", arrayOf<Any?>(next, id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 43->44: message $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 43->44: $rewritten message(s) with their pointers rewritten", "INFO")
            }
        }

        private val MIGRATION_42_43 = object : ConnectionMigration(42, 43) {
            override fun migrate(database: MigrationDatabase) {
                // A numeric tracking tool's units live in "units" alone: see TrackingUnitAtV43
                val units = mutableMapOf<String, String>()
                database.query("SELECT id, config_json FROM tool_instances WHERE tooltype = 'tracking'").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = org.json.JSONObject(cursor.getString(1))
                            TrackingUnitAtV43.valueUnit("tracking", config)?.let { units[id] = it }
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?",
                                arrayOf<Any?>(TrackingUnitAtV43.config("tracking", config).toString(), id))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 42->43: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                var entries = 0
                units.forEach { (toolId, unit) ->
                    database.query("SELECT id, data FROM tool_data WHERE tool_instance_id = ?", arrayOf<Any?>(toolId)).use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getString(0)
                            // An entry that cannot be read stays as it was and is logged
                            try {
                                val data = TrackingUnitAtV43.entryData(org.json.JSONObject(cursor.getString(1)), unit)
                                database.execSQL("UPDATE tool_data SET data = ? WHERE id = ?", arrayOf<Any?>(data.toString(), id))
                                entries++
                            } catch (e: Exception) {
                                LogManager.database("MIGRATION 42->43: entry $id left as it was: ${e.message}", "ERROR", e)
                            }
                        }
                    }
                }
                LogManager.database("MIGRATION 42->43: ${units.size} tracking unit(s) moved to their units, $entries entry(ies) rewritten", "INFO")
            }
        }

        private val MIGRATION_41_42 = object : ConnectionMigration(41, 42) {
            override fun migrate(database: MigrationDatabase) {
                // The format settings say "follow the phone" by an absence: see FormatNullsAtV42
                database.query("SELECT category, settings FROM app_settings_categories").use { cursor ->
                    while (cursor.moveToNext()) {
                        val category = cursor.getString(0)
                        // A row that cannot be read stays as it was and is logged
                        try {
                            val settings = FormatNullsAtV42.settings(category, org.json.JSONObject(cursor.getString(1)))
                            database.execSQL("UPDATE app_settings_categories SET settings = ? WHERE category = ?", arrayOf<Any?>(settings.toString(), category))
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 41->42: settings of $category left as they were: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 41->42: format settings without nulls", "INFO")
            }
        }

        private val MIGRATION_40_41 = object : ConnectionMigration(40, 41) {
            override fun migrate(database: MigrationDatabase) {
                // A scheduled automation stores its explicit catch-up choice, and a limited window
                // in milliseconds: see CatchUpAtV41. No RENAME COLUMN before SQLite 3.25 and
                // minSdk 26 ships 3.19, so the table is recreated with its indices.
                database.execSQL("""
                    CREATE TABLE automations_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        zone_id TEXT NOT NULL,
                        seed_session_id TEXT NOT NULL,
                        schedule_json TEXT,
                        trigger_ids_json TEXT NOT NULL,
                        catch_up TEXT,
                        catch_up_window INTEGER,
                        dismiss_older_instances INTEGER NOT NULL,
                        provider_id TEXT NOT NULL,
                        is_enabled INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        last_execution_id TEXT,
                        execution_history_json TEXT NOT NULL,
                        `group` TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO automations_new (id, name, zone_id, seed_session_id, schedule_json, trigger_ids_json,
                        dismiss_older_instances, provider_id, is_enabled, created_at, updated_at, last_execution_id,
                        execution_history_json, `group`)
                    SELECT id, name, zone_id, seed_session_id, schedule_json, trigger_ids_json,
                        dismiss_older_instances, provider_id, is_enabled, created_at, updated_at, last_execution_id,
                        execution_history_json, `group`
                    FROM automations
                """)
                var converted = 0
                database.query("SELECT id, schedule_json, catch_up_window_minutes FROM automations").use { cursor ->
                    while (cursor.moveToNext()) {
                        val scheduled = !cursor.isNull(1)
                        val minutes = if (cursor.isNull(2)) null else cursor.getLong(2)
                        val (choice, window) = CatchUpAtV41.of(scheduled, minutes)
                        database.execSQL("UPDATE automations_new SET catch_up = ?, catch_up_window = ? WHERE id = ?",
                            arrayOf<Any?>(choice, window, cursor.getString(0)))
                        if (choice != null) converted++
                    }
                }
                database.execSQL("DROP TABLE automations")
                database.execSQL("ALTER TABLE automations_new RENAME TO automations")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_automations_zone_id ON automations(zone_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_automations_is_enabled ON automations(is_enabled)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_automations_seed_session_id ON automations(seed_session_id)")
                LogManager.database("MIGRATION 40->41: $converted scheduled automation(s) given their catch-up choice", "INFO")
            }
        }

        private val MIGRATION_39_40 = object : ConnectionMigration(39, 40) {
            override fun migrate(database: MigrationDatabase) {
                // zones loses color, which nothing wrote nor showed. No DROP COLUMN before SQLite
                // 3.35 and minSdk 26 ships 3.19, so the table is recreated. The new one is created
                // under another name and renamed last: renaming the old one instead would carry
                // the foreign keys of tool_instances and the others over to it.
                database.execSQL("""
                    CREATE TABLE zones_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT,
                        icon_name TEXT,
                        active INTEGER NOT NULL,
                        order_index INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        tool_groups TEXT,
                        `group` TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO zones_new (id, name, description, icon_name, active, order_index, created_at, updated_at, tool_groups, `group`)
                    SELECT id, name, description, icon_name, active, order_index, created_at, updated_at, tool_groups, `group` FROM zones
                """)
                database.execSQL("DROP TABLE zones")
                database.execSQL("ALTER TABLE zones_new RENAME TO zones")

                val count = database.query("SELECT COUNT(*) FROM zones").use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }
                LogManager.database("MIGRATION 39->40: $count zone(s) moved to a table without color", "INFO")
            }
        }

        private val MIGRATION_38_39 = object : ConnectionMigration(38, 39) {
            override fun migrate(database: MigrationDatabase) {
                // Tool configs take the form their declaration describes: see ToolConfigsAtV39
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = ToolConfigsAtV39.config(cursor.getString(1), org.json.JSONObject(cursor.getString(2)))
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf(config.toString(), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 38->39: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 38->39: $rewritten config(s) rewritten", "INFO")
            }
        }

        private val MIGRATION_37_38 = object : ConnectionMigration(37, 38) {
            override fun migrate(database: MigrationDatabase) {
                // Every NUMERIC says its decimals: see NumericDecimalsAtV38. Configs only.
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = NumericDecimalsAtV38.config(cursor.getString(1), org.json.JSONObject(cursor.getString(2)))
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf(config.toString(), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 37->38: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 37->38: $rewritten config(s) rewritten", "INFO")
            }
        }

        private val MIGRATION_36_37 = object : ConnectionMigration(36, 37) {
            override fun migrate(database: MigrationDatabase) {
                // A CHOICE option becomes a group holding its value, label and color: see
                // ChoiceOptionsAtV37. Only configs change; entries keep the option's value.
                var rewritten = 0
                database.query("SELECT id, tooltype, config_json FROM tool_instances").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        // A config that cannot be read stays as it was and is logged
                        try {
                            val config = ChoiceOptionsAtV37.config(cursor.getString(1), org.json.JSONObject(cursor.getString(2)))
                            database.execSQL("UPDATE tool_instances SET config_json = ? WHERE id = ?", arrayOf(config.toString(), id))
                            rewritten++
                        } catch (e: Exception) {
                            LogManager.database("MIGRATION 36->37: config of tool $id left as it was: ${e.message}", "ERROR", e)
                        }
                    }
                }
                LogManager.database("MIGRATION 36->37: $rewritten config(s) rewritten", "INFO")
            }
        }

        private val MIGRATION_34_35 = object : ConnectionMigration(34, 35) {
            override fun migrate(database: MigrationDatabase) {
                // Each AI message keeps the model and prices of its call. Messages from before
                // have none: their prices stay unknown rather than today's applied after the fact.
                database.execSQL("ALTER TABLE session_messages ADD COLUMN model_id TEXT")
                database.execSQL("ALTER TABLE session_messages ADD COLUMN input_price REAL")
                database.execSQL("ALTER TABLE session_messages ADD COLUMN cache_write_price REAL")
                database.execSQL("ALTER TABLE session_messages ADD COLUMN cache_read_price REAL")
                database.execSQL("ALTER TABLE session_messages ADD COLUMN output_price REAL")
                // Marks a call cut or lost after its request went out
                database.execSQL("ALTER TABLE session_messages ADD COLUMN usage_unknown INTEGER NOT NULL DEFAULT 0")

                // A session's tokens and cost are summed from its messages when read: the stored
                // totals go. SQLite before 3.35 cannot drop a column, so the table is rebuilt.
                database.execSQL("""
                    CREATE TABLE ai_sessions_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        require_validation INTEGER NOT NULL,
                        phase TEXT NOT NULL,
                        total_roundtrips INTEGER NOT NULL,
                        last_event_time INTEGER NOT NULL,
                        last_user_interaction_time INTEGER NOT NULL,
                        automation_id TEXT,
                        seed_id TEXT,
                        scheduled_execution_time INTEGER,
                        provider_id TEXT NOT NULL,
                        provider_session_id TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        last_activity INTEGER NOT NULL,
                        is_active INTEGER NOT NULL,
                        end_reason TEXT,
                        app_state_snapshot TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO ai_sessions_new
                    SELECT id, name, type, require_validation, phase, total_roundtrips,
                           last_event_time, last_user_interaction_time, automation_id, seed_id,
                           scheduled_execution_time, provider_id, provider_session_id, created_at,
                           last_activity, is_active, end_reason, app_state_snapshot
                    FROM ai_sessions
                """)
                // session_messages references ai_sessions and needs nothing: foreign keys are not
                // enforced during a migration (see 30 -> 31, rebuilt the same way)
                database.execSQL("DROP TABLE ai_sessions")
                database.execSQL("ALTER TABLE ai_sessions_new RENAME TO ai_sessions")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_is_active ON ai_sessions(is_active)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_type ON ai_sessions(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_last_activity ON ai_sessions(last_activity)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_automation_id ON ai_sessions(automation_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_phase ON ai_sessions(phase)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_end_reason ON ai_sessions(end_reason)")

                LogManager.database("MIGRATION 34->35: prices and usage mark on session_messages, stored totals dropped from ai_sessions", "INFO")
            }
        }

        private val MIGRATION_33_34 = object : ConnectionMigration(33, 34) {
            override fun migrate(database: MigrationDatabase) {
                // ai_limits gains the two data size thresholds: see AILimitsAtV34. Settings that
                // cannot be read are left as they are; reading them then fails with the reason.
                val cursor = database.query(
                    "SELECT settings FROM app_settings_categories WHERE category = 'ai_limits'"
                )
                if (cursor.moveToFirst()) {
                    try {
                        val rewritten = AILimitsAtV34.rewrite(org.json.JSONObject(cursor.getString(0)))
                        database.execSQL(
                            "UPDATE app_settings_categories SET settings = ? WHERE category = 'ai_limits'",
                            arrayOf(rewritten.toString())
                        )
                        LogManager.database("MIGRATION 33->34: ai_limits rewritten to $rewritten", "INFO")
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 33->34: ai_limits left as is (${e.message})", "ERROR")
                    }
                } else {
                    LogManager.database("MIGRATION 33->34: no ai_limits stored, the defaults are written on first read", "INFO")
                }
                cursor.close()
            }
        }

        private val MIGRATION_32_33 = object : ConnectionMigration(32, 33) {
            override fun migrate(database: MigrationDatabase) {
                // format, validation_config and main_screen get the required keys they lack and
                // lose the ones nothing declares: see SettingsAtV33. A row that cannot be read is
                // left as it is; reading it then fails with the reason, instead of the migration
                // replacing it.
                val rows = mutableListOf<Pair<String, String>>()
                val cursor = database.query("SELECT category, settings FROM app_settings_categories")
                while (cursor.moveToNext()) rows += cursor.getString(0) to cursor.getString(1)
                cursor.close()

                for ((category, settings) in rows) {
                    try {
                        val rewritten = SettingsAtV33.rewrite(category, org.json.JSONObject(settings)) ?: continue
                        database.execSQL(
                            "UPDATE app_settings_categories SET settings = ? WHERE category = ?",
                            arrayOf(rewritten.toString(), category)
                        )
                        LogManager.database("MIGRATION 32->33: $category rewritten to $rewritten", "INFO")
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 32->33: $category left as is (${e.message})", "ERROR")
                    }
                }
            }
        }

        private val MIGRATION_31_32 = object : ConnectionMigration(31, 32) {
            override fun migrate(database: MigrationDatabase) {
                // ai_limits keeps the two roundtrip limits alone, the CHAT one set to 10: see
                // AILimitsAtV32. Settings that cannot be read are left as they are; reading
                // them at startup then fails with the reason, instead of the migration
                // replacing them.
                val cursor = database.query(
                    "SELECT settings FROM app_settings_categories WHERE category = 'ai_limits'"
                )
                if (cursor.moveToFirst()) {
                    try {
                        val rewritten = AILimitsAtV32.rewrite(org.json.JSONObject(cursor.getString(0)))
                        database.execSQL(
                            "UPDATE app_settings_categories SET settings = ? WHERE category = 'ai_limits'",
                            arrayOf(rewritten.toString())
                        )
                        LogManager.database("MIGRATION 31->32: ai_limits rewritten to $rewritten", "INFO")
                    } catch (e: Exception) {
                        LogManager.database("MIGRATION 31->32: ai_limits left as is (${e.message})", "ERROR")
                    }
                } else {
                    LogManager.database("MIGRATION 31->32: no ai_limits stored, the defaults are written on first read", "INFO")
                }
                cursor.close()
            }
        }

        private val MIGRATION_30_31 = object : ConnectionMigration(30, 31) {
            override fun migrate(database: MigrationDatabase) {
                // waiting_context_json goes: the waiting context derives from the last AI message
                // and is rebuilt on entering a waiting phase, and nothing ever read the column.
                // SQLite before 3.35 cannot drop a column and minSdk 26 ships 3.19, so the table is
                // recreated with its indices, its definition as Room generates it. session_messages
                // references ai_sessions by name and needs nothing: foreign keys are not enforced
                // during a migration -- the messages kept since 2025 went through 25 -> 26, which
                // dropped this table the same way.
                database.execSQL("""
                    CREATE TABLE ai_sessions_new (
                        id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        require_validation INTEGER NOT NULL,
                        phase TEXT NOT NULL,
                        total_roundtrips INTEGER NOT NULL,
                        last_event_time INTEGER NOT NULL,
                        last_user_interaction_time INTEGER NOT NULL,
                        automation_id TEXT,
                        seed_id TEXT,
                        scheduled_execution_time INTEGER,
                        provider_id TEXT NOT NULL,
                        provider_session_id TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        last_activity INTEGER NOT NULL,
                        is_active INTEGER NOT NULL,
                        end_reason TEXT,
                        tokens_json TEXT,
                        cost_json TEXT,
                        app_state_snapshot TEXT,
                        PRIMARY KEY(id)
                    )
                """)
                database.execSQL("""
                    INSERT INTO ai_sessions_new
                    SELECT id, name, type, require_validation, phase, total_roundtrips,
                           last_event_time, last_user_interaction_time, automation_id, seed_id,
                           scheduled_execution_time, provider_id, provider_session_id, created_at,
                           last_activity, is_active, end_reason, tokens_json, cost_json,
                           app_state_snapshot
                    FROM ai_sessions
                """)
                database.execSQL("DROP TABLE ai_sessions")
                database.execSQL("ALTER TABLE ai_sessions_new RENAME TO ai_sessions")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_is_active ON ai_sessions(is_active)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_type ON ai_sessions(type)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_last_activity ON ai_sessions(last_activity)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_automation_id ON ai_sessions(automation_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_phase ON ai_sessions(phase)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_ai_sessions_end_reason ON ai_sessions(end_reason)")

                LogManager.database("MIGRATION 30->31: waiting_context_json dropped from ai_sessions", "INFO")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "treelune_database"
                )
                .addMigrations(
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                    MIGRATION_18_19,
                    MIGRATION_19_20,
                    MIGRATION_20_21,
                    MIGRATION_21_22,
                    MIGRATION_22_23,
                    MIGRATION_23_24,
                    MIGRATION_24_25,
                    MIGRATION_25_26,
                    MIGRATION_26_27,
                    MIGRATION_27_28,
                    MIGRATION_28_29,
                    MIGRATION_29_30,
                    MIGRATION_30_31,
                    MIGRATION_31_32,
                    MIGRATION_32_33,
                    MIGRATION_33_34,
                    MIGRATION_34_35,
                    MIGRATION_35_36,
                    MIGRATION_36_37,
                    MIGRATION_37_38,
                    MIGRATION_38_39,
                    MIGRATION_39_40,
                    MIGRATION_40_41,
                    MIGRATION_41_42,
                    MIGRATION_42_43,
                    MIGRATION_43_44,
                    MIGRATION_44_45,
                    migration45to46(context),
                    MIGRATION_46_47,
                    MIGRATION_47_48,
                    MIGRATION_48_49,
                    MIGRATION_49_50,
                    MIGRATION_50_51,
                    MIGRATION_51_52,
                    MIGRATION_52_53,
                    MIGRATION_53_54,
                    MIGRATION_54_55,
                    MIGRATION_55_56,
                    MIGRATION_56_57,
                    MIGRATION_57_58,
                    MIGRATION_58_59,
                    MIGRATION_59_60,
                    MIGRATION_60_61,
                    MIGRATION_61_62,
                    MIGRATION_62_63,
                    MIGRATION_63_64,
                    MIGRATION_64_65,
                    MIGRATION_65_66,
                    MIGRATION_66_67,
                    MIGRATION_67_68,
                    MIGRATION_68_69,
                    MIGRATION_69_70,
                    MIGRATION_70_71,
                    MIGRATION_71_72,
                    MIGRATION_72_73,
                    MIGRATION_73_74,
                    MIGRATION_74_75,
                    MIGRATION_75_76,
                    MIGRATION_76_77,
                    MIGRATION_77_78,
                    MIGRATION_78_79,
                    MIGRATION_79_80,
                    MIGRATION_80_81,
                    MIGRATION_81_82,
                    MIGRATION_82_83,
                    MIGRATION_83_84,
                    MIGRATION_84_85,
                    MIGRATION_85_86,
                    MIGRATION_86_87,
                    MIGRATION_87_88,
                    MIGRATION_88_89,
                    MIGRATION_89_90,
                    MIGRATION_90_91,
                    migration91to92(context),
                    MIGRATION_92_93,
                    MIGRATION_93_94,
                    MIGRATION_94_95,
                    MIGRATION_95_96,
                    MIGRATION_96_97,
                    MIGRATION_97_98,
                    MIGRATION_98_99,
                    MIGRATION_99_100,
                    MIGRATION_100_101,
                    MIGRATION_101_102,
                    MIGRATION_102_103,
                    MIGRATION_103_104,
                    MIGRATION_104_105,
                    MIGRATION_105_106,
                    MIGRATION_106_107,
                    MIGRATION_107_108,
                    MIGRATION_108_109,
                    MIGRATION_109_110,
                    MIGRATION_110_111,
                    MIGRATION_111_112,
                    MIGRATION_112_113,
                    MIGRATION_113_114,
                    MIGRATION_114_115,
                    MIGRATION_115_116,
                    MIGRATION_116_117,
                    MIGRATION_117_118,
                    MIGRATION_118_119,
                    MIGRATION_119_120,
                    MIGRATION_120_121,
                    MIGRATION_121_122,
                    MIGRATION_122_123,
                    MIGRATION_123_124,
                    MIGRATION_124_125,
                    MIGRATION_125_126,
                    MIGRATION_126_127,
                    MIGRATION_127_128,
                    MIGRATION_128_129,
                    MIGRATION_129_130,
                    MIGRATION_130_131,
                    MIGRATION_131_132,
                    MIGRATION_132_133,
                    MIGRATION_133_134,
                    MIGRATION_134_135,
                    MIGRATION_135_136,
                    MIGRATION_136_137,
                    MIGRATION_137_138,
                    MIGRATION_138_139,
                    MIGRATION_139_140,
                    MIGRATION_140_141,
                    MIGRATION_141_142,
                    MIGRATION_142_143,
                    MIGRATION_143_144,
                    MIGRATION_144_145
                    // Add future migrations here (minimum supported version: 9)
                )
                // The app's own SQLite, the same on every phone: a phone's own may lack what the
                // app's SQL uses — an Android 10 phone had no json_extract
                .setDriver(BundledSQLiteDriver())
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onOpen(connection: SQLiteConnection) {
                        LogManager.database("AppDatabase opened successfully - version $VERSION")
                        // Post-migration: Fix null format settings (migration 19->20 data fix)
                        fixNullFormatSettings(context, MigrationDatabase(connection))
                    }
                })
                .build()

                INSTANCE = instance
                instance
            }
        }

        /**
         * Post-migration data fix for version 19->20
         * Fills null use_24_hour_format and date_format_pattern with system-detected values
         */
        private fun fixNullFormatSettings(context: Context, database: MigrationDatabase) {
            try {
                val cursor = database.query(
                    "SELECT settings FROM app_settings_categories WHERE category = 'format'"
                )

                if (cursor.moveToFirst()) {
                    val settingsJson = cursor.getString(0)
                    val settings = org.json.JSONObject(settingsJson)
                    var needsUpdate = false

                    // Check and fix use_24_hour_format
                    if (!settings.has("use_24_hour_format") || settings.isNull("use_24_hour_format")) {
                        val systemValue = app.treelune.core.config.FormatDefaults.getSystemDefault24HourFormat(context)
                        settings.put("use_24_hour_format", systemValue)
                        needsUpdate = true
                        LogManager.database("POST-MIGRATION 19->20: Filled use_24_hour_format with system value: $systemValue", "INFO")
                    }

                    // Check and fix date_format_pattern
                    if (!settings.has("date_format_pattern") || settings.isNull("date_format_pattern")) {
                        val systemValue = app.treelune.core.config.FormatDefaults.getSystemDefaultDatePattern(context)
                        settings.put("date_format_pattern", systemValue)
                        needsUpdate = true
                        LogManager.database("POST-MIGRATION 19->20: Filled date_format_pattern with system value: $systemValue", "INFO")
                    }

                    // Update database if needed
                    if (needsUpdate) {
                        database.execSQL(
                            "UPDATE app_settings_categories SET settings = ? WHERE category = 'format'",
                            arrayOf(settings.toString())
                        )
                        LogManager.database("POST-MIGRATION 19->20: Updated format settings in database", "INFO")
                    }
                }
                cursor.close()
            } catch (e: Exception) {
                LogManager.database("POST-MIGRATION 19->20: Failed to fix null format settings: ${e.message}", "ERROR", e)
                // Don't throw - app can continue with null values (will show loading placeholders)
            }
        }
    }
}