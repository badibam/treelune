package app.treelune.tools.study

/**
 * The one calculation of a Study tool's cards to offer (docs/TOOLS.md, « Study »), whence the tile,
 * the page and the session all come: at an instant, from what it studies, what the journal says of
 * each card and the config.
 *
 * - Due: a card whose last answer falls due before today ends, or was failed — a failed card not
 *   passed again stays due, the session having brought it back itself.
 * - New: a card never answered, in the order of the new ones, up to what is left of the day's.
 * - The day's limits count cards for the whole tool, whatever the tiles chosen: a card started
 *   today counts against the new ones, a card seen before and answered today against the reviews;
 *   a card failed today and offered again takes nothing more.
 * - A card reported is out of everything until it is corrected.
 * - Sister cards, for the lines of another tool: two directions of one line are never offered the
 *   same day, an answer today in one keeping the others away; among those offered together, the
 *   due before the new, then the directions in their order. The questions of one entry written
 *   here are not sisters: each comes back on its own.
 * - One direction after another: a line's next direction enters once the one before it is acquired
 *   for that line, a stability of [ACQUIRED_DAYS] days at least.
 * - In the manual rhythm (StudyDeck.manual), none of this: every card chosen is offered, whenever
 *   asked, in the order of the new ones, and none is ever due.
 *
 * Pure: the caller reads what is studied and the journal, and gives today's bounds.
 */
object StudyDue {

    /** A card is acquired once its memory holds a week: a stability of 7 days at least. */
    const val ACQUIRED_DAYS = 7.0

    /**
     * A card: one line of the source in one direction, or one question, hole or zone of an entry
     * written in the tool.
     *
     * @property thing The line's id, or the entry's
     * @property part The direction's key, or the id of the question, hole or zone
     */
    data class CardKey(val thing: String, val part: String)

    /**
     * A line of the source, or an entry written here, as the tool reads it.
     *
     * @property values The values of each filter field, by its path, the thing being under each of them
     * @property asks What it makes a card of, in order: the directions whose first front field it
     *   fills, or its questions, holes or zones
     */
    data class Thing(val id: String, val values: Map<String, Set<String>>, val asks: List<String>)

    /**
     * What the journal says of a card.
     *
     * @property first The instant of its first answer
     * @property last Its state after its last answer
     * @property lastRating The rating of its last answer
     * @property answers How many answers it has had
     */
    data class Card(val first: Long, val last: Fsrs.State, val lastRating: Fsrs.Rating, val answers: Int = 1)

    /** Why a card is offered: it falls due, it was never seen, the session asks for more than the day's ([LATER]), or it is asked again at will ([AGAIN], the manual rhythm). */
    enum class Kind { DUE, NEW, LATER, AGAIN }

    /** What a session asks: what is due and new today (every card in the manual rhythm), every card of its tiles, or so many of them at random. */
    enum class Rule { DUE, ALL, RANDOM }

    data class Offered(val key: CardKey, val kind: Kind)

    /**
     * The cards offered at once, in the order a session asks them: the due, the soonest first,
     * then the new in their order.
     */
    data class Offer(val cards: List<Offered>) {
        val due: Int get() = cards.count { it.kind == Kind.DUE }
        val new: Int get() = cards.count { it.kind == Kind.NEW }
    }

    /** Whether [card] comes back before [dayEnd]: it falls due, or was failed. */
    fun isDue(card: Card, dayEnd: Long): Boolean = card.lastRating == Fsrs.Rating.AGAIN || card.last.due < dayEnd

    private fun StudyDeck.Scope.takes(thing: Thing): Boolean =
        values.all { (path, chosen) -> chosen.isEmpty() || thing.values[path].orEmpty().any { it in chosen } }

    /** The parts of [thing] asked in [scope]. */
    private fun StudyDeck.Scope.parts(thing: Thing): List<String> =
        if (directions.isEmpty()) thing.asks else thing.asks.filter { it in directions }

