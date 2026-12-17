package app.treelune.core.background

import app.treelune.core.terms.Draw
import org.json.JSONArray
import org.json.JSONObject

/**
 * The stored form of a background (Background) and of its programs, read and written; and what a
 * screen or a command gives, checked against the library and brought to it ([check]).
 *
 * ```
 * {"scene": "lake", "tile": true, "page": false,
 *  "items": [{"layer": "sky"}, "content", {"piece": "a1b2c3d4"}, {"layer": "boat"}],
 *  "layers_on": {"boat": "tile"},
 *  "pieces": [{"id": "a1b2c3d4", "lot": "halloween", "piece": "ghost", "name": "ghost", "on": "both"}],
 *  "programs": [{"name": "Crossing", "start": {"a1b2c3d4.x": "outside_left"},
 *                "steps": [{"go": {"a1b2c3d4.x": "outside_right"}, "duration": 20000},
 *                          {"wait": {"between": [600000, 1800000], "step": 300000}}],
 *                "then": "repeat"}]}
 * ```
 *
 * A setting's value: a number, a shortcut's name (`outside_left`) for a piece's place, a dimension's
 * weights (`{"day": 30, "night": 70}`) or one of its values given all the weight (`"night"`). A
 * program's goal: such a value, a draw (`{"between": …}`, `{"one_of": …}` for a dimension), or
 * `"base"`, the setting's base value read when the step starts. A duration in milliseconds, or a draw.
 * Facing the AI and the screen, a piece is named by its name, in its keys as in the items.
 */
object BackgroundJson {

    const val KEY = "background"
    const val BASE = "base"
    const val CONTENT = "content"
    private const val REPEAT = "repeat"
    private const val STOP = "stop"

    // ---------------------------------------------------------------------------------- writing

    fun write(background: Background, byName: Boolean = false): JSONObject {
        fun key(k: String) = if (byName) BackgroundSettings.renamed(k, background, toName = true) else k
        return JSONObject()
            .apply { background.scene?.let { put("scene", it) } }
            .put("tile", background.tile)
            .put("page", background.page)
            .put("items", JSONArray(background.items.map { item ->
                when (item) {
                    is Item.Layer -> JSONObject().put("layer", item.name)
                    is Item.Piece -> JSONObject().put("piece", if (byName) background.piece(item.id)?.name ?: item.id else item.id)
                    Item.Content -> CONTENT
                }
            }))
            .put("layers_on", JSONObject(background.layersOn.mapValues { it.value.stored }))
            .put("pieces", JSONArray(background.pieces.map { p ->
                JSONObject().apply { if (!byName) put("id", p.id) }.put("lot", p.lot).put("piece", p.piece).put("name", p.name)
                    .apply { p.at?.let { put("at", it.stored) } }.put("on", p.on.stored)
            }))
            .put("programs", JSONArray(background.programs.map { program(it, ::key) }))
            .put("halo", background.halo.stored)
            .put("rows_top", background.rowsTop)
            .put("rows_bottom", background.rowsBottom)
    }

    /** [program]'s stored form, each setting's key passed through [key]. */
    fun program(program: Program, key: (String) -> String = { it }): JSONObject = JSONObject()
        .put("name", program.name)
        .put("start", goals(program.start, key))
        .put("steps", JSONArray(program.steps.map { step ->
            when (step) {
                is Step.Go -> JSONObject().put("go", goals(step.goals, key)).apply { step.duration?.let { put("duration", amount(it)) } }
                is Step.Wait -> JSONObject().put("wait", amount(step.duration))
                is Step.SetBase -> JSONObject().put(BASE, goals(step.goals, key))
            }
        }))
        .put("then", if (program.repeat) REPEAT else STOP)
        .apply { if (program.transient) put("transient", true) }

    private fun goals(goals: Map<String, Goal>, key: (String) -> String) = JSONObject().apply { goals.forEach { (k, g) -> put(key(k), goal(g)) } }

    fun goal(goal: Goal): Any = when (goal) {
        is Goal.Fixed -> setting(goal.setting)
        is Goal.Drawn -> when (val d = goal.draw) { is Draw.Between -> d.toJson(); is Draw.OneOf -> d.toJson() }
        Goal.Base -> BASE
    }

