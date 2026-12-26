package app.treelune.core.ai.enrichments

import app.treelune.core.files.fileFormat

import android.content.Context
import app.treelune.core.ai.data.EnrichmentType
import app.treelune.core.ai.data.MessageSegment
import app.treelune.core.ai.data.PromptPart
import app.treelune.core.ai.data.RichMessage
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.ToolFields
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.ui.selectors.PointerDescription

/**
 * A zone or a tool as a pointer names it when it is read: its name, and a tool's type as shown,
 * with the names of its views as its type says them.
 */
data class PointerPlace(val name: String, val typeName: String? = null, val views: Map<String, String> = emptyMap())

/**
 * The text of a message's enrichments, written when the message is read: for the screen, and for
 * the AI at each send. Nothing of it is stored, so a pointer names its target as it is called now,
 * and a target deleted since reads as such.
 *
 * [load] reads every zone and every tool once, for all the blocks of the messages about to be
 * shown or sent. A target that is not among them was deleted; a read that fails is an error, never
 * taken for a deletion.
 */
class EnrichmentText private constructor(
    private val context: Context,
    private val zones: Map<String, PointerPlace>,
    private val tools: Map<String, PointerPlace>,
    private val entries: Map<String, PointerPlace>,
    private val variables: Map<String, PointerPlace>
) {
    private val s = Strings.`for`(context = context)

    /** What the user reads of [message]: its text, each block in brackets, an image as its name. */
    fun display(message: RichMessage): String = message.segments.joinToString("\n") { segment ->
        when (segment) {
            is MessageSegment.Text -> segment.content
            is MessageSegment.EnrichmentBlock -> "[${display(segment)}]"
            is MessageSegment.Image -> "[${s.shared("ai_image_block")}]"
            is MessageSegment.Media -> "[${s.shared("ai_media_block")}]"
        }
    }.trim()

    /**
     * What the AI reads of [message], in parts: its text, each block in brackets with its ids,
     * each image as a part of its own, where the user put it, written as its row in [files] says
     * by its id, and each sound or video as a line of text, its kind, name and length by its id.
     * A message without images is a single text part.
     *
     * @throws IllegalStateException for a file [files] does not hold: its row is gone
     */
    suspend fun promptParts(message: RichMessage, files: Map<String, app.treelune.core.files.FileEntity>): List<PromptPart> {
        val parts = mutableListOf<PromptPart>()
        val run = mutableListOf<String>()
        fun closeRun() {
            run.joinToString("\n").trim().takeIf { it.isNotEmpty() }?.let { parts.add(PromptPart.Text(it)) }
            run.clear()
        }
        for (segment in message.segments) {
            when (segment) {
                is MessageSegment.Text -> run.add(segment.content)
                is MessageSegment.EnrichmentBlock -> run.add("[${prompt(segment)}]")
                is MessageSegment.Image -> {
                    closeRun()
                    val format = checkNotNull(files[segment.imageId]) { "Image ${segment.imageId}: its row is missing" }.fileFormat
                    // Its id before it, by which the AI files it in an entry
                    run.add(imageLabel(segment.imageId))
                    closeRun()
                    parts.add(PromptPart.Image(segment.imageId, format))
                }
                is MessageSegment.Media -> {
                    val file = checkNotNull(files[segment.fileId]) { "File ${segment.fileId}: its row is missing" }
                    run.add(mediaLabel(file))
                }
            }
        }
        closeRun()
        return parts
    }

    /** A sound or a video as the AI reads it: its kind, its id, its name, its length in ISO 8601, as any duration. */
    private fun mediaLabel(file: app.treelune.core.files.FileEntity): String =
        "[" + listOfNotNull("${file.kind.lowercase()} ${file.id}", file.name, file.durationMs?.let { java.time.Duration.ofMillis(it).toString() }).joinToString(", ") + "]"

    /** A block's text for the screen. */
    fun display(block: MessageSegment.EnrichmentBlock): String = when (block.type) {
        EnrichmentType.POINTER -> PointerConfig.fromJson(block.config) { s.shared(it) }.let { PointerDescription.block(it, place(it), s) }
        else -> EnrichmentProcessor(context).generateSummary(block.type, block.config)
    }

    /**
     * A block's text for the AI. A mention of narrowed entries carries how to read them, a
     * tool's values written by the types of its fields.
     */
    suspend fun prompt(block: MessageSegment.EnrichmentBlock): String = when (block.type) {
        EnrichmentType.POINTER -> {
            val pointer = PointerConfig.fromJson(block.config) { s.shared(it) }
            val place = place(pointer)
            val fields: Map<String, FieldDefinition> =
                if (place != null && pointer.target.kind == ReferenceKind.TOOL_INSTANCE && pointer.isMention && pointer.narrowed)
                    pointer.selection.view?.let { ToolFields.ofTarget(pointer.target, it, context, s) } ?: ToolFields.filterable(pointer.target.id!!, context, s)
                else if (place != null && pointer.target.kind == ReferenceKind.VARIABLE && pointer.isMention && !pointer.isValue)
                    ToolFields.ofTarget(pointer.target, pointer.selection.view, context, s)
                else emptyMap()
            PointerDescription.prompt(pointer, place, fields, s)
        }
        else -> EnrichmentProcessor(context).generateSummary(block.type, block.config)
    }

    /** The pointer's target as it is now, null when it was deleted. */
    private fun place(pointer: PointerConfig): PointerPlace? = when (pointer.target.kind) {
        ReferenceKind.ZONE -> zones[pointer.target.id]
        ReferenceKind.TOOL_INSTANCE -> tools[pointer.target.id]
        ReferenceKind.ENTRY -> entries[pointer.target.id]
        ReferenceKind.VARIABLE -> variables[pointer.target.id]
        ReferenceKind.APP, ReferenceKind.EVENT, ReferenceKind.ROW, ReferenceKind.TASK, ReferenceKind.ROUTINE, ReferenceKind.READOUT -> throw IllegalArgumentException("a pointer to ${pointer.target.kind} has no text yet")
    }

    companion object {
        /** The line naming an image of the conversation to the model, just before it: its id. */
        fun imageLabel(id: String): String = "[image $id]"

        /**
         * Reads the zones and the tools the blocks may name, and the entries and variables [blocks] name: the
         * blocks about to be shown or sent.
         */
        suspend fun load(context: Context, blocks: List<MessageSegment.EnrichmentBlock>): EnrichmentText {
            val coordinator = Coordinator(context)

            val zonesResult = coordinator.processUserAction("zones.list", emptyMap())
            if (!zonesResult.isSuccess) throw IllegalStateException("Zones not read for the pointers' names: ${zonesResult.error}")
            val zones = (zonesResult.data?.get("zones") as? List<*> ?: emptyList<Any>())
                .filterIsInstance<Map<*, *>>()
                .associate { it["id"] as String to PointerPlace(it["name"] as? String ?: "") }

            val toolsResult = coordinator.processUserAction("tools.list_all", emptyMap())
            if (!toolsResult.isSuccess) throw IllegalStateException("Tools not read for the pointers' names: ${toolsResult.error}")
            val tools = (toolsResult.data?.get("tool_instances") as? List<*> ?: emptyList<Any>())
                .filterIsInstance<Map<*, *>>()
                .associate { tool ->
                    val typeName = (tool["tooltype"] as? String)?.let { ToolTypeManager.getToolType(it)?.getDisplayName(context) ?: it }
                    val views = (tool["tooltype"] as? String)?.let { type ->
                        val own = Strings.`for`(tool = type, context = context)
                        app.treelune.core.views.Views.namesOf(type).associateWith { own.tool("view_$it") }
                    }.orEmpty()
                    tool["id"] as String to PointerPlace(tool["name"] as? String ?: "", typeName, views)
                }

            // The entries and the variables named, as they are called now; one deleted since is absent
            val s = Strings.`for`(context = context)
            val named = blocks.filter { it.type == EnrichmentType.POINTER }
                .mapNotNull { runCatching { PointerConfig.fromJson(it.config) { k -> s.shared(k) } }.getOrNull() }
                .filter { it.target.kind == ReferenceKind.ENTRY || it.target.kind == ReferenceKind.VARIABLE }
                .map { app.treelune.core.selection.Reference(it.target.kind, it.target.id) }.distinct()
            val names = app.treelune.core.fields.loadReferenceNames(named, context)
            fun places(kind: ReferenceKind) = names.filterKeys { it.kind == kind }
                .mapNotNull { (reference, name) -> (name as? app.treelune.core.fields.ReferenceName.Named)?.let { reference.id!! to PointerPlace(it.name) } }
                .toMap()

            return EnrichmentText(context, zones, tools, places(ReferenceKind.ENTRY), places(ReferenceKind.VARIABLE))
        }

        /** The blocks of [messages], for [load]. */
        fun blocksOf(messages: List<RichMessage>): List<MessageSegment.EnrichmentBlock> =
            messages.flatMap { it.segments }.filterIsInstance<MessageSegment.EnrichmentBlock>()
    }
}
