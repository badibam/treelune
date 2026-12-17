package app.treelune.core.coordinator

import app.treelune.core.background.BackgroundService
import app.treelune.core.identities.IdentityService
import android.content.Context
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.ZoneService
import app.treelune.core.services.DependentsService
import app.treelune.core.services.ToolInstanceService
import app.treelune.core.services.ToolDataService
import app.treelune.core.services.AppConfigService
import app.treelune.core.services.BackupService
import app.treelune.core.services.ExportService
import app.treelune.core.services.SchemaService
import app.treelune.core.services.IconService
import app.treelune.core.services.ImportService
import app.treelune.core.services.FileService
import app.treelune.core.services.ReadingService
import app.treelune.core.services.ReferenceService
import app.treelune.core.services.VariableService
import app.treelune.core.ai.services.AISessionService
import app.treelune.core.ai.services.AIProviderConfigService
import app.treelune.core.ai.services.RoutineService
import app.treelune.core.apis.ApiService
import app.treelune.core.tasks.TaskService
import app.treelune.core.events.EventService
import app.treelune.core.readouts.ReadoutService
import app.treelune.core.notifications.NotificationService
import app.treelune.core.demo.DemoService
import app.treelune.core.history.HistoryService
import app.treelune.core.mcp.McpClientService
import app.treelune.core.widgets.WidgetService
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.LogManager

/**
 * Registry for mapping resource names to services
 * Supports both core services and dynamic tool discovery
 */
class ServiceRegistry(private val context: Context) {
    
    // The core's services, each by its resource: what creates it, the one place a service is named
    private val coreServices = mapOf<String, (Context) -> ExecutableService>(
        "zones" to ::ZoneService,
        "tools" to ::ToolInstanceService,
        "tool_data" to ::ToolDataService,
        "app_config" to ::AppConfigService,
        "backup" to ::BackupService,
        "schemas" to ::SchemaService,
        "icons" to ::IconService,
        "references" to ::ReferenceService,
        "readings" to ::ReadingService,
        "dependents" to ::DependentsService,
        "variables" to ::VariableService,
        "identities" to ::IdentityService,
        "imports" to ::ImportService,
        "exports" to ::ExportService,
        "files" to ::FileService,
        "ai_sessions" to ::AISessionService,
        "ai_provider_config" to ::AIProviderConfigService,
        "routines" to ::RoutineService,
        "apis" to ::ApiService,
        "tasks" to ::TaskService,
        "events" to ::EventService,
        "readouts" to ::ReadoutService,
        "notifications" to ::NotificationService,
        "demo" to ::DemoService,
        "mcp_clients" to ::McpClientService,
        "history" to ::HistoryService,
        "widgets" to ::WidgetService,
        "backgrounds" to ::BackgroundService
    )
    
    /**
     * Get service instance for resource name
     * @param resource Resource name (e.g. "zones", "tracking", "journal")
     * @return ExecutableService instance or null if not found
     */
    fun getService(resource: String): ExecutableService? {
        return try {
            // Try core services first
            coreServices[resource]?.invoke(context)
            // Try tool services via discovery
            ?: ToolTypeManager.getServiceForToolType(resource, context)
        } catch (e: Exception) {
            LogManager.service("Failed to get service for resource: $resource", "WARN", e)
            null
        }
    }
    
    /**
     * Check if service exists for resource
     */
    fun hasService(resource: String): Boolean {
        return coreServices.containsKey(resource) || 
               ToolTypeManager.isValidToolType(resource)
    }
    
    /**
     * Get all available resource names
     */
    fun getAllResources(): Set<String> {
        return coreServices.keys + ToolTypeManager.getAllToolTypes().keys
    }
}