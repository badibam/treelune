package app.treelune.core.services

import app.treelune.core.ai.prompts.DesignGuide
import app.treelune.core.database.transaction
import android.content.Context
import app.treelune.core.config.DateTimeConfig
import app.treelune.core.grid.Groups
import app.treelune.core.ai.domain.AILimitsConfig
import app.treelune.core.config.ValidationConfig
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.AppSettingsCategory
import app.treelune.core.database.entities.AppSettingCategories
import app.treelune.core.config.AppSettingsDefaults
import app.treelune.core.config.AppSettings
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.JsonUtils
import app.treelune.core.validation.SchemaValidator
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.utils.LogManager
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.strings.Strings
import org.json.JSONObject
import app.treelune.core.secrets.SecretBox
import app.treelune.core.secrets.SecretSettings
import org.json.JSONArray

/**
 * Centralized service for application configuration management
 * Provides typed access to parameters stored by category in database
 */
class AppConfigService(private val context: Context) : ExecutableService {

    private val database = AppDatabase.getDatabase(context)
    private val settingsDao = database.appSettingsCategoryDao()
    private val writes = app.treelune.core.history.Writes(context)
    private val s = Strings.`for`(context = context)

    // ===== Reading =====

    suspend fun getWeekStartDay(): String = getFormatSettings().getString("week_start_day")

    suspend fun getDayStartHour(): Int = getFormatSettings().getInt("day_start_hour")

    /** The locale the app formats with, or null to follow the phone. */
    suspend fun getLocaleOverride(): String? =
        AppSettings.read(AppSettingCategories.FORMAT, getFormatSettings(), context).string("locale_override")

    /** Relative label limits for period display, required by the format declaration. */
    suspend fun getRelativeLabelLimits(): JSONObject = getFormatSettings().getJSONObject("relative_label_limits")

    suspend fun getZoneGroups(): List<String> {
        val groupsJson = readSettings(AppSettingCategories.MAIN_SCREEN).getJSONArray("zone_groups")
        return (0 until groupsJson.length()).map { groupsJson.getString(it) }
    }

    private suspend fun getFormatSettings(): JSONObject = readSettings(AppSettingCategories.FORMAT)

    /**
     * Comprehensive date/time configuration, read through the format declaration: an absent
     * override follows the phone.
     *
     * Note: week_start_day is stored lowercase in DB but returned uppercase for DayOfWeek compatibility.
     */
    suspend fun getDateTimeConfig(): DateTimeConfig {
        val settings = AppSettings.read(AppSettingCategories.FORMAT, getFormatSettings(), context)
        return DateTimeConfig(
            timezoneOverride = settings.string("timezone_override"),
            localeOverride = settings.string("locale_override"),
            use24HourFormat = settings.value("use_24_hour_format") as Boolean?,
            dateFormatPattern = settings.string("date_format_pattern"),
            timeSeparator = settings.string("time_separator")!!,
            dayStartHour = settings.number("day_start_hour")!!.toInt(),
            weekStartDay = settings.string("week_start_day")!!.uppercase()
        )
    }

    suspend fun getAILimits(): AILimitsConfig =
        AILimitsConfig.fromSettingsJson(readSettings(AppSettingCategories.AI_LIMITS))

    /** Whether the theme's interface sounds play. */
    suspend fun getUISounds(): Boolean =
        readSettings(AppSettingCategories.UI).getBoolean(app.treelune.core.config.AppSettings.UI_SOUNDS)

    /** The interface's look: its theme, palette family, mode and size step. */
    suspend fun getUIAppearance(): app.treelune.core.themes.Appearance =
        app.treelune.core.themes.Appearance.from(readSettings(AppSettingCategories.UI))
            ?: error("The interface settings lack part of the appearance")

    /**
     * Get structured validation configuration
     * Hierarchy: app > tool > session > AI request (OR logic)
     */
    suspend fun getValidationConfig(): ValidationConfig =
        ValidationConfig.fromSettingsJson(readSettings(AppSettingCategories.VALIDATION_CONFIG))

    // ===== Writing =====

    /**
     * Replace the settings of [category] with [settings], once they are checked against the
     * schema generated from the category's declaration (AppSettings). The cached settings are
     * read again, so what is stored is what the app uses.
     *
     * The home screen's groups are held by the zones: a group renamed in [renames] (former name →
     * new name) is renamed in the zones that hold it, a group removed while a zone holds it is
     * refused (Groups).
     *
     * @return The error to hand back, or null once stored
     */
    suspend fun setSettings(category: String, sent: JSONObject, renames: Map<String, String> = emptyMap()): String? {
        if (category !in AppSettings.CATEGORIES) return s.shared("service_error_unknown_category").format(category)
        // Written whole: a key set to null is a setting not given, taken out
        val settings = app.treelune.core.utils.JsonNulls.withoutNullKeys(sent)
        val validation = SchemaValidator.validate(AppSettings.schema(category, context), JsonUtils.toMap(settings), context)
        if (!validation.isValid) return validation.errorMessage ?: s.shared("message_validation_error_simple")
        if (category == AppSettingCategories.AI_LIMITS) {
            app.treelune.core.events.EventPoints.refusalCarryingNothing(settings.opt(app.treelune.core.ai.domain.AILimitsConfig.KEY_BUDGET_EVENT), context, s)?.let { return it }
        }

        val previous = readSettings(category) // a category never written gets its row first
        fun groups(json: JSONObject) = json.optJSONArray("zone_groups")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val change = Groups.Change(groups(previous), groups(settings), renames)
        if (category != AppSettingCategories.MAIN_SCREEN && renames.isNotEmpty()) return s.shared("service_error_group_renames")
        if (category == AppSettingCategories.MAIN_SCREEN) {
            Groups.changeRefusal(change, database.zoneDao().getAllZones().map { it.name to it.group }, s)?.let { return it }
        }

        // A zone whose group is renamed takes the new name; one whose group the home screen gains
        // or loses changes section, and so grid: the settings, the names and the places they
        // change are one write
        val regrouped = database.transaction {
            val moved = if (category != AppSettingCategories.MAIN_SCREEN) emptyList() else {
                val zones = database.zoneDao().getAllZones().map { zone ->
                    val group = change.held(zone.group)
                    if (group == zone.group) zone else zone.copy(group = group).also { writes.updateZone(it) }
                }
                if (change.beforeRenamed == change.after) emptyList()
                else app.treelune.core.grid.ZonePositions.regroup(zones, change.beforeRenamed, change.after)
            }
            moved.forEach { writes.moveZone(it.id, it.grid_x, it.grid_y) }
            // Its secrets sealed: the database never holds one in clear
            val sealed = SecretSettings.seal(SecretSettings.names(AppSettings.nodes(category, context)), settings, SecretBox.of())
            writes.updateSettings(category, sealed.toString())
            moved
        }
        AppConfigManager.refresh(context)
        DataChangeNotifier.notifyAppConfigChanged()
        if (regrouped.isNotEmpty() || renames.isNotEmpty()) DataChangeNotifier.notifyZonesChanged()
        LogManager.service("Updated settings of category $category")
        return null
    }

