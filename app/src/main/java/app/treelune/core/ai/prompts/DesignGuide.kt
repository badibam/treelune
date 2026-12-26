package app.treelune.core.ai.prompts

import app.treelune.core.ai.data.ExecutableCommand

/**
 * The design guide the AI reads with DESIGN_GUIDE (docs/AI.md, « Design guide »): its basics (the
 * principles, how to design with the person) and a text per chapter. The AI asks for chapters
 * alone, and the basics go before them by themselves; each part is a read of its own, so that a
 * session receives each once (SessionReads). The L1 always sends a paragraph on each
 * (`ai_chunk_pieces_header`). The texts are in `ai_prompt_chunks.xml`;
 * `scripts/check_design_guide.py` holds [CHAPTERS], the L1's list and the texts to one another.
 */
object DesignGuide {

    /** The key of each chapter, in the order the L1 lists them. */
    val CHAPTERS = listOf(
        "practice", "practice_example", "watch", "projects", "ai", "noting", "review", "learning", "display", "lasting", "wiring"
    )

    /** The shared string holding [chapter], the basics without one; null for a chapter the guide does not have. */
    fun textKey(chapter: String?): String? = when (chapter) {
        null -> "ai_design_guide"
        in CHAPTERS -> "ai_design_guide_$chapter"
        else -> null
    }

    /** What reads [chapters]: the basics, then each chapter once, in the order asked. */
    fun reads(chapters: List<String>): List<ExecutableCommand> =
        listOf(read(emptyMap())) + chapters.distinct().map { read(mapOf("chapter" to it)) }

    /** Whether [command] reads the basics. */
    fun isBasics(command: ExecutableCommand): Boolean =
        command.resource == RESOURCE && command.operation == OPERATION && command.params["chapter"] == null

    private fun read(params: Map<String, Any>) = ExecutableCommand(resource = RESOURCE, operation = OPERATION, params = params)

    private const val RESOURCE = "app_config"
    private const val OPERATION = "design_guide"
}
