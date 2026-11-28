package app.treelune.core.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.treelune.MainActivity
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.icons.Icons
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.LogManager
import org.json.JSONObject

/**
 * Core notification service for sending Android notifications.
 *
 * Architecture:
 * - ExecutableService without provider pattern (single Android implementation)
 * - Reusable across all tools (Messages, future Alerts, system notifications)
 * - Routes to appropriate channel based on priority parameter
 *
 * Channel mapping:
 * - "high" → treelune_high (popup heads-up)
 * - "default" → treelune_default (badge + sound)
 * - "low" → treelune_low (silent)
 *
 * Prerequisites:
 * - NotificationChannels.initialize() must be called at app startup
 * - Channels created before sending first notification
 *
 * Operation: send
 * - Params: title (required), content (optional), priority (required), icon_name (optional)
 * - Returns: success or error
 * - Best effort: No retry mechanism (Android notification delivery is fire-and-forget)
 *
 * @param context Application context
 */
class NotificationService(private val context: Context) : ExecutableService {

    companion object {
        /** The app's icon, on a notification that no tool sends. */
        const val APP_ICON = "sparkles"
    }

    private val notificationManager = NotificationManagerCompat.from(context)

    override suspend fun execute(
        operation: String,
        params: JSONObject,
        token: CancellationToken
    ): OperationResult {
        return when (operation) {
            "send" -> send(params)
            else -> {
                val error = "Unknown operation: $operation"
                LogManager.service("NotificationService: $error", "ERROR")
                OperationResult.error(error)
            }
        }
    }

    /**
     * Send a notification.
     *
     * Required params:
     * - title: String (notification title)
     * - priority: String ("high"|"default"|"low")
     *
     * Optional params:
     * - content: String? (notification body)
     * - notification_id: Int? (for updating/replacing notifications, auto-generated if null)
     * - icon_name: String? (an icon's name, the icon of the tool that sends; the app's own,
     *   APP_ICON, when nothing sends on a tool's behalf). Lucide's drawing whatever the theme.
     * - tool_instance_id: String? (the tool opened on its page when it is touched)
     * - entry_id: String? (with tool_instance_id, the entry it is opened on instead: an event's reminder)
     *
     * Returns:
     * - success: true with notification_id
     * - error: false with error message
     */
    private suspend fun send(params: JSONObject): OperationResult {
        val s = Strings.`for`(context = context)

        try {
            // Extract and validate params
            val title = params.optString("title", null)
            if (title == null) {
                val error = s.shared("notification_error_missing_title")
                LogManager.service("NotificationService.send: $error", "ERROR")
                return OperationResult.error(error)
            }

            val priority = params.optString("priority", null)
            if (priority == null) {
                val error = s.shared("notification_error_missing_priority")
                LogManager.service("NotificationService.send: $error", "ERROR")
                return OperationResult.error(error)
            }

            val content = params.optString("content", null)
            // The tool it is about, opened on its oldest entry that waits when it is touched
            val toolInstanceId = params.optString("tool_instance_id").takeIf { it.isNotEmpty() }
            // Or the place it is about, by its address (Place.address): a routine's run
            val place = params.optString("place").takeIf { it.isNotEmpty() }
            // The entry it is about, opened in that tool rather than the oldest that waits
            val entryId = params.optString("entry_id").takeIf { it.isNotEmpty() && toolInstanceId != null }
            // The demo's, while its notifications are off: not shown, what sends it goes on
            if (app.treelune.core.demo.DemoNotifications.silenced(context, toolInstanceId, place)) {
                LogManager.service("NotificationService.send: '$title' of the demo not shown, its notifications are off", "INFO")
                return OperationResult.success(mapOf("shown" to false))
            }
            val iconName = params.optString("icon_name").ifEmpty { APP_ICON }
            val icon = Icons.notificationIcon(context, iconName)
            if (icon == null) {
                val error = s.shared("notification_error_unknown_icon").format(iconName)
                LogManager.service("NotificationService.send: $error", "ERROR")
                return OperationResult.error(error)
            }
            val notificationId = if (params.has("notification_id")) params.getInt("notification_id") else generateNotificationId()

            // Get channel ID for priority
            val channelId = NotificationChannels.getChannelIdForPriority(priority)

            LogManager.service(
                "NotificationService.send: title='$title', priority='$priority', channel='$channelId', id=$notificationId",
                "INFO"
            )

            // Create notification
            val notification = buildNotification(
                channelId = channelId,
                title = title,
                content = content,
                icon = icon,
                toolInstanceId = toolInstanceId,
                place = place,
                entryId = entryId,
                requestCode = notificationId
            )

            // Send notification
            notificationManager.notify(notificationId, notification.build())

            LogManager.service("NotificationService.send: Notification sent successfully (id=$notificationId)", "DEBUG")

            return OperationResult.success(
                mapOf("notification_id" to notificationId)
            )

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = "${s.shared("notification_error_send_failed")}: ${e.message}"
            LogManager.service("NotificationService.send: $error", "ERROR", e)
            return OperationResult.error(error)
        }
    }

