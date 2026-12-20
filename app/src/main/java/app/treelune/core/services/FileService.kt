package app.treelune.core.services

import android.content.Context
import app.treelune.core.files.FileEntity
import app.treelune.core.files.FileFormat
import app.treelune.core.files.FileKind
import app.treelune.core.files.Files
import app.treelune.core.files.fileKind
import app.treelune.core.files.FileLines
import app.treelune.core.files.FilePreparation
import app.treelune.core.files.Images
import app.treelune.core.files.LinkedFiles
import app.treelune.core.files.isLinked
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.database.AppDatabase
import app.treelune.core.strings.Strings
import org.json.JSONObject
import java.util.UUID

/**
 * The files the app keeps (docs/DATA.md, « Kept files »), one file each (Files), described by a
 * row (FileEntity).
 *
 * The texts joined to messages (docs/DATA.md, « Import »): read once when joined, kept with their
 * session, a TEXT file each.
 * - attach: `session_id`, `name`, `content`: the text kept; its `id`, `line_count` and
 *   `size_bytes`. A content that is not text (a NUL character in it) is refused.
 * - read: `id`, and `start_line` (from 1) and `lines` to read a part: that part's text, with the
 *   file's name, size and line count. Without them, the whole file. Any text kept, a message's
 *   or an entry's; under an access mask, an entry's or a tool's as its tool is (AccessRules).
 * - delete: `id`: a file taken off the composer before its message went; its row deleted
 *   before its file.
 *
 * The images joined to messages (docs/AI.md, « Images »), reduced when added (Images):
 * - attach_image: `session_id`, `uri` (the photo taken or picked): the image prepared and kept
 *   with the session, its file written before its row; its `id`, `width`, `height`,
 *   `size_bytes`, `format` and `animated` (only its first frame kept).
 * - join: `session_id`, and `uri` (a file of the phone, of any kind, an image reduced) or `ids`
 *   (files of entries or tools, copied, « Copy from a tool »): the files kept with the session;
 *   `files`, each with its `id`, `kind`, `animated`, and a text's `name` and `line_count`.
 * - show_images: `session_id`, `ids`: images of entries brought into the conversation, as if the
 *   user had joined them, for the model to see them (the AI's IMAGES): each copied as an image
 *   of the session, reduced on the way when it is an original a model does not read as it is
 *   (Images.readyForModel), one already the session's kept as it is. Refused for a model that does not
 *   read images, or of which nothing says it does. Answer: `images` (each one's `id` in the
 *   conversation, its `source_id`, `width` and `height`) and `image_ids`, the conversation's.
 *   Without `session_id` (an outside AI, whose answer carries them), nothing is copied: `images`
 *   and `image_ids` are the entries' own.
 *
 * The files of a form (docs/DATA.md, « FILE »):
 * - prepare: `uri`, `kinds` (the FileKind names its place takes), `original` (an image kept byte
 *   for byte, its metadata with it, not reduced): the file of the phone set aside
 *   without a row until the entry or the tool is written (FilePreparation, OwnedFiles). Answer:
 *   its `id`, `kind`, `format`, `size_bytes`, and what goes with its kind: `width`, `height` and
 *   `animated` for an image, `duration_ms` for an audio or a video, `name` and `line_count` for a
 *   text.
 *
 * The files of the phone a field links (LinkedFiles, docs/DATA.md, « Linked files »), from the
 * folders opened to the app:
 * - folders: without `folder_id`, the folders opened, each with its `id` and `name`; with it, and
 *   `path` under it (its root by default), what it holds, one level: `items`, each with its
 *   `name` and `type` — `FOLDER`, the kind of a file a field may link (`AUDIO`, `VIDEO`), or
 *   `OTHER` —, and a file's `size_bytes`.
 * - link: `folder_id`, `path`: the sound or the video there prepared as a link, as `prepare` sets a
 *   file aside, until an entry's field in linked mode takes its id. Answer: its `file_id`, `kind`,
 *   `format`, `size_bytes`, `name` and `duration` (ISO 8601).
 * - expect: `files`, each with `name`, `size_bytes`, `format` and optionally `duration_ms`: files
 *   not on the phone prepared as links without an address, refused whole if one does not read.
 *   Answer: `files`, in the same order, each as `link` answers.
 * - relink: `ids`?, the links to check (all of them by default): those that no longer read and
 *   whose file is found by its name and size get its address (LinkSearch). Answer: the report's
 *   `checked`, `relinked`, `not_found`, `other_size`, `several`, `folders_refused`.
 */
