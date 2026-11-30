package app.treelune.core.ai.database

import androidx.room.*

/**
 * An AI provider the user created (docs/AI.md, « Provider abstraction »): a kind (AIProviderKinds), a
 * name, unique, and its config, its secrets sealed (SecretSettings). At most one is the default,
 * the first choice on screen, which a new conversation and a routine that names none take; at most
 * one the fallback choice of the routines that name none (enforced by AIProviderConfigService).
 */
@Entity(
    tableName = "ai_provider_configs",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["is_default"])
    ]
)
data class AIProviderConfigEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "kind") val kind: String,                     // AIProviderKind.kind: "claude", "openai", "deepseek", "compatible"
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "config_json") val configJson: String,        // API key sealed, model and settings
    @ColumnInfo(name = "is_default") val isDefault: Boolean,         // The first choice
    @ColumnInfo(name = "is_fallback") val isFallback: Boolean,       // The fallback choice (ProviderFallback)
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
