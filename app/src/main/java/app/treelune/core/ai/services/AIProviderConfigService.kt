package app.treelune.core.ai.services

import app.treelune.core.utils.JsonUtils
import android.content.Context
import app.treelune.core.ai.database.AIProviderConfigEntity
import app.treelune.core.ai.providers.AIProviderKind
import app.treelune.core.ai.providers.AIProviderKinds
import app.treelune.core.ai.providers.AIProviderSettings
import app.treelune.core.ai.providers.GitHubRecipeProvider
import app.treelune.core.apis.ApiCall
import app.treelune.core.github.GitHubRepo
import app.treelune.core.github.RecipeSecret
import app.treelune.core.secrets.SecretBox
import app.treelune.core.secrets.SecretSettings
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.validation.FieldLimits
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.LogManager
import app.treelune.core.validation.SchemaValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The AI providers the user created (docs/AI.md, « Provider abstraction »): each of a kind
 * (AIProviderKinds), a name unique among them, and its config, checked against the schema its
 * kind declares, its secrets sealed. At most one is the default, the first choice on screen,
 * which a new conversation and a routine that names none take: the first one created becomes it.
 * At most one is the fallback choice (ProviderFallback), none at first.
 *
 * Operations:
 * - ai_provider_config.kinds: the kinds a provider can be created of
 * - .list: the providers, each with its kind, name, model, whether it is the default, whether the fallback
 * - .get (provider_id): one, its config with its secrets opened
 * - .create (kind, name, config), .update (provider_id, name, config)
 * - .delete (provider_id, new_default_id when it is the default and others remain): the routines left without it turned off
 * - .move_routines (provider_id, routine_ids, to: another provider, or null for the settings' choice):
 *   the routines named that call it, as first choice or as fallback, moved to [to], each keeping its
 *   role; all or none, one step of the history, undone at once
 * - .missing_secrets: for each provider answered by a recipe of the GitHub repository, the secrets
 *   its recipe asks for and the repository lacks (`providers`, by id), with the page where they
 *   are set (`secrets_page`); or why GitHub cannot be read (`unread`). Asked apart: it goes over the network
 * - .set_default (provider_id), .set_fallback (provider_id, or none), .get_default
 */
class AIProviderConfigService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val kinds = AIProviderKinds(context)
    private val dao get() = AppDatabase.getDatabase(context).aiDao()

    override suspend fun execute(
        operation: String,
        params: JSONObject,
        token: CancellationToken
    ): OperationResult {
        LogManager.aiService("AIProviderConfigService.execute() called: $operation")

        return withContext(Dispatchers.IO) {
            try {
                when (operation) {
                    "kinds" -> listKinds()
                    "list" -> listProviders()
                    "get" -> getProvider(params)
                    "missing_secrets" -> missingSecrets()
                    "create" -> createProvider(params)
                    "update" -> updateProvider(params)
                    "delete" -> deleteProvider(params)
                    "move_routines" -> moveRoutines(params)
                    "set_default" -> setDefault(params)
                    "set_fallback" -> setFallback(params)
                    "get_default" -> getDefault()
                    else -> {
                        LogManager.aiService("Unknown operation: $operation", "ERROR")
                        OperationResult.error("Unknown operation: $operation")
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.aiService("AIProviderConfigService error: ${e.message}", "ERROR", e)
                OperationResult.error(s.shared("ai_error_provider_config").format(e.message ?: ""))
            }
        }
    }

    // ========================================================================================
    // Reading
    // ========================================================================================

    private fun listKinds(): OperationResult = OperationResult.success(mapOf(
        "kinds" to kinds.all().map { mapOf("kind" to it.kind, "name" to it.kindName(context), "description" to it.kindDescription(context)) }
    ))

    private suspend fun listProviders(): OperationResult = OperationResult.success(mapOf(
        "providers" to dao.getAllProviderConfigs().map { summary(it) }
    ))

    /** A provider as a list shows it: its model read from its config, its kind named. */
    private fun summary(entity: AIProviderConfigEntity): Map<String, Any?> = mapOf(
        "id" to entity.id,
        "kind" to entity.kind,
        "kind_name" to kinds.of(entity.kind)?.kindName(context),
        "name" to entity.name,
        "model" to JSONObject(entity.configJson).optString("model").ifEmpty { null },
        "is_default" to entity.isDefault,
        "is_fallback" to entity.isFallback
    )

    private suspend fun getProvider(params: JSONObject): OperationResult {
        val entity = stored(params) ?: return notFound(params)
        val kind = kinds.of(entity.kind) ?: return unknownKind(entity.kind)
        // Its secrets opened; one that does not open on this phone is named, for the caller to say so
        val opened = SecretSettings.open(SecretSettings.names(kind.getConfigSettings(context)), JSONObject(entity.configJson), SecretBox.of())
        // A model not chosen yet is absent, as a result holds no null at its top
        val found = summary(entity) + mapOf(
            "config" to JsonUtils.toMap(opened.settings),
            // The routines that would lose it, which its deletion's confirmation names
            "used_by_routines" to routinesStoppedBy(entity.id).map { it.name },
            // The routines that name it, each with its roles, which its page moves to another
            "calling_routines" to callingRoutines(entity.id).map { routine ->
                mapOf("id" to routine.id, "name" to routine.name,
                    FIRST_CHOICE to (routine.providerId == entity.id), FALLBACK to (routine.fallbackProviderId == entity.id))
            },
            SecretSettings.UNREADABLE to opened.unreadable,
            "created_at" to entity.createdAt,
            "updated_at" to entity.updatedAt
        )
        return OperationResult.success(buildMap { found.forEach { (key, value) -> if (value != null) put(key, value) } })
    }

    private suspend fun missingSecrets(): OperationResult {
        val recipes = dao.getAllProviderConfigs().filter { it.kind == GitHubRecipeProvider.KIND }
            .associate { it.id to JSONObject(it.configJson).optString("model") }.filterValues { it.isNotEmpty() }
        if (recipes.isEmpty()) return OperationResult.success(mapOf("providers" to emptyMap<String, Any>()))
        return try {
            val repo = GitHubRepo.of(context)
            val held = repo.secretNames()
            val asked = recipes.values.distinct().associateWith { recipe ->
                // A recipe the repository lacks, or that does not read, asks for nothing here: its call says so
                repo.file("recipes/$recipe/recipe.json")?.first?.let { text ->
                    try { RecipeSecret.of(JSONObject(text)) } catch (e: org.json.JSONException) { null }
                }.orEmpty()
            }
            OperationResult.success(mapOf(
                "providers" to recipes.mapValues { (_, recipe) -> asked.getValue(recipe).filter { it.name !in held }.map { it.toMap() } },
                "secrets_page" to repo.secretsPage
            ))
        } catch (e: ApiCall.Failure) {
            OperationResult.success(mapOf("providers" to emptyMap<String, Any>(), "unread" to s.shared(e.key).format(*e.args)))
        }
    }

    private suspend fun getDefault(): OperationResult {
        val entity = dao.getDefaultProviderConfig() ?: return OperationResult.success(mapOf("has_default" to false))
        return OperationResult.success(mapOf("has_default" to true, "provider_id" to entity.id, "name" to entity.name))
    }

    // ========================================================================================
    // Writing
    // ========================================================================================

    private suspend fun createProvider(params: JSONObject): OperationResult {
        val kindName = params.optString("kind").ifEmpty { return OperationResult.error(s.shared("ai_error_param_kind_required")) }
        val kind = kinds.of(kindName) ?: return unknownKind(kindName)
        val name = nameRefusal(params, null).let { (name, refusal) -> refusal?.let { return OperationResult.error(it) }; name!! }
        val config = checkedConfig(kind, params).let { (config, refusal) -> refusal?.let { return OperationResult.error(it) }; config!! }

        val now = System.currentTimeMillis()
        val id = java.util.UUID.randomUUID().toString()
        // The first provider is the default: a conversation then has one to take
        val isDefault = dao.getDefaultProviderConfig() == null
        dao.insertProviderConfig(AIProviderConfigEntity(id, kind.kind, name, config, isDefault, false, now, now))
        LogManager.aiService("Provider $id created: ${kind.kind}, \"$name\"${if (isDefault) ", the default" else ""}", "INFO")
        return OperationResult.success(mapOf("provider_id" to id, "is_default" to isDefault))
    }

    private suspend fun updateProvider(params: JSONObject): OperationResult {
        val entity = stored(params) ?: return notFound(params)
        val kind = kinds.of(entity.kind) ?: return unknownKind(entity.kind)
        val name = nameRefusal(params, entity.id).let { (name, refusal) -> refusal?.let { return OperationResult.error(it) }; name!! }
        val config = checkedConfig(kind, params).let { (config, refusal) -> refusal?.let { return OperationResult.error(it) }; config!! }
        val now = System.currentTimeMillis()
        dao.updateProviderConfig(entity.copy(name = name, configJson = config, updatedAt = now))
        LogManager.aiService("Provider ${entity.id} updated", "INFO")
        return OperationResult.success(mapOf("provider_id" to entity.id, "updated_at" to now))
    }

    /**
     * Deleted, the routines that call it are put back on the settings' first choice and turned off
     * (`routines_stopped`, their names), theirs to turn on again — never run on another provider
     * meanwhile, which would spend on a model nobody chose for them; the last one deleted, so are
     * those on the settings' choice. A routine that has it for fallback only loses it. The default
     * deleted while others remain needs the one that becomes it (new_default_id); the last one
     * deleted leaves none. Deleted, the fallback choice leaves none.
     */
    private suspend fun deleteProvider(params: JSONObject): OperationResult {
        val entity = stored(params) ?: return notFound(params)
        val others = dao.getAllProviderConfigs().filter { it.id != entity.id }
        val newDefault = params.optString("new_default_id").ifEmpty { null }
        if (entity.isDefault && others.isNotEmpty()) {
            newDefault ?: return OperationResult.error(s.shared("ai_error_provider_new_default_required").format(entity.name))
            if (others.none { it.id == newDefault }) return OperationResult.error(s.shared("ai_error_provider_not_found").format(newDefault))
        }
        val stopped = stopRoutinesOf(entity.id).getOrElse { return OperationResult.error(it.message ?: "") }
        dao.deleteProviderConfigById(entity.id)
        if (entity.isDefault && newDefault != null) dao.setDefaultProvider(newDefault)
        LogManager.aiService("Provider ${entity.id} deleted${if (entity.isDefault) ", default now ${newDefault ?: "none"}" else ""}", "INFO")
        return OperationResult.success(mapOf("provider_id" to entity.id, "deleted" to true, "routines_stopped" to stopped))
    }

    /** The routines whose runs would have lost their provider with [providerId]: those calling it, and, the last one, those on the settings' choice. */
    private suspend fun routinesStoppedBy(providerId: String): List<app.treelune.core.ai.database.RoutineEntity> {
        val last = dao.getAllProviderConfigs().none { it.id != providerId }
        return dao.getAllRoutines().filter { it.providerId == providerId || (last && it.providerId == null && it.isEnabled) }
    }

    /**
     * The routines that name [providerId] themselves, as first choice or as fallback; those that
     * follow the settings' choice change with it, once for all, and are not among them.
     */
    private suspend fun callingRoutines(providerId: String): List<app.treelune.core.ai.database.RoutineEntity> =
        dao.getAllRoutines().filter { it.providerId == providerId || it.fallbackProviderId == providerId }.sortedBy { it.name.lowercase() }

    /**
     * The routines `routine_ids` that name `provider_id` moved to `to`, another provider, or the
     * settings' choice when null: each keeps its role, first choice or fallback, or both. Checked
     * whole before anything is written; the writes, by the routines' service, are one step of the
     * history, the operation's, undone at once. A write refused on the way puts back those done.
     */
    private suspend fun moveRoutines(params: JSONObject): OperationResult {
        val from = stored(params) ?: return notFound(params)
        if (!params.has("to")) return OperationResult.error(s.shared("service_error_missing_required_params").format("to"))
        val to = params.optString("to").takeIf { !params.isNull("to") && it.isNotEmpty() }
        if (to == from.id) return OperationResult.error(s.shared("ai_provider_move_error_same"))
        if (to != null && dao.getProviderConfig(to) == null) return OperationResult.error(s.shared("ai_error_provider_not_found").format(to))
        val ids = params.optJSONArray("routine_ids")?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()
        if (ids.isEmpty()) return OperationResult.error(s.shared("ai_provider_move_error_none"))
        val calling = callingRoutines(from.id).associateBy { it.id }
        ids.firstOrNull { it !in calling }?.let { return OperationResult.error(s.shared("ai_provider_move_error_routine").format(dao.getRoutineById(it)?.name ?: it)) }
        val coordinator = app.treelune.core.coordinator.Coordinator(context)
        val done = mutableListOf<app.treelune.core.ai.database.RoutineEntity>()
        for (routine in ids.distinct().map { calling.getValue(it) }) {
            val changed = coordinator.processUserAction("routines.update", buildMap {
                put("routine_id", routine.id)
                if (routine.providerId == from.id) put(app.treelune.core.ai.data.RoutineSettings.PROVIDER_ID, to)
                if (routine.fallbackProviderId == from.id) put(app.treelune.core.ai.data.RoutineSettings.FALLBACK_PROVIDER_ID, to)
            })
            if (!changed.isSuccess) {
                // Those already moved put back as they were: the move is all or none
                for (back in done) coordinator.processUserAction("routines.update", mapOf("routine_id" to back.id,
                    app.treelune.core.ai.data.RoutineSettings.PROVIDER_ID to back.providerId,
                    app.treelune.core.ai.data.RoutineSettings.FALLBACK_PROVIDER_ID to back.fallbackProviderId))
                return OperationResult.error(changed.error ?: routine.name)
            }
            done += routine
        }
        LogManager.aiService("Provider ${from.id}: ${done.size} routine(s) moved to ${to ?: "the settings' choice"}", "INFO")
        return OperationResult.success(mapOf("moved" to done.size))
    }

    /**
     * The routines calling [providerId] put back on the settings' choice and turned off, those
     * falling back on it on the settings' fallback, by their service: the names of those turned
     * off, or why one could not be. Written as the app's own writes, noted and not undone, as the
     * provider's deletion is not: undone, a routine would call a provider that is gone.
     */
    private suspend fun stopRoutinesOf(providerId: String): Result<List<String>> {
        val stopped = routinesStoppedBy(providerId)
        val stoppedIds = stopped.map { it.id }.toSet()
        val losing = dao.getAllRoutines().filter { it.fallbackProviderId == providerId || it.id in stoppedIds }
        val noted = app.treelune.core.history.Step(app.treelune.core.coordinator.Source.SYSTEM, isStep = false, sessionId = null)
        return kotlinx.coroutines.withContext(noted) {
            for (routine in losing) {
                val changed = app.treelune.core.coordinator.Coordinator(context).processUserAction("routines.update", buildMap {
                    put("routine_id", routine.id)
                    if (routine.id in stoppedIds) { put("provider_id", null); put("is_enabled", false) }
                    if (routine.fallbackProviderId == providerId) put("fallback_provider_id", null)
                })
                if (!changed.isSuccess) return@withContext Result.failure(IllegalStateException(changed.error ?: routine.name))
            }
            LogManager.aiService("Provider $providerId: ${stopped.size} routine(s) left without it, turned off", "INFO")
            Result.success(stopped.map { it.name })
        }
    }

    /** The fallback choice (ProviderFallback): `provider_id`, or none without it. */
    private suspend fun setFallback(params: JSONObject): OperationResult {
        val id = params.optString("provider_id").takeIf { it.isNotEmpty() && !params.isNull("provider_id") }
        if (id != null && dao.getProviderConfig(id) == null) return notFound(params)
        dao.setFallbackProvider(id)
        LogManager.aiService("Fallback provider now ${id ?: "none"}", "INFO")
        return OperationResult.success(id?.let { mapOf("provider_id" to it) } ?: emptyMap())
    }

    private suspend fun setDefault(params: JSONObject): OperationResult {
        val entity = stored(params) ?: return notFound(params)
        dao.setDefaultProvider(entity.id)
        LogManager.aiService("Provider ${entity.id} now the default", "INFO")
        return OperationResult.success(mapOf("provider_id" to entity.id))
    }

    // ========================================================================================
    // Checks
    // ========================================================================================

    private suspend fun stored(params: JSONObject): AIProviderConfigEntity? =
        params.optString("provider_id").ifEmpty { null }?.let { dao.getProviderConfig(it) }

    private fun notFound(params: JSONObject): OperationResult =
        if (params.optString("provider_id").isEmpty()) OperationResult.error(s.shared("ai_error_param_provider_id_required"))
        else OperationResult.error(s.shared("ai_error_provider_not_found").format(params.optString("provider_id")))

    private fun unknownKind(kind: String): OperationResult = OperationResult.error(s.shared("ai_error_unknown_provider").format(kind))

    /** The name given, trimmed, or why it is refused: missing, too long, or another provider's ([ownId] aside). */
    private suspend fun nameRefusal(params: JSONObject, ownId: String?): Pair<String?, String?> {
        val name = params.optString("name").trim()
        if (name.isEmpty()) return null to s.shared("ai_error_provider_name_required")
        if (name.length > FieldLimits.SHORT_LENGTH) return null to s.shared("ai_error_provider_name_too_long").format(FieldLimits.SHORT_LENGTH)
        if (dao.getAllProviderConfigs().any { it.id != ownId && it.name.equals(name, ignoreCase = true) }) {
            return null to s.shared("ai_error_provider_name_taken").format(name)
        }
        return name to null
    }

    /**
     * The config given, checked against the schema [kind] declares and its own rules, its secrets
     * sealed, or why it is refused.
     */
    private fun checkedConfig(kind: AIProviderKind, params: JSONObject): Pair<String?, String?> {
        // Written whole: a key set to null is a setting not given, taken out
        val config = params.optJSONObject("config")?.let { app.treelune.core.utils.JsonNulls.withoutNullKeys(it) }
            ?: return null to s.shared("ai_error_param_config_required")
        val validation = SchemaValidator.validate(AIProviderSettings.schema(kind, context), JsonUtils.toMap(config), context)
        if (!validation.isValid) {
            LogManager.aiService("Provider config validation failed: ${validation.errorMessage}", "WARN")
            return null to (validation.errorMessage ?: s.shared("message_validation_error_simple"))
        }
        // What the schema cannot say: a rule of the kind's own (an address's form)
        kind.configError(config, context)?.let { error ->
            LogManager.aiService("Provider config refused: $error", "WARN")
            return null to error
        }
        // The database never holds an API key in clear
        return SecretSettings.seal(SecretSettings.names(kind.getConfigSettings(context)), config, SecretBox.of()).toString() to null
    }

    /** AI provider configuration is not exposed to AI actions: said for the history alone, a move of routines by its two providers. */
    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        if (operation != "move_routines") return s.shared("action_verbalize_unknown")
        val from = params.optString("provider_id").let { dao.getProviderConfig(it)?.name ?: it }
        val to = params.optString("to").takeIf { !params.isNull("to") && it.isNotEmpty() }?.let { dao.getProviderConfig(it)?.name ?: it }
            ?: s.shared("ai_provider_routines_as_settings")
        return s.shared("action_verbalize_ai_provider_move_routines").format(from, to)
    }

    private companion object {
        /** The roles of a routine calling a provider, in `calling_routines`. */
        const val FIRST_CHOICE = "first_choice"
        const val FALLBACK = "fallback"
    }
}
