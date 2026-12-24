package app.treelune.tools.chart

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fitting.FitMethod
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the form does with the line fitted to a layer's points, on the config as it is being
 * written: the layer of a line added beside its points, its method changed, its points gone
 * another way than the ones drawn.
 */
object ChartLines {

    /** The marks that show one value per row, which a line can go through. */
    private val MARKS = setOf(MarkType.POINT, MarkType.LINE, MarkType.BAR, MarkType.TICK).map { it.key }

    /** The place of the fitted line among [layer]'s transforms; null when it draws its rows. */
    fun lineOf(layer: JSONObject): Int? = layer.optJSONArray(ChartKeys.TRANSFORM)?.let { all ->
        (0 until all.length()).firstOrNull { i -> all.optJSONObject(i)?.let { methodOf(it) } != null }
    }

    /** Where [layer]'s own filter stands or would: after the transforms that make its rows, before its line if it draws one. */
    fun filterPlace(layer: JSONObject): Int = lineOf(layer) ?: layer.optJSONArray(ChartKeys.TRANSFORM)?.length() ?: 0

    private fun filterAt(layer: JSONObject): Int? =
        (filterPlace(layer) - 1).takeIf { it >= 0 && layer.getJSONArray(ChartKeys.TRANSFORM).optJSONObject(it)?.has(ChartKeys.FILTER) == true }

    /** The condition on the rows [layer] keeps, those it draws or those its line goes through; null when it keeps them all. */
    fun filterOf(layer: JSONObject): JSONObject? = filterAt(layer)?.let { layer.getJSONArray(ChartKeys.TRANSFORM).getJSONObject(it).optJSONObject(ChartKeys.FILTER) }

    /** [layer] keeping only the rows [condition] holds on, all of them when null. */
    fun withFilter(layer: JSONObject, condition: JSONObject?): JSONObject {
        val next = JSONObject(layer.toString())
        val all = next.optJSONArray(ChartKeys.TRANSFORM)?.let { a -> (0 until a.length()).map { a.get(it) } }.orEmpty()
        val place = filterPlace(next)
        val filter = listOfNotNull(condition?.let { JSONObject().put(ChartKeys.FILTER, JSONObject(it.toString())) })
        val transforms = all.take(filterAt(next) ?: place) + filter + all.drop(place)
        if (transforms.isEmpty()) next.remove(ChartKeys.TRANSFORM) else next.put(ChartKeys.TRANSFORM, JSONArray(transforms))
        return next
    }

    /** The method of the line [transform] is; null for any other transform. */
    fun methodOf(transform: JSONObject): FitMethod? = when {
        transform.has(ChartKeys.LOESS) -> FitMethod.LOESS
        transform.has(ChartKeys.REGRESSION) -> FitMethod.of(transform.optString(ChartKeys.METHOD)) ?: FitMethod.LINEAR
        else -> null
    }

    /** [transform] drawn by [method]: the columns it joins kept, what the other methods alone take gone. */
    fun withMethod(transform: JSONObject, method: FitMethod): JSONObject {
        val column = transform.optString(ChartKeys.REGRESSION).ifEmpty { transform.optString(ChartKeys.LOESS) }
        val next = JSONObject(transform.toString())
        val others = listOf(ChartKeys.REGRESSION, ChartKeys.LOESS, ChartKeys.METHOD) +
            (if (method == FitMethod.LOESS) listOf(ChartKeys.EXTENT, ChartKeys.EXTENT_DATE) else listOf(ChartKeys.BANDWIDTH)) +
            (if (method == FitMethod.POLY) emptyList() else listOf(ChartKeys.ORDER))
        others.forEach { next.remove(it) }
        return if (method == FitMethod.LOESS) next.put(ChartKeys.LOESS, column)
        else next.put(ChartKeys.REGRESSION, column).put(ChartKeys.METHOD, method.key)
    }

    /** Whether a line can be added over [layer], whose rows have [columns]: one value a row, along a quantity or a date. */
    fun takesLine(layer: JSONObject, columns: Map<String, FieldDefinition>): Boolean {
        if (lineOf(layer) != null || layer.optJSONObject(ChartKeys.MARK)?.optString(ChartKeys.TYPE) !in MARKS) return false
        val encoding = layer.optJSONObject(ChartKeys.ENCODING) ?: return false
        val x = encoding.optJSONObject(Channel.X.key) ?: return false
        val y = encoding.optJSONObject(Channel.Y.key) ?: return false
        // Piled values stand elsewhere than at their own height; categories are no places
        if (y.optString(ChartKeys.STACK) in setOf(Stack.ZERO.key, Stack.NORMALIZE.key)) return false
        if (listOf(x, y).any { it.optString(ChartKeys.TYPE) in setOf(Measure.NOMINAL.key, Measure.ORDINAL.key) }) return false
        return columns[x.optString(ChartKeys.FIELD)]?.let(ChartFits::runsAlong) == true && columns[y.optString(ChartKeys.FIELD)]?.let(ChartFits::follows) == true
    }