    /**
     * Every card of [scope], whatever the day says, but those [reported]: what a session on the
     * whole, or on some at random, is made of, and any session in the [manual] rhythm.
     */
    fun all(things: List<Thing>, cards: Map<CardKey, Card>, reported: Set<CardKey>, dayEnd: Long, scope: StudyDeck.Scope, manual: Boolean = false): List<Offered> =
        things.filter { scope.takes(it) }.flatMap { thing -> scope.parts(thing).map { CardKey(thing.id, it) } }.filter { it !in reported }.map { key ->
            val card = cards[key]
            Offered(key, if (card == null) Kind.NEW else if (manual) Kind.AGAIN else if (isDue(card, dayEnd)) Kind.DUE else Kind.LATER)
        }

    /** How many of the cards [offered] were passed at their last answer; one never answered is not. */
    fun passed(offered: List<Offered>, cards: Map<CardKey, Card>): Int =
        offered.count { card -> cards[card.key]?.let { it.lastRating != Fsrs.Rating.AGAIN } == true }

    /**
     * The cards to offer in [scope], today being [dayStart] (included) to [dayEnd] (excluded).
     *
     * @param things What is studied, in the order its new cards come
     * @param cards The cards of the journal by key, those of things gone included
     */
    fun offer(
        deck: StudyDeck,
        things: List<Thing>,
        cards: Map<CardKey, Card>,
        reported: Set<CardKey>,
        dayStart: Long,
        dayEnd: Long,
        scope: StudyDeck.Scope = StudyDeck.Scope()
    ): Offer {
        if (deck.manual) return Offer(all(things, cards, reported, dayEnd, scope, manual = true))
        val present = things.map { it.id }.toSet()
        // The day's limits, over the whole tool: only what is still there counts
        val ofToday = cards.filter { (key, card) -> key.thing in present && card.last.reviewedAt >= dayStart }
        val newLeft = (deck.newPerDay - ofToday.count { it.value.first >= dayStart }).coerceAtLeast(0)
        var reviewsLeft = (deck.reviewsPerDay - ofToday.count { it.value.first < dayStart }).coerceAtLeast(0)

        val due = mutableListOf<Pair<Offered, Long>>()
        val new = mutableListOf<Offered>()
        for (thing in things) {
            if (!scope.takes(thing)) continue
            for (part in scope.parts(thing)) {
                val key = CardKey(thing.id, part)
                if (key in reported) continue
                val card = cards[key]
                when {
                    card == null -> if (enters(deck, thing, part, cards)) new += Offered(key, Kind.NEW)
                    isDue(card, dayEnd) -> due += Offered(key, Kind.DUE) to card.last.due
                }
            }
        }

        // One direction a day per line: the one answered today keeps its sisters away
        val chosen = mutableMapOf<String, String>()
        if (deck.readsLines) ofToday.keys.forEach { chosen[it.thing] = it.part }
        fun sisterTaken(key: CardKey) = deck.readsLines && chosen[key.thing]?.let { it != key.part } == true

        val offered = mutableListOf<Offered>()
        for ((card, _) in due.sortedBy { it.second }) {
            if (sisterTaken(card.key)) continue
            // A card answered today and offered again (failed) has taken its place in the limit already
            if (!ofToday.containsKey(card.key)) {
                if (reviewsLeft == 0) continue
                reviewsLeft--
            }
            chosen[card.key.thing] = card.key.part
            offered += card
        }
        var newTaken = 0
        for (card in new) {
            if (newTaken == newLeft) break
            if (sisterTaken(card.key)) continue
            chosen[card.key.thing] = card.key.part
            offered += card
            newTaken++
        }
        return Offer(offered)
    }

    /**
     * Whether [thing]'s new card [part] may enter: always, unless the deck asks one direction after
     * another and the direction before it is not acquired for that line — the one before it the
     * line asks in, a direction whose question it leaves empty making no card.
     */
    private fun enters(deck: StudyDeck, thing: Thing, part: String, cards: Map<CardKey, Card>): Boolean {
        if (!deck.afterAnother) return true
        val before = thing.asks.takeWhile { it != part }.lastOrNull() ?: return true
        val card = cards[CardKey(thing.id, before)] ?: return false
        return card.last.stability >= ACQUIRED_DAYS
    }
}