    /**
     * A settings category as stored. A category with no row yet gets its defaults written
     * (AppSettingsDefaults), which is what a first launch looks like. A stored row that is
     * not readable JSON throws: replacing it with the defaults would overwrite what the
     * database holds, and the failure would go unseen.
     */
    private suspend fun readSettings(category: String): JSONObject {
        val stored = settingsDao.getSettingsJsonForCategory(category)
        if (stored != null) return JSONObject(stored)

        LogManager.service("No $category settings found, writing the defaults", "INFO")
        val defaults = AppSettingsDefaults.forCategory(category, context)
        writes.writeDefaults(AppSettingsCategory(category = category, settings = defaults))
        return JSONObject(defaults)
    }

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        return when (operation) {
            "get" -> {
                val category = params.optString("category")
                if (category !in AppSettings.CATEGORIES) {
                    LogManager.service("Unknown category: $category", "WARN")
                    return OperationResult.error(s.shared("service_error_unknown_category").format(category))
                }
                closedRefusal(category)?.let { return OperationResult.error(it) }
                // Its secrets opened; one that does not open on this phone is named, for the caller to say so
                val opened = SecretSettings.open(SecretSettings.names(AppSettings.nodes(category, context)), readSettings(category), SecretBox.of())
                OperationResult.success(mapOf("settings" to JsonUtils.toMap(opened.settings), SecretSettings.UNREADABLE to opened.unreadable))
            }
            "set" -> {
                val category = params.optString("category")
                val settings = params.optJSONObject("settings")
                    ?: return OperationResult.error(s.shared("ai_error_param_config_required"))
                closedRefusal(category)?.let { return OperationResult.error(it) }
                setSettings(category, settings, Groups.renames(params, "zone_groups"))?.let { return OperationResult.error(it) }
                OperationResult.success(mapOf("category" to category))
            }
            // What the AI reads before it builds an organisation (DESIGN_GUIDE): the guide's basics, or one of its chapters
            "design_guide" -> {
                val chapter = params.optString("chapter").takeIf { params.has("chapter") }
                val key = DesignGuide.textKey(chapter)
                    ?: return OperationResult.error(s.shared("service_error_design_guide_chapter").format(chapter, DesignGuide.CHAPTERS.joinToString(", ")))
                OperationResult.success(mapOf("guide" to s.shared(key)))
            }
            "get_current_datetime" -> {
                // Milliseconds, as everything inside speaks: CommandExecutor turns the timestamp
                // into the ISO 8601 the model reads, in the app's timezone
                val currentTimestamp = System.currentTimeMillis()
                OperationResult.success(mapOf("timestamp" to currentTimestamp))
            }
            else -> {
                LogManager.service("Unknown operation: $operation", "WARN")
                OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
        }
    }

    /**
     * Why [category] is closed to the caller, null when it is open: a person and the app, its
     * scheduled tasks included (the automatic backup reads the data settings), reach every
     * category; the AI and an AI outside the app those of AppSettings.OPEN_TO_AI alone. A read the
     * app makes itself within an operation the AI asked (an export finding its folder) is the app's.
     */
    private suspend fun closedRefusal(category: String): String? =
        if (category in AppSettings.OPEN_TO_AI || app.treelune.core.coordinator.calledByTheApp()
            || app.treelune.core.coordinator.currentOrigin() !in BY_AN_AI) null
        else s.shared("service_error_category_closed").format(category, AppSettings.OPEN_TO_AI.joinToString(", "))

    /** The origins a category closed to the AI refuses. */
    private val BY_AN_AI = setOf(app.treelune.core.coordinator.Source.AI, app.treelune.core.coordinator.Source.EXTERNAL)

    /**
     * Verbalize AppConfig operation
     * Format: substantive form (e.g., "Modification de la configuration de l'application")
     * Usage: (a) UI validation display, (b) SystemMessage feedback
     */
    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "get" -> {
                // get is a read operation, not typically verbalized for validation
                s.shared("action_verbalize_unknown")
            }
            // A write names the settings it changes
            else -> s.shared("action_verbalize_update_app_config").format(AppSettings.title(params.optString("category"), context))
        }
    }

}