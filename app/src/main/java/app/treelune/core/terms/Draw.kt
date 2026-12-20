package app.treelune.core.terms

import org.json.JSONArray
import org.json.JSONObject

/**
 * A value drawn at random (docs/BACKGROUNDS.md, « Who sets the dimensions »): between two bounds,
 * both included, at a step or at the precision of what receives it; or one option among several.
 * A draw is a fact, made once at the moment the place that holds it decides (a program's step
 * when it starts, so at each turn), never a setting: what reads it again to judge reads the draw
 * kept. Stored as `{"between": [10, 30], "step": 5}` or `{"one_of": ["day", "night"]}`.
 */
sealed interface Draw {

    /** A number between [min] and [max], both included, on the grid of [step] from [min]; at the receiver's precision without one. */
    data class Between(val min: Double, val max: Double, val step: Double?) : Draw {
        /** The value [random] picks, at [precision] when no step is set. */
        fun pick(random: java.util.Random, precision: Double): Double {
            val grain = step ?: precision
            val count = Math.floor((max - min) / grain + 1e-9).toLong()
            return min + grain * (if (count <= 0) 0 else Math.floorMod(random.nextLong(), count + 1))
        }

        fun toJson(): JSONObject = JSONObject().put(BETWEEN, JSONArray().put(min).put(max)).apply { step?.let { put(STEP, it) } }
    }

    /** One of [options], each as likely. */
    data class OneOf(val options: List<String>) : Draw {
        fun pick(random: java.util.Random): String = options[random.nextInt(options.size)]

        fun toJson(): JSONObject = JSONObject().put(ONE_OF, JSONArray(options))
    }

    /** Why a draw is refused, in words. */
    class Refused(message: String) : IllegalArgumentException(message)

    companion object {
        const val BETWEEN = "between"
        const val ONE_OF = "one_of"
        const val STEP = "step"

        /** Whether [value] is a draw's stored form. */
        fun isDraw(value: Any?): Boolean = value is JSONObject && (value.has(BETWEEN) || value.has(ONE_OF))

        /**
         * The number draw stored in [value], checked against what receives it: its bounds in order,
         * its step above 0 and no finer than [precision]. @throws Refused saying why
         */
        fun between(value: JSONObject, precision: Double, words: (String) -> String): Between {
            val bounds = value.optJSONArray(BETWEEN)
            if (bounds == null || bounds.length() != 2 || bounds.opt(0) !is Number || bounds.opt(1) !is Number) throw Refused(words("draw_error_bounds").format(value.toString()))
            val min = bounds.getDouble(0)
            val max = bounds.getDouble(1)
            if (min > max) throw Refused(words("draw_error_order").format(min, max))
            val step = if (value.has(STEP)) value.optDouble(STEP, Double.NaN) else null
            if (step != null && (step.isNaN() || step <= 0.0)) throw Refused(words("draw_error_step").format(value.opt(STEP).toString()))
            if (step != null && step < precision - 1e-12) throw Refused(words("draw_error_step_fine").format(step, precision))
            return Between(min, max, step)
        }

        /** The option draw stored in [value], each of its options one of [allowed]. @throws Refused saying why */
        fun oneOf(value: JSONObject, allowed: List<String>, words: (String) -> String): OneOf {
            val array = value.optJSONArray(ONE_OF) ?: throw Refused(words("draw_error_options").format(value.toString()))
            val options = (0 until array.length()).map { array.optString(it) }
            if (options.isEmpty()) throw Refused(words("draw_error_options").format(value.toString()))
            options.firstOrNull { it !in allowed }?.let { throw Refused(words("draw_error_option_unknown").format(it, allowed.joinToString(", "))) }
            return OneOf(options.distinct())
        }

        /**
         * The random source of a draw that must give the same value each time it is read again:
         * a program's [seed], the turn, the step and the setting mixed into one number.
         */
        fun source(seed: Long, vararg parts: Any): java.util.Random {
            var h = seed xor -0x61c8864680b583ebL
            parts.forEach { part ->
                h = (h xor part.hashCode().toLong()) * -0x40a7b892e31b1a47L
                h = h xor (h ushr 29)
            }
            return java.util.Random(h)
        }
    }
}