    fun setting(setting: Setting): Any = when (setting) {
        is Setting.Number -> setting.value
        is Setting.At -> setting.shortcut.x
        is Setting.Mix -> JSONObject(setting.weights)
    }

    private fun amount(amount: Amount): Any = when (amount) {
        is Amount.Fixed -> amount.millis
        is Amount.Drawn -> amount.draw.toJson()
    }

    // ---------------------------------------------------------------------------------- reading

    /** A background as stored. @throws IllegalArgumentException when it is not of its form */
    fun read(json: JSONObject): Background {
        val pieces = (json.optJSONArray("pieces") ?: JSONArray()).let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { p ->
                Placed(p.getString("id"), p.getString("lot"), p.getString("piece"), p.getString("name"),
                    p.optString("at").takeIf { it.isNotEmpty() }?.let { requireNotNull(Spot.of(it)) { "No spot $it" } },
                    Surfaces.of(p.optString("on")) ?: Surfaces.BOTH)
            }
        }
        return Background(
            scene = json.optString("scene").takeIf { json.has("scene") && !json.isNull("scene") && it.isNotEmpty() },
            tile = json.optBoolean("tile", true),
            page = json.optBoolean("page", false),
            items = items(json.optJSONArray("items") ?: JSONArray()) { it },
            layersOn = json.optJSONObject("layers_on")?.let { o -> o.keys().asSequence().associateWith { requireNotNull(Surfaces.of(o.getString(it))) } }.orEmpty(),
            pieces = pieces,
            programs = (json.optJSONArray("programs") ?: JSONArray()).let { a -> (0 until a.length()).map { storedProgram(a.getJSONObject(it)) } },
            halo = Halo.of(json.optString("halo")) ?: Halo.NEUTRAL,
            rowsTop = json.optInt("rows_top", 0),
            rowsBottom = json.optInt("rows_bottom", 0)
        )
    }

    private fun items(array: JSONArray, piece: (String) -> String): List<Item> = (0 until array.length()).map { i ->
        when (val v = array.get(i)) {
            CONTENT -> Item.Content
            is JSONObject -> when {
                v.has("layer") -> Item.Layer(v.getString("layer"))
                v.has("piece") -> Item.Piece(piece(v.getString("piece")))
                else -> throw IllegalArgumentException("No item $v")
            }
            else -> throw IllegalArgumentException("No item $v")
        }
    }

    /** A program as stored: its values read by their form alone, since what was stored was checked. */
    fun storedProgram(json: JSONObject): Program {
        fun goals(o: JSONObject?) = o?.keys()?.asSequence()?.associateWith { storedGoal(o.get(it)) }.orEmpty()
        val steps = json.optJSONArray("steps") ?: JSONArray()
        return Program(
            name = json.getString("name"),
            start = goals(json.optJSONObject("start")),
            steps = (0 until steps.length()).map { steps.getJSONObject(it) }.map { s ->
                when {
                    s.has("go") -> Step.Go(goals(s.getJSONObject("go")), if (s.has("duration")) storedAmount(s.get("duration")) else null)
                    s.has("wait") -> Step.Wait(storedAmount(s.get("wait")))
                    s.has(BASE) -> Step.SetBase(goals(s.getJSONObject(BASE)))
                    else -> throw IllegalArgumentException("No step $s")
                }
            },
            repeat = json.optString("then") == REPEAT,
            transient = json.optBoolean("transient", false)
        )
    }

    private fun storedGoal(v: Any): Goal = when {
        v == BASE -> Goal.Base
        v is Number -> Goal.Fixed(Setting.Number(v.toDouble()))
        v is String -> Shortcut.any(v)?.let { Goal.Fixed(Setting.At(it)) } ?: Goal.Fixed(Setting.Mix(mapOf(v to 100.0)))
        v is JSONObject && v.has(Draw.BETWEEN) -> Goal.Drawn(Draw.between(v, 0.0) { it })
        v is JSONObject && v.has(Draw.ONE_OF) -> Goal.Drawn(Draw.OneOf(v.getJSONArray(Draw.ONE_OF).let { a -> (0 until a.length()).map { a.getString(it) } }))
        v is JSONObject -> Goal.Fixed(Setting.Mix(v.keys().asSequence().associateWith { v.getDouble(it) }))
        else -> throw IllegalArgumentException("No goal $v")
    }

    /** A setting's value as stored (a base value), read by its form. */
    fun storedSetting(v: Any): Setting = (storedGoal(v) as? Goal.Fixed)?.setting ?: throw IllegalArgumentException("No setting $v")

    private fun storedAmount(v: Any): Amount = when (v) {
        is Number -> Amount.Fixed(v.toLong())
        is JSONObject -> Amount.Drawn(Draw.between(v, 0.0) { it })
        else -> throw IllegalArgumentException("No duration $v")
    }

    // ---------------------------------------------------------------------------------- checking

    /** What the library holds, as a check reads it. */
    interface Library {
        fun scene(id: String): Scene?
        fun lot(id: String): Lot?
    }

    private fun refuse(words: (String) -> String, key: String, vararg args: Any?): Nothing = throw BackgroundRefused(words(key).format(*args))

    /**
     * What a screen or a command gives ([given], pieces named by their names), checked and brought
     * to its stored form, beside [before] (none for a first background). A key left out stays
     * [before]'s. A scene that changes brings its block in place of the former one, the pieces
     * gathered after it in their order, unless the items are given. A new piece is named by the app
     * after its name in its lot, numbered when it is there already, and gets an id; a piece given
     * by its name keeps its id. The programs, given, are the whole list.
     *
     * @throws BackgroundRefused saying why
     */
    fun check(given: JSONObject, before: Background?, library: Library, words: (String) -> String, newId: () -> String): Background {
        val old = before ?: Background.NONE
        val sceneId = if (given.has("scene")) given.optString("scene").takeIf { !given.isNull("scene") && it.isNotBlank() } else old.scene
        val scene = sceneId?.let { library.scene(it) ?: refuse(words, "background_error_scene_unknown", it) }

        // The pieces: those given, a known one by its name or its id, a new one from its lot
        val pieces = if (!given.has("pieces")) old.pieces else {
            val array = given.optJSONArray("pieces") ?: refuse(words, "background_error_pieces_list")
            val placed = mutableListOf<Placed>()
            (0 until array.length()).forEach { i ->
                val p = array.optJSONObject(i) ?: refuse(words, "background_error_pieces_list")
                // A piece placed already, by its id or by its name, which the app gave it and never changes
                val known = (p.optString("id").takeIf { it.isNotEmpty() }?.let { id -> old.pieces.firstOrNull { it.id == id } }
                    ?: p.optString("name").takeIf { it.isNotEmpty() }?.let { name -> old.pieces.firstOrNull { it.name == name } })
                val lotId = known?.lot ?: p.optString("lot").takeIf { it.isNotEmpty() } ?: refuse(words, "background_error_piece_lot", p.toString())
                val lot = library.lot(lotId) ?: refuse(words, "background_error_lot_unknown", lotId)
                val pieceName = known?.piece ?: p.optString("piece").takeIf { it.isNotEmpty() } ?: refuse(words, "background_error_piece_lot", p.toString())
                val spec = lot.pieces.firstOrNull { it.name == pieceName } ?: refuse(words, "background_error_piece_unknown", pieceName, lot.name)
                val at = if (p.has("at")) p.optString("at").takeIf { it.isNotEmpty() }?.let { Spot.of(it) ?: refuse(words, "background_error_piece_spot", pieceName, it) } else known?.at
                when (spec.kind) {
                    PieceKind.CORNER, PieceKind.EDGE, PieceKind.FRIEZE ->
                        if (at == null || at !in spec.spots) refuse(words, "background_error_piece_spot_needed", pieceName, spec.spots.joinToString(", ") { it.stored })
                    PieceKind.FREE, PieceKind.AMBIANCE -> if (at != null) refuse(words, "background_error_piece_spot_none", pieceName)
                }
                val on = if (p.has("on")) Surfaces.of(p.optString("on")) ?: refuse(words, "background_error_surfaces", p.optString("on")) else known?.on ?: Surfaces.BOTH
                placed += if (known != null) known.copy(at = at, on = on) else {
                    val taken = (old.pieces + placed).map { it.name }.toSet()
                    val name = generateSequence(1) { it + 1 }.map { if (it == 1) spec.name else "${spec.name} $it" }.first { it !in taken }
                    Placed(newId(), lotId, spec.name, name, at, on)
                }
            }
            if (placed.map { it.id }.distinct().size != placed.size) refuse(words, "background_error_piece_twice_given")
            placed
        }

        // Where the layers show: only the scene's
        val layersOn = if (!given.has("layers_on")) old.layersOn.filterKeys { name -> scene?.layers?.any { it.name == name } == true } else {
            val o = given.optJSONObject("layers_on") ?: JSONObject()
            o.keys().asSequence().associateWith { name ->
                if (scene?.layers?.none { it.name == name } != false) refuse(words, "background_error_layer_unknown", name)
                Surfaces.of(o.optString(name)) ?: refuse(words, "background_error_surfaces", o.optString(name))
            }.filterValues { it != Surfaces.BOTH }
        }

        val draft = Background(sceneId, given.optBoolean("tile", old.tile), given.optBoolean("page", old.page), emptyList(), layersOn, pieces, emptyList())
        val items = if (given.has("items")) {
            val array = given.optJSONArray("items") ?: refuse(words, "background_error_items")
            val read = try {
                items(array) { name -> pieces.firstOrNull { it.name == name }?.id ?: pieces.firstOrNull { it.id == name }?.id ?: refuse(words, "background_error_item_piece", name) }
            } catch (e: IllegalArgumentException) {
                if (e is BackgroundRefused) throw e
                refuse(words, "background_error_items")
            }
            checkItems(read, scene, pieces, words)
            read
        } else arranged(old, scene, pieces)

        val dimensions = BackgroundSettings.dimensions(scene, pieces.mapNotNull { library.lot(it.lot) }.distinctBy { it.id })
        val withItems = draft.copy(items = items)
        val programs = if (!given.has("programs")) old.programs.map { p -> p } else {
            val array = given.optJSONArray("programs") ?: refuse(words, "background_error_programs")
            (0 until array.length()).map { i ->
                program(array.optJSONObject(i) ?: refuse(words, "background_error_programs"), withItems, dimensions, library, words, byName = true)
            }.also { list ->
                list.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { refuse(words, "background_error_program_twice", it) }
            }.map { it.copy(transient = false) }
        }
        val halo = if (given.has("halo")) Halo.of(given.optString("halo")) ?: refuse(words, "background_error_halo", given.optString("halo")) else old.halo
        fun rows(key: String, before: Int): Int {
            if (!given.has(key)) return before
            val n = (given.opt(key) as? Number)?.toInt() ?: refuse(words, "background_error_rows", key, Background.MAX_ROWS)
            if (n < 0 || n > Background.MAX_ROWS) refuse(words, "background_error_rows", key, Background.MAX_ROWS)
            return n
        }
        return withItems.copy(programs = programs, halo = halo, rowsTop = rows("rows_top", old.rowsTop), rowsBottom = rows("rows_bottom", old.rowsBottom))
    }

    /**
     * The items of [old] brought to [scene] and [pieces]: the same scene keeps the order, a piece
     * gone leaving it, a new one coming last; another scene's block replaces the former one where
     * it stood, with the content where it puts it, the pieces gathered after it in their order.
     */
    fun arranged(old: Background, scene: Scene?, pieces: List<Placed>): List<Item> {
        val ids = pieces.map { it.id }.toSet()
        if (scene?.id == old.scene && old.items.isNotEmpty()) {
            val kept = old.items.filter { it !is Item.Piece || it.id in ids }
            return kept + pieces.filter { p -> kept.none { it is Item.Piece && it.id == p.id } }.map { Item.Piece(it.id) }
        }
        val keptPieces = old.items.filterIsInstance<Item.Piece>().filter { it.id in ids }
        return block(scene) + keptPieces + pieces.filter { p -> keptPieces.none { it.id == p.id } }.map { Item.Piece(it.id) }
    }

    /** A scene's block: its layers in its order, the content above the one it names, in front of all of them otherwise. */
    fun block(scene: Scene?): List<Item> {
        if (scene == null) return listOf(Item.Content)
        val layers = scene.layers.map { Item.Layer(it.name) }
        val at = scene.contentAbove?.let { name -> scene.layers.indexOfFirst { it.name == name } + 1 } ?: layers.size
        return layers.take(at) + Item.Content + layers.drop(at)
    }

    /** Items given: the scene's layers once each in its order, each piece once, the content once. */
    private fun checkItems(items: List<Item>, scene: Scene?, pieces: List<Placed>, words: (String) -> String) {
        val layers = items.filterIsInstance<Item.Layer>().map { it.name }
        if (layers != scene?.layers?.map { it.name }.orEmpty()) refuse(words, "background_error_items_layers", scene?.layers?.joinToString(", ") { it.name }.orEmpty())
        val placed = items.filterIsInstance<Item.Piece>().map { it.id }
        if (placed.sorted() != pieces.map { it.id }.sorted()) refuse(words, "background_error_items_pieces")
        if (items.count { it == Item.Content } != 1) refuse(words, "background_error_items_content")
    }

    /**
     * A program given ([json]), checked against [background] and its [dimensions]: its name, each
     * setting it names one the background has (a piece by its name when [byName]), each value of
     * that setting's kind, each duration at least 0, a wait above it, and a program that starts
     * again lasting more than nothing in its shortest turn.
     *
     * With [lenient], a setting the background does not have is left out instead of refused.
     *
     * @throws BackgroundRefused saying why
     */
    fun program(json: JSONObject, background: Background, dimensions: List<Dimension>, library: Library, words: (String) -> String, byName: Boolean, lenient: Boolean = false): Program {
        val name = json.optString("name").trim().takeIf { it.isNotEmpty() } ?: refuse(words, "background_error_program_name")
        // Leniently, a setting the background does not have is left out: a program launched on every background
        fun goals(o: JSONObject?, allowBase: Boolean): Map<String, Goal> = o?.keys()?.asSequence()?.mapNotNull { key ->
            val kind = BackgroundSettings.kind(key, background, dimensions, { library.lot(it) }, byName)
                ?: if (lenient) return@mapNotNull null else refuse(words, "background_error_setting_unknown", name, key)
            val id = if (byName) BackgroundSettings.renamed(key, background, toName = false) else key
            id to goal(o.get(key), kind, allowBase, name, key, words)
        }?.toMap().orEmpty()
        val steps = json.optJSONArray("steps") ?: JSONArray()
        val read = (0 until steps.length()).map { i ->
            val s = steps.optJSONObject(i) ?: refuse(words, "background_error_step", name, i + 1)
            when {
                s.has("go") -> Step.Go(goals(s.optJSONObject("go") ?: refuse(words, "background_error_step", name, i + 1), true),
                    if (s.has("duration") && !s.isNull("duration")) amount(s.get("duration"), name, words) else null)
                s.has("wait") -> Step.Wait(amount(s.get("wait"), name, words).also { if (it.least <= 0 && it is Amount.Fixed) refuse(words, "background_error_wait", name) })
                s.has(BASE) -> Step.SetBase(goals(s.optJSONObject(BASE) ?: refuse(words, "background_error_step", name, i + 1), false))
                else -> refuse(words, "background_error_step", name, i + 1)
            }
        }
        val then = json.optString("then", STOP)
        if (then != REPEAT && then != STOP) refuse(words, "background_error_then", then)
        val program = Program(name, goals(json.optJSONObject("start"), false), read, then == REPEAT, json.optBoolean("transient", false))
        if (program.repeat && read.sumOf { stepLeast(it) } <= 0L) refuse(words, "background_error_repeat_instant", name)
        if (!lenient && read.isEmpty() && program.start.isEmpty()) refuse(words, "background_error_program_empty", name)
        return program
    }

    private fun stepLeast(step: Step): Long = when (step) {
        is Step.Go -> step.duration?.least ?: 0L
        is Step.Wait -> step.duration.least
        is Step.SetBase -> 0L
    }

    private fun amount(v: Any, program: String, words: (String) -> String): Amount = when {
        v is Number && v.toLong() >= 0 -> Amount.Fixed(v.toLong())
        v is JSONObject && v.has(Draw.BETWEEN) -> Amount.Drawn(drawn(v, BackgroundSettings.MILLIS, words).also { if (it.min < 0) refuse(words, "background_error_duration", program, v.toString()) })
        else -> refuse(words, "background_error_duration", program, v.toString())
    }

    private fun drawn(v: JSONObject, spec: BackgroundSettings.Spec, words: (String) -> String): Draw.Between =
        try { Draw.between(v, spec.precision, words) } catch (e: Draw.Refused) { throw BackgroundRefused(e.message ?: "") }

    /** A goal of the setting [key], of [kind]. */
    private fun goal(v: Any, kind: BackgroundSettings.Kind, allowBase: Boolean, program: String, key: String, words: (String) -> String): Goal {
        if (v == BASE) return if (allowBase) Goal.Base else refuse(words, "background_error_base_here", program, key)
        fun number(spec: BackgroundSettings.Spec): Goal {
            if (v is JSONObject && v.has(Draw.BETWEEN)) {
                val d = drawn(v, spec, words)
                if ((spec.min != null && d.min < spec.min) || (spec.max != null && d.max > spec.max)) refuse(words, "background_error_value_range", program, key, bounds(spec))
                return Goal.Drawn(d)
            }
            val n = (v as? Number)?.toDouble() ?: refuse(words, "background_error_value_number", program, key, v.toString())
            if ((spec.min != null && n < spec.min) || (spec.max != null && n > spec.max)) refuse(words, "background_error_value_range", program, key, bounds(spec))
            return Goal.Fixed(Setting.Number(n))
        }
        return when (kind) {
            is BackgroundSettings.Kind.Number -> number(kind.spec)
            is BackgroundSettings.Kind.PieceZoom -> number(BackgroundSettings.PIECE_ZOOM)
            is BackgroundSettings.Kind.Place -> if (v is String) {
                Goal.Fixed(Setting.At(Shortcut.of(v, kind.across) ?: refuse(words, "background_error_shortcut", program, key, v,
                    Shortcut.entries.joinToString(", ") { if (kind.across) it.x else it.y })))
            } else number(BackgroundSettings.PLACE)
            is BackgroundSettings.Kind.Weights -> weights(v, kind.dimension, program, key, words)
        }
    }

    private fun bounds(spec: BackgroundSettings.Spec) = "${spec.min ?: "…"} – ${spec.max ?: "…"}"

    /** A dimension's goal: one of its values, its weights, or one of its values drawn. */
    private fun weights(v: Any, dimension: Dimension, program: String, key: String, words: (String) -> String): Goal = when {
        v is String -> {
            if (v !in dimension.values) refuse(words, "background_error_dimension_value", program, key, v, dimension.values.joinToString(", "))
            Goal.Fixed(Setting.Mix(dimension.values.associateWith { if (it == v) 100.0 else 0.0 }))
        }
        v is JSONObject && v.has(Draw.ONE_OF) -> try { Goal.Drawn(Draw.oneOf(v, dimension.values, words)) } catch (e: Draw.Refused) { throw BackgroundRefused(e.message ?: "") }
        v is JSONObject -> {
            val weights = v.keys().asSequence().associateWith { name ->
                if (name !in dimension.values) refuse(words, "background_error_dimension_value", program, key, name, dimension.values.joinToString(", "))
                val w = v.opt(name) as? Number ?: refuse(words, "background_error_weight", program, key, name)
                w.toDouble().also { if (it < 0) refuse(words, "background_error_weight", program, key, name) }
            }
            Goal.Fixed(Setting.Mix(dimension.values.associateWith { weights[it] ?: 0.0 }))
        }
        else -> refuse(words, "background_error_dimension_value", program, key, v.toString(), dimension.values.joinToString(", "))
    }

    /**
     * A base value given for [key] of [kind]: a value as a program's « go to » takes it, never
     * drawn nor `base`. @throws BackgroundRefused saying why
     */
    fun baseValue(v: Any, kind: BackgroundSettings.Kind, key: String, words: (String) -> String): Setting {
        if (Draw.isDraw(v)) refuse(words, "background_error_base_drawn", key)
        return when (val g = goal(v, kind, allowBase = false, program = "", key = key, words = words)) {
            is Goal.Fixed -> g.setting
            else -> refuse(words, "background_error_base_drawn", key)
        }
    }
}
