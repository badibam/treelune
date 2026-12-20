package app.treelune.core.database.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Application configuration organized by categories
 * Each category contains its parameters in JSON format
 */
@Entity(tableName = "app_settings_categories")
data class AppSettingsCategory(
    @PrimaryKey val category: String,
    @ColumnInfo(name = "settings") val settings: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Available configuration categories
 */
object AppSettingCategories {
    const val FORMAT = "format"
    const val AI_LIMITS = "ai_limits"
    const val VALIDATION_CONFIG = "validation_config"
    const val MAIN_SCREEN = "main_screen"
    const val DEMO = "demo"
    const val UI = "ui"
    /** The MCP server's relay (docs/EXTERNAL_ACCESS.md) */
    const val EXTERNAL_ACCESS = "external_access"
    /** The Guide's progress: the first-launch screen seen, each chapter's step (docs/GUIDE.md) */
    const val GUIDE = "guide"
    /** The phone's folder the app writes its backups into, and the automatic backup (docs/DATA.md, « Automatic backup ») */
    const val DATA = "data"
    /** The user's GitHub repository, where the app runs its jobs (docs/CORE.md, « A recipe on GitHub ») */
    const val GITHUB = "github"
}
