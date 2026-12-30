package app.treelune.core.themes

/**
 * The colors an option of a CHOICE field can carry, by name.
 *
 * A config stores the name, never a color value: each theme decides what a name looks like in
 * each mode (ThemeContract.getTagColor), so a choice keeps its meaning when the user changes
 * theme, mode or hue.
 */
enum class TagColor {
    RED,
    ORANGE,
    YELLOW,
    LIME,
    GREEN,
    TEAL,
    SKY,
    BLUE,
    PURPLE,
    PINK,
    BROWN,
    GREY;

    companion object {
        /** The options of a CHOICE field offering [among], each its name in the user's language and its own swatch. */
        fun options(text: (String) -> String, among: List<TagColor> = entries): List<Map<String, Any>> =
            app.treelune.core.fields.ChoiceSettings.storedOptions(
                among.map { it.name },
                labels = among.associate { it.name to text("tag_color_${it.name.lowercase()}") },
                colors = among.associateBy { it.name }
            )
    }
}

/**
 * The share of a gauge's strong tone its empty part takes, laid over what is under it
 * (ThemeContract.Gauge): pale enough that the filled part reads apart, strong enough that a
 * gauge nearly empty still says its colour.
 */
const val GAUGE_PALE = 0.3f
