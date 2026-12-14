package app.treelune.core.themes

/**
 * What each named colour (TagColor) is in OKLCH, for a theme that derives its colours from a
 * lightness and a chroma common to its palette: its hue, and how far it stands from the common
 * lightness. A name is a colour people know, and each has its own lightness: at one lightness for
 * all, a yellow is a brown. Grey is each palette's own.
 *
 * The themes' benches derive the same (TONES, in each bench/): a change is made in both.
 */
object NamedTones {

    /** A [hue], the lightness it adds to the common one on a light page ([day]) and on a dark one ([night]), its [chroma] as times the common one. */
    private class Tone(val hue: Float, val day: Float, val night: Float, val chroma: Float)

    private val TONES = mapOf(
        TagColor.RED to Tone(25f, 0f, 0.02f, 1.28f),
        TagColor.ORANGE to Tone(55f, 0.12f, 0.10f, 1.2f),
        TagColor.YELLOW to Tone(92f, 0.24f, 0.21f, 1.2f),
        TagColor.LIME to Tone(122f, 0.18f, 0.18f, 1.28f),
        TagColor.GREEN to Tone(145f, 0.02f, 0.06f, 1.15f),
        TagColor.TEAL to Tone(185f, 0.04f, 0.09f, 0.85f),
        TagColor.SKY to Tone(225f, 0.14f, 0.16f, 0.85f),
        TagColor.BLUE to Tone(256f, -0.02f, 0.04f, 1.1f),
        TagColor.PURPLE to Tone(300f, -0.04f, 0.04f, 1.12f),
        TagColor.PINK to Tone(350f, 0.08f, 0.10f, 1.2f),
        TagColor.BROWN to Tone(55f, -0.11f, -0.06f, 0.6f),
    )

    /** The part of its own lightness a colour keeps under which a palette is one of pastels, whose chroma varies less from a colour to another. */
    private const val PASTEL = 0.5f
    private const val PASTEL_CHROMA = 1.22f

    /**
     * [color] in a palette whose colours are around [lightness] and [chroma], on a dark page when
     * [night]; [spread] is the part of its own lightness it keeps: all of it (1) where colours are
     * plain, little where the register is one of pastels.
     */
    fun of(color: TagColor, lightness: Float, chroma: Float, night: Boolean, spread: Float): Lch {
        val tone = TONES.getValue(color)
        val times = if (spread < PASTEL) minOf(PASTEL_CHROMA, tone.chroma * 1.1f) else tone.chroma
        return Lch((lightness + spread * (if (night) tone.night else tone.day)).coerceIn(0.2f, 0.95f), chroma * times, tone.hue)
    }
}