    /**
     * Build notification with standard configuration.
     *
     * @param channelId Notification channel ID
     * @param title Notification title
     * @param content Notification body (optional)
     * @param icon The small icon, of which the status bar keeps the silhouette (Icons.notificationIcon)
     * @param toolInstanceId The tool the app opens when it is touched, null for the app alone
     * @param place The address of the place the app opens when it is touched, instead of a tool
     * @param entryId The entry of that tool it opens on, null for its page
     * @param requestCode Its own, so that two notifications keep their own tool
     * @return NotificationCompat.Builder configured notification
     */
    private fun buildNotification(
        channelId: String,
        title: String,
        content: String?,
        icon: androidx.core.graphics.drawable.IconCompat,
        toolInstanceId: String?,
        place: String?,
        entryId: String?,
        requestCode: Int
    ): NotificationCompat.Builder {
        // Create intent to open app when notification clicked
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            toolInstanceId?.let { putExtra(MainActivity.EXTRA_TOOL_INSTANCE_ID, it) }
            place?.let { putExtra(MainActivity.EXTRA_PLACE, it) }
            entryId?.let { putExtra(MainActivity.EXTRA_ENTRY_ID, it) }
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Build notification
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true) // Dismiss when clicked
            .setPriority(mapPriorityToCompat(channelId)) // For API < 26 compatibility

        // Add content if provided
        if (!content.isNullOrEmpty()) {
            builder.setContentText(content)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(content))
        }

        return builder
    }

    /**
     * Map channel ID to NotificationCompat priority for API < 26 compatibility.
     *
     * @param channelId Channel ID
     * @return NotificationCompat priority constant
     */
    private fun mapPriorityToCompat(channelId: String): Int {
        return when (channelId) {
            NotificationChannels.CHANNEL_HIGH -> NotificationCompat.PRIORITY_HIGH
            NotificationChannels.CHANNEL_LOW -> NotificationCompat.PRIORITY_LOW
            else -> NotificationCompat.PRIORITY_DEFAULT
        }
    }

    /**
     * Generate unique notification ID.
     * Uses current timestamp to ensure uniqueness.
     *
     * @return Unique notification ID
     */
    private fun generateNotificationId(): Int {
        return (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
    }

    /**
     * Verbalize notification action (for validation/feedback).
     *
     * @param operation Operation name
     * @param params Operation parameters
     * @param context Android context
     * @return Human-readable description
     */
    override suspend fun verbalize(
        operation: String,
        params: JSONObject,
        context: Context
    ): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "send" -> {
                val title = params.optString("title", s.shared("content_unnamed"))
                val priority = params.optString("priority", "default")
                "Envoi notification \"$title\" (priorité: $priority)"
            }
            else -> "Opération notification: $operation"
        }
    }
}