    /**
     * [root] with a straight line over the layer at [path], a layer of its own after the others
     * of its view: the same rows, the same axes, one line per category the points are colored by,
     * in the points' colors. With the place of the new layer.
     */
    fun withLine(root: JSONObject, path: List<Any>, columns: Map<String, FieldDefinition>, description: String): Pair<JSONObject, Int> {
        val next = JSONObject(root.toString())
        val layers = list(next, path.dropLast(1))
        val points = layers.getJSONObject(path.last() as Int)
        val line = JSONObject(points.toString())
        val from = points.getJSONObject(ChartKeys.ENCODING)
        val x = JSONObject(from.getJSONObject(Channel.X.key).toString())
        val y = JSONObject(from.getJSONObject(Channel.Y.key).toString()).apply { remove(ChartKeys.STACK) }
        val color = from.optJSONObject(Channel.COLOR.key)
        val category = color?.optString(ChartKeys.FIELD)?.takeIf { name ->
            val measure = Measure.entries.firstOrNull { it.key == color.optString(ChartKeys.TYPE) } ?: columns[name]?.let(ChartValues::measureOf)
            measure == Measure.NOMINAL || measure == Measure.ORDINAL
        }
        val lineColor = if (category != null) JSONObject(color.toString()).apply { remove(ChartKeys.CONDITION) }
            else JSONObject().put(ChartKeys.VALUE, color?.optString(ChartKeys.VALUE)?.takeIf { it.isNotEmpty() } ?: ownColor(root, path))
        val fit = JSONObject().put(ChartKeys.REGRESSION, y.getString(ChartKeys.FIELD)).put(ChartKeys.ON, x.getString(ChartKeys.FIELD))
            .put(ChartKeys.METHOD, FitMethod.LINEAR.key)
        category?.let { fit.put(ChartKeys.GROUPBY, JSONArray().put(it)) }
        line.put(ChartKeys.DESCRIPTION, description)
            .put(ChartKeys.TRANSFORM, (line.optJSONArray(ChartKeys.TRANSFORM) ?: JSONArray()).put(fit))
            .put(ChartKeys.MARK, JSONObject().put(ChartKeys.TYPE, MarkType.LINE.key))
            .put(ChartKeys.ENCODING, JSONObject().put(Channel.X.key, x).put(Channel.Y.key, y).put(Channel.COLOR.key, lineColor))
        layers.put(line)
        return next to layers.length() - 1
    }

    /**
     * Whether the line at [path] goes through other rows than the points drawn under it: a layer
     * of its view shows the same two columns of the same source, and none shows the same rows.
     * A line that goes through some of the points drawn, by filters of its own, is not apart.
     */
    fun apartFromPoints(root: JSONObject, path: List<Any>): Boolean {
        val layers = list(root, path.dropLast(1))
        val line = layers.optJSONObject(path.last() as Int) ?: return false
        val points = (0 until layers.length()).mapNotNull { layers.optJSONObject(it) }.filter { layer ->
            lineOf(layer) == null && columnsOf(layer) == columnsOf(line) && sourceOf(layer) == sourceOf(line)
        }
        return points.isNotEmpty() && points.none { drawn -> sameRows(rowsOf(drawn), rowsOf(line)) }
    }

    private fun columnsOf(layer: JSONObject) = listOf(Channel.X, Channel.Y).map { layer.optJSONObject(ChartKeys.ENCODING)?.optJSONObject(it.key)?.optString(ChartKeys.FIELD) }

    /** What a layer reads: a tool's entries, one of its views, or a grid. */
    private fun sourceOf(layer: JSONObject) = layer.optJSONObject(ChartKeys.SELECTION).let { selection ->
        listOf(layer.optString(ChartKeys.SOURCE), selection?.optJSONObject("target")?.optString("id"), selection?.optString("view"))
    }

    /** Whether [line] reads the rows [points] draws, or some of them: its transforms are theirs, but for filters. */
    private fun sameRows(points: Rows, line: Rows) = points.read == line.read &&
        line.transforms.filter { ChartKeys.FILTER !in it || it in points.transforms } == points.transforms

    private data class Rows(val read: List<Any?>, val transforms: List<Map<String, Any?>>)

    /** What decides a layer's rows: its selection, or its step and what its vertical column reads, and its transforms but the line. */
    private fun rowsOf(layer: JSONObject): Rows {
        val y = columnsOf(layer).last()
        val column = layer.optJSONArray(ChartKeys.COLUMNS)?.let { all -> (0 until all.length()).mapNotNull { all.optJSONObject(it) }.firstOrNull { it.optString(ChartKeys.NAME) == y } }
        val transforms = layer.optJSONArray(ChartKeys.TRANSFORM)?.let { all -> (0 until all.length()).mapNotNull { all.optJSONObject(it) }.filter { methodOf(it) == null } }.orEmpty()
        // No filter and an empty list of them are the same rows; the fields kept change none
        val selection = layer.optJSONObject(ChartKeys.SELECTION)?.let { JsonUtils.toMap(it) }?.filter { (key, value) -> key != "fields" && value != emptyList<Any>() }
        return Rows(listOf(selection, layer.optString(ChartKeys.STEP), column?.let { JsonUtils.toMap(it) }), transforms.map { JsonUtils.toMap(it) })
    }

    /** The color the layer at [path] draws in without one of its own: by its place among all the chart's layers. */
    private fun ownColor(root: JSONObject, path: List<Any>): String {
        val before = if (path.size <= 2) 0 else (0 until path[1] as Int).sumOf { view ->
            root.getJSONArray(path[0] as String).optJSONObject(view)?.optJSONArray(ChartKeys.LAYER)?.length() ?: 0
        }
        return ChartSceneBuilder.PALETTE[(before + path.last() as Int) % ChartSceneBuilder.PALETTE.size].name
    }

    private fun list(root: JSONObject, path: List<Any>): JSONArray =
        path.fold(root as Any) { at, step -> if (step is Int) (at as JSONArray).get(step) else (at as JSONObject).get(step as String) } as JSONArray
}
