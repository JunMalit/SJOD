package io.github.pixelgridiron.engine

import kotlin.math.roundToInt
import kotlin.random.Random

/** One member of a team. Ratings run 50..99, like a certain other football game. */
class Player(
    val number: Int,
    val role: Role,
    val spd: Int,
    val str: Int,
    val agi: Int,
    val awr: Int,
    val hnd: Int,
    /** Position technique: accuracy, routes, blocking, pass rush or coverage. */
    val tec: Int,
    val tak: Int,
    /** 0 is the starter, 1 the first man off the bench. */
    val depth: Int = 0,
    /** Inches. Matters when two men go up for the same ball. */
    val height: Int = 73,
    /** Indexes into the sprite palettes, so no two men look quite alike. */
    val skin: Int = 0,
    val cleat: Int = 0,
) {
    val tier: Tier get() = when {
        overall >= XFACTOR_AT -> Tier.XFACTOR
        overall >= STAR_AT -> Tier.STAR
        else -> Tier.NORMAL
    }
    /** Stars and X factors at skill positions have one. */
    var ability: Ability? = null
    /** X factors only. */
    var zone: Zone? = null
    /** 0 normal, 1 star, 2 X factor. */
    val stars: Int get() = tier.ordinal

    /** The four numbers that matter for his position. */
    fun keyStats(): List<Pair<String, Int>> = when (role) {
        Role.QB -> listOf("SPD" to spd, "THP" to str, "ACC" to tec, "AWR" to awr)
        Role.RB -> listOf("SPD" to spd, "AGI" to agi, "BTK" to str, "CAT" to hnd)
        Role.WR -> listOf("SPD" to spd, "CAT" to hnd, "RTE" to tec, "AGI" to agi)
        Role.TE -> listOf("SPD" to spd, "CAT" to hnd, "BLK" to tec, "STR" to str)
        Role.OL -> listOf("STR" to str, "BLK" to tec, "AGI" to agi, "AWR" to awr)
        Role.DL -> listOf("STR" to str, "PRS" to tec, "TAK" to tak, "SPD" to spd)
        Role.LB -> listOf("SPD" to spd, "TAK" to tak, "AWR" to awr, "STR" to str)
        Role.CB, Role.S -> listOf("SPD" to spd, "COV" to tec, "AWR" to awr, "TAK" to tak)
    }

    val overall: Int get() = keyStats().map { it.second }.average().roundToInt()

    companion object {
        const val STAR_AT = 83
        const val XFACTOR_AT = 90
        const val SKIN_TONES = 6
        const val CLEAT_COLORS = 6
        /** A rating as the 0..1 number the simulation works with. */
        fun unit(rating: Int) = ((rating - 50) / 49f).coerceIn(0f, 1f)
    }
}

/** How good a man is, shown by the style of his number. */
enum class Tier { NORMAL, STAR, XFACTOR }

/** Shown as a cross over a player's head: red, yellow and green. */
enum class Health { FINE, OUT, LIMITED, BACK }

/** What the trainers say about a man who just went down. */
class Injury(val slot: Int, val number: Int, val role: Role, val estimate: String)

/**
 * Both sides of the ball that take the field: your offense and the CPU defense.
 * A slot is a place in the starting 22, in the order [PlaySim] lines them up.
 */
class Rosters(seed: Long) {
    val starters: List<Player>
    private val bench = HashMap<Role, List<Player>>()

    init {
        val rng = Random(seed)
        val used = HashSet<Pair<Boolean, Int>>()
        fun make(role: Role, offense: Boolean, depth: Int, like: Player?, elite: Tier = Tier.NORMAL): Player {
            val range = when (role) {
                Role.QB -> 1..19
                Role.RB -> 20..39
                Role.WR -> if (rng.nextBoolean()) 10..19 else 80..89
                Role.TE -> 80..89
                Role.OL -> 60..79
                Role.DL -> 90..99
                Role.LB -> 40..59
                Role.CB, Role.S -> 20..39
            }
            var n = range.random(rng)
            while (!used.add(offense to n)) n = if (used.size < 60) range.random(rng) else (1..99).random(rng)
            // A backup is the starter minus something: sometimes barely, sometimes comically.
            val drop = when {
                like == null -> 0
                rng.nextFloat() < 0.15f -> 2
                role == Role.QB -> 8 + rng.nextInt(20)
                rng.nextFloat() < 0.1f -> 18 + rng.nextInt(10)
                else -> 4 + rng.nextInt(10)
            }
            fun r(base: Int?) = if (base != null) (base - drop - rng.nextInt(3)).coerceIn(50, 99)
                else when (elite) {
                    Tier.NORMAL -> 55 + (rng.nextInt(26) + rng.nextInt(28)) / 2
                    Tier.STAR -> 84 + rng.nextInt(6)
                    Tier.XFACTOR -> 91 + rng.nextInt(8)
                }
            val height = like?.let { it.height + rng.nextInt(3) - 1 } ?: heights(role).random(rng)
            val p = Player(n, role, r(like?.spd), r(like?.str), r(like?.agi), r(like?.awr),
                r(like?.hnd), r(like?.tec), r(like?.tak), depth, height,
                rng.nextInt(Player.SKIN_TONES), rng.nextInt(Player.CLEAT_COLORS))
            if (p.tier != Tier.NORMAL) p.ability = like?.ability ?: Ability.pool(role).randomOrNull(rng)
            if (p.tier == Tier.XFACTOR) p.zone = Zone.pool(role).randomOrNull(rng)
            return p
        }
        // Each side gets one or two X factors and a few stars. Everyone else is a regular.
        val elite = HashMap<Int, Tier>()
        for (side in listOf(0..10, 11..21)) {
            // Linemen on offense don't get the spotlight.
            val spotlight = side.filter { SLOTS[it] != Role.OL }.shuffled(rng)
            val xCount = 1 + rng.nextInt(2)
            spotlight.take(xCount).forEach { elite[it] = Tier.XFACTOR }
            spotlight.drop(xCount).take(3).forEach { elite[it] = Tier.STAR }
        }
        starters = SLOTS.mapIndexed { i, role -> make(role, i < 11, 0, null, elite[i] ?: Tier.NORMAL) }
        for (role in Role.values()) {
            val slot = SLOTS.indexOf(role)
            val count = if (role == Role.WR || role == Role.OL || role == Role.DL || role == Role.CB) 2 else 1
            bench[role] = (1..count).map { make(role, slot < 11, it, starters[slot]) }
        }
    }