class FileService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(context = context)
    private val dao = AppDatabase.getDatabase(context).fileDao()
    private val writes = app.treelune.core.history.Writes(context)

    /** A search walks every authorized folder, however large. */
    override val longOperations = setOf("relink")

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return when (operation) {
            "attach" -> attach(params)
            "read" -> read(params)
            "delete" -> {
                val id = params.optString("id").takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_id"))
                val file = dao.getById(id) ?: return OperationResult.error(s.shared("file_error_unknown").format(id))
                writes.deleteFile(id)
                // A routine's message's file the history keeps stays, for an undo to put it back
                if (file.id !in AppDatabase.getDatabase(context).historyDao().keptFiles()) Files.delete(context, file)
                OperationResult.success()
            }
            "attach_image" -> attachImage(params)
            "prepare" -> prepare(params)
            "show_images" -> showImages(params)
            "join" -> join(params)
            "folders" -> folders(params)
            "link" -> link(params)
            "relink" -> relink(params, token)
            "expect" -> expect(params)
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    private suspend fun attachImage(params: JSONObject): OperationResult {
        val sessionId = params.optString("session_id").takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("session_id"))
        val prepared = when (val done = prepared(params)) {
            is Preparation.Failed -> return OperationResult.error(done.error)
            is Preparation.Done -> done.image
        }
        val image = FileEntity.image(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            entryId = null,
            toolInstanceId = null,
            format = prepared.format,
            sizeBytes = prepared.bytes.size.toLong(),
            width = prepared.width,
            height = prepared.height,
            createdAt = System.currentTimeMillis()
        )
        // The file first: an interruption between the two leaves a file no row names, which the
        // startup sweep removes, never a row without its file
        Files.write(Files.file(context, image), prepared.bytes)
        writes.insertFile(image)
        return OperationResult.success(answer(image.id, prepared))
    }

    /** A file of the phone set aside for a form, as [FilePreparation] does it. */
    private fun prepare(params: JSONObject): OperationResult {
        val uri = params.optString("uri").takeIf { it.isNotEmpty() }
            ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("uri"))
        val kinds = params.optJSONArray("kinds")?.let { array -> (0 until array.length()).mapNotNull { i -> FileKind.entries.firstOrNull { it.name == array.getString(i) } } }
            ?.takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("kinds"))
        return when (val prepared = FilePreparation.prepare(context, android.net.Uri.parse(uri), kinds, original = params.optBoolean("original"), text = s::shared)) {
            is FilePreparation.Result.Refused -> OperationResult.error(prepared.message)
            is FilePreparation.Result.Done -> {
                val d = prepared.description
                OperationResult.success(listOfNotNull(
                    "id" to prepared.id, "kind" to d.kind.name, "format" to d.format.name, "size_bytes" to d.sizeBytes,
                    d.width?.let { "width" to it }, d.height?.let { "height" to it },
                    ("animated" to prepared.animated).takeIf { d.kind == FileKind.IMAGE },
                    d.durationMs?.let { "duration_ms" to it }, d.name?.let { "name" to it }, d.lineCount?.let { "line_count" to it }
                ).toMap())
            }
        }
    }

    private suspend fun showImages(params: JSONObject): OperationResult {
        val ids = params.optJSONArray("ids")?.let { array -> (0 until array.length()).map { array.getString(it) } }
            ?.takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("ids"))
        val sessionId = params.optString("session_id").takeIf { it.isNotEmpty() }
        if (sessionId == null) {
            // An outside AI, which the connector's answer carries them to (AppMcpBackend): nothing to copy
            val sources = ids.map { id -> dao.getById(id)?.takeIf { it.fileKind == FileKind.IMAGE } ?: return OperationResult.error(s.shared("image_error_not_found").format(id)) }
            return OperationResult.success(mapOf(
                "images" to sources.map { mapOf("id" to it.id, "width" to it.width!!, "height" to it.height!!) },
                "image_ids" to sources.map { it.id }
            ))
        }
        // Never shown to a model that would not see them: it would answer on images it never saw
        val reads = app.treelune.core.ai.providers.ImageInput.sessionModelReadsImages(context, sessionId)
        app.treelune.core.ai.providers.ImageInput.refusal(ids.size, reads) { s.shared(it) }?.let { return OperationResult.error(it) }
        val sources = ids.map { id -> dao.getById(id)?.takeIf { it.fileKind == FileKind.IMAGE } ?: return OperationResult.error(s.shared("image_error_not_found").format(id)) }
        val shown = sources.map { source -> if (source.sessionId == sessionId) source else intoSession(source, sessionId) }
        return OperationResult.success(mapOf(
            "images" to shown.zip(sources).map { (image, source) ->
                mapOf("id" to image.id, "source_id" to source.id, "width" to image.width!!, "height" to image.height!!)
            },
            "image_ids" to shown.map { it.id }
        ))
    }

    /**
     * A copy of [source], another owner's file, made the session [sessionId]'s: byte for byte, but
     * for an image a model would not read as it is (an original), reduced on its way as a photo
     * joined is, the original left whole where it was.
     */
    private suspend fun intoSession(source: FileEntity, sessionId: String): FileEntity {
        val now = System.currentTimeMillis()
        if (source.fileKind == FileKind.IMAGE && !Images.readyForModel(source)) {
            val reduced = Images.prepare(context.contentResolver, android.net.Uri.fromFile(Files.file(context, source)))
            return FileEntity.image(UUID.randomUUID().toString(), sessionId, null, null, reduced.format, reduced.bytes.size.toLong(), reduced.width, reduced.height, now).also { copy ->
                Files.write(Files.file(context, copy), reduced.bytes)
                writes.insertFile(copy)
            }
        }
        return source.copy(id = UUID.randomUUID().toString(), sessionId = sessionId, entryId = null, toolInstanceId = null, createdAt = now).also { copy ->
            // The file first, as for any file: an interruption leaves a file the sweep removes; a link has none
            if (!source.isLinked) Files.copy(Files.file(context, source), Files.file(context, copy))
            writes.insertFile(copy)
        }
    }

    /**
     * Files joined to the session `session_id`: the file of the phone at `uri`, of any kind, set
     * aside as a form's would be then made the session's; or copies of the files `ids` other
     * owners hold (« Copy from a tool »). Each answered with its id and what goes with its kind.
     */
    private suspend fun join(params: JSONObject): OperationResult {
        val sessionId = params.optString("session_id").takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("image_error_no_conversation"))
        val joined: List<Pair<FileEntity, Boolean>> = params.optString("uri").takeIf { it.isNotEmpty() }?.let { uri ->
            when (val prepared = FilePreparation.prepare(context, android.net.Uri.parse(uri), FileKind.entries, text = s::shared)) {
                is FilePreparation.Result.Refused -> return OperationResult.error(prepared.message)
                is FilePreparation.Result.Done -> {
                    val row = prepared.description.row(prepared.id, sessionId, null, null, System.currentTimeMillis())
                    val pending = Files.pendingFile(context, prepared.id) ?: return OperationResult.error(s.shared("file_error_unknown").format(prepared.id))
                    // The file moved first, its row after: an interruption leaves a file the sweep removes
                    check(pending.renameTo(Files.file(context, row).apply { parentFile?.mkdirs() })) { "File ${row.id}: not moved into its session" }
                    Files.pendingName(context, prepared.id).delete()
                    writes.insertFile(row)
                    listOf(row to prepared.animated)
                }
            }
        } ?: params.optJSONArray("ids")?.let { array ->
            (0 until array.length()).map { i ->
                val source = dao.getById(array.getString(i)) ?: return OperationResult.error(s.shared("file_error_unknown").format(array.getString(i)))
                (if (source.sessionId == sessionId) source else intoSession(source, sessionId)) to false
            }
        } ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("uri"))
        return OperationResult.success(mapOf("files" to joined.map { (row, animated) ->
            listOfNotNull("id" to row.id, "kind" to row.kind, "animated" to animated,
                row.name?.let { "name" to it }, row.lineCount?.let { "line_count" to it }).toMap()
        }))
    }

    /** An image prepared, or why it could not be. */
    private sealed interface Preparation {
        class Done(val image: Images.Prepared) : Preparation
        class Failed(val error: String) : Preparation
    }

    /** The image at the `uri` of [params] prepared. */
    private fun prepared(params: JSONObject): Preparation {
        val uri = params.optString("uri").takeIf { it.isNotEmpty() }
            ?: return Preparation.Failed(s.shared("service_error_missing_required_params").format("uri"))
        return try {
            Preparation.Done(Images.prepare(context.contentResolver, android.net.Uri.parse(uri)))
        } catch (e: Exception) {
            Preparation.Failed(s.shared("image_error_not_read").format(e.message ?: ""))
        }
    }

    private fun answer(id: String, prepared: Images.Prepared): Map<String, Any> = mapOf(
        "id" to id, "width" to prepared.width, "height" to prepared.height, "size_bytes" to prepared.bytes.size.toLong(),
        "format" to prepared.format.name, "animated" to prepared.animated
    )

    private suspend fun attach(params: JSONObject): OperationResult {
        val sessionId = params.optString("session_id").takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("session_id"))
        val name = params.optString("name").takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("name"))
        val content = params.optString("content")
        if (content.contains('\u0000')) return OperationResult.error(s.shared("file_error_not_text").format(name))
        val bytes = content.toByteArray(Charsets.UTF_8)
        val file = FileEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            entryId = null,
            toolInstanceId = null,
            kind = FileKind.TEXT.name,
            format = FileFormat.TEXT.name,
            name = name,
            sizeBytes = bytes.size.toLong(),
            width = null,
            height = null,
            durationMs = null,
            lineCount = FileLines.count(content),
            createdAt = System.currentTimeMillis()
        )
        // The file first, as for an image: an interruption leaves a file the sweep removes
        Files.write(Files.file(context, file), bytes)
        writes.insertFile(file)
        return OperationResult.success(mapOf("id" to file.id, "line_count" to file.lineCount!!, "size_bytes" to file.sizeBytes))
    }

    /** The folder of [params]' `folder_id` among those opened, or the refusal that names them. */
    private suspend fun openedFolder(params: JSONObject): Pair<LinkedFiles.OpenedFolder?, OperationResult?> {
        val id = params.optString("folder_id").takeIf { it.isNotEmpty() }
            ?: return null to OperationResult.error(s.shared("service_error_missing_required_params").format("folder_id"))
        val folders = LinkedFiles.folders(context)
        val folder = folders.firstOrNull { it.id == id }
            ?: return null to OperationResult.error(s.shared("file_link_unknown_folder").format(id, folders.joinToString(", ") { "${it.id} (${it.name})" }.ifEmpty { "-" }))
        return folder to null
    }

    private suspend fun folders(params: JSONObject): OperationResult {
        if (!params.has("folder_id")) return OperationResult.success(mapOf(
            "folders" to LinkedFiles.folders(context).map { mapOf("id" to it.id, "name" to it.name) }
        ))
        val (folder, refused) = openedFolder(params)
        refused?.let { return it }
        val path = params.optString("path")
        val items = try {
            LinkedFiles.list(context, folder!!, path)
        } catch (e: LinkedFiles.NotFound) {
            return OperationResult.error(s.shared("file_link_not_found").format(path, folder!!.name))
        } catch (e: SecurityException) {
            return OperationResult.error(s.shared("file_link_folder_closed").format(folder!!.name))
        }
        return OperationResult.success(mapOf(
            "folder" to folder.name,
            "path" to path,
            "items" to items.map { item ->
                when (item) {
                    is LinkedFiles.Item.Folder -> mapOf("name" to item.name, "type" to "FOLDER")
                    is LinkedFiles.Item.File -> listOfNotNull(
                        "name" to item.name,
                        "type" to (item.format?.kind?.takeIf { it in LinkedFiles.KINDS }?.name ?: "OTHER"),
                        item.sizeBytes?.let { "size_bytes" to it }
                    ).toMap()
                }
            }
        ))
    }

    private suspend fun link(params: JSONObject): OperationResult {
        val (folder, refused) = openedFolder(params)
        refused?.let { return it }
        val path = params.optString("path").takeIf { it.isNotEmpty() }
            ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("path"))
        return when (val prepared = LinkedFiles.prepare(context, folder!!, path, LinkedFiles.KINDS, s::shared)) {
            is LinkedFiles.Result.Refused -> OperationResult.error(prepared.message)
            is LinkedFiles.Result.Done -> OperationResult.success(LinkedFiles.answer(prepared.id, prepared.description))
        }
    }

    private fun expect(params: JSONObject): OperationResult {
        val files = params.optJSONArray("files")?.takeIf { it.length() > 0 }
            ?: return OperationResult.error(s.shared("service_error_missing_required_params").format("files"))
        return when (val read = LinkedFiles.readExpected(files, s::shared)) {
            is LinkedFiles.Expected.Refused -> OperationResult.error(read.message)
            is LinkedFiles.Expected.Read -> OperationResult.success(mapOf(
                "files" to LinkedFiles.expect(context, read.files).map { (id, description) -> LinkedFiles.answer(id, description) }
            ))
        }
    }

    private suspend fun relink(params: JSONObject, token: CancellationToken): OperationResult {
        val only = params.optJSONArray("ids")?.let { ids -> (0 until ids.length()).map { ids.getString(it) }.toSet() }
        val report = app.treelune.core.files.LinkSearch.run(context, only) { token.isCancelled } ?: return OperationResult.cancelled()
        return OperationResult.success(report.toMap())
    }

    private suspend fun read(params: JSONObject): OperationResult {
        val id = params.optString("id").takeIf { it.isNotEmpty() } ?: return OperationResult.error(s.shared("service_error_missing_id"))
        val file = dao.getById(id)?.takeIf { it.fileKind == FileKind.TEXT } ?: return OperationResult.error(s.shared("file_error_not_found").format(id))
        val start = if (params.has("start_line")) params.getInt("start_line") else 1
        val count = if (params.has("lines")) params.getInt("lines") else null
        if (start < 1 || (count != null && count < 1)) return OperationResult.error(s.shared("file_error_range").format(start, count ?: 0))
        val part = FileLines.window(Files.text(context, file), start, count)
        return OperationResult.success(mapOf(
            "id" to file.id,
            "name" to file.name!!,
            "line_count" to file.lineCount!!,
            "size_bytes" to file.sizeBytes,
            "start_line" to start,
            "lines" to part.lines,
            "text" to part.text
        ))
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(context = context)
        return when (operation) {
            "attach" -> s.shared("action_verbalize_files_attach")
            "read" -> s.shared("action_verbalize_files_read")
            "delete" -> s.shared("action_verbalize_files_delete")
            "attach_image" -> s.shared("action_verbalize_files_attach_image")
            "prepare" -> s.shared("action_verbalize_files_prepare")
            "show_images" -> s.shared("action_verbalize_files_show_images")
            "join" -> s.shared("action_verbalize_files_join")
            "folders" -> s.shared("action_verbalize_files_folders")
            "link" -> s.shared("action_verbalize_files_link")
            "relink" -> s.shared("action_verbalize_files_relink")
            "expect" -> s.shared("action_verbalize_files_expect")
            else -> s.shared("action_verbalize_unknown")
        }
    }
}