    private val status = Array(SLOTS.size) { Health.FINE }
    private val snapsLeft = IntArray(SLOTS.size)
    /** Comes back at full strength, rather than limited. */
    private val toughedOut = BooleanArray(SLOTS.size)
    private val substitute = arrayOfNulls<Player>(SLOTS.size)
    private val lost = HashSet<Player>()

    private val zones = HashMap<Pair<Boolean, Int>, ZoneState>()

    /** The tracker of whoever is in this slot. */
    fun zoneState(slot: Int): ZoneState = zones.getOrPut((slot < 11) to inSlot(slot).number) { ZoneState() }

    fun health(slot: Int) = status[slot]

    fun starter(slot: Int): Player = starters[slot]

    /** Whoever is actually on the field in this slot. */
    fun inSlot(slot: Int): Player = when (status[slot]) {
        Health.OUT -> substitute[slot]!!
        Health.LIMITED -> limited(starters[slot])
        else -> starters[slot]
    }

    private fun nextUp(role: Role): Player? =
        bench.getValue(role).firstOrNull { it !in lost && it !in substitute }

    /** A man only leaves the game if someone can replace him. */
    fun canInjure(slot: Int) = nextUp(SLOTS[slot]) != null

    fun injure(slot: Int, rng: Random): Injury {
        val role = SLOTS[slot]
        val victim = inSlot(slot)
        val replacement = nextUp(role)!!
        if (status[slot] == Health.OUT) {
            // The backup went down too. He is done for the day.
            lost.add(victim)
            substitute[slot] = replacement
            return Injury(slot, victim.number, role, "INDEFINITE")
        }
        status[slot] = Health.OUT
        substitute[slot] = replacement
        val roll = rng.nextFloat()
        val snaps = when {
            roll < 0.35f -> 1 + rng.nextInt(3)
            roll < 0.70f -> 4 + rng.nextInt(7)
            roll < 0.86f -> 11 + rng.nextInt(12)
            // Some of these never come back.
            else -> if (rng.nextFloat() < 0.2f) 20 + rng.nextInt(15) else NEVER
        }
        snapsLeft[slot] = snaps
        toughedOut[slot] = rng.nextFloat() < if (snaps <= 3) 0.75f else if (snaps <= 10) 0.55f else 0.2f
        // The estimate is only rough.
        val guess = (snaps + rng.nextInt(5) - 2).coerceAtLeast(1)
        val estimate = if (roll >= 0.86f) "INDEFINITE" else if (guess == 1) "1 PLAY" else "$guess PLAYS"
        return Injury(slot, victim.number, role, estimate)
    }

    /** Counts down after a snap (or a rest). Returns news of anyone coming back. */
    fun recover(snaps: Int = 1, except: Int = -1): List<String> {
        val news = mutableListOf<String>()
        for (slot in SLOTS.indices) {
            if (slot == except || status[slot] != Health.OUT || snapsLeft[slot] >= NEVER) continue
            snapsLeft[slot] -= snaps
            if (snapsLeft[slot] > 0) continue
            status[slot] = if (toughedOut[slot]) Health.BACK else Health.LIMITED
            substitute[slot] = null
            val who = "#${starters[slot].number} ${SLOTS[slot].name}"
            news.add(if (toughedOut[slot]) "$who IS BACK!" else "$who IS BACK - LIMITED")
        }
        return news
    }

    /** Hurt players lose a step, but are still better than the man behind them. */
    private fun limited(p: Player): Player {
        val b = bench.getValue(p.role).first()
        fun mid(a: Int, c: Int) = (a + c + 1) / 2
        return Player(p.number, p.role, mid(p.spd, b.spd), mid(p.str, b.str), mid(p.agi, b.agi), mid(p.awr, b.awr),
            mid(p.hnd, b.hnd), mid(p.tec, b.tec), mid(p.tak, b.tak), 0, p.height, p.skin, p.cleat).also {
            if (it.tier != Tier.NORMAL) it.ability = p.ability
            if (it.tier == Tier.XFACTOR) it.zone = p.zone
        }
    }

    companion object {
        private const val NEVER = 10_000
        private fun heights(role: Role) = when (role) {
            Role.QB -> 72..77
            Role.RB -> 68..73
            Role.WR -> 69..76
            Role.TE -> 76..79
            Role.OL -> 75..79
            Role.DL -> 74..78
            Role.LB -> 72..76
            Role.CB -> 69..74
            Role.S -> 70..74
        }
        val SLOTS = listOf(
            Role.QB, Role.RB, Role.WR, Role.WR, Role.WR, Role.TE, Role.OL, Role.OL, Role.OL, Role.OL, Role.OL,
            Role.DL, Role.DL, Role.DL, Role.DL, Role.LB, Role.LB, Role.CB, Role.CB, Role.CB, Role.S, Role.S,
        )
    }
}
