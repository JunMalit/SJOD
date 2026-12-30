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

    /** Stamina: mostly the position. Linemen aren't built for long runs. */
    val sta: Int get() {
        val base = when (role) {
            Role.WR, Role.CB -> 87; Role.S -> 84; Role.RB -> 83; Role.LB -> 79; Role.QB -> 77
            Role.TE -> 73; Role.DL -> 63; Role.OL -> 56
        }
        return (base + (agi - 75) / 4 + (number * 7 + str) % 9 - 4).coerceIn(50, 99)
    }
    /** Throw on the run. */
    val tor: Int get() = ((agi + tec) / 2 + (number * 5 + spd) % 11 - 5).coerceIn(50, 99)
    /** Composure: comes with experience, and backups have had little of it. */
    val cmp: Int get() = (awr - 12 + (number * 7 + tec) % 12 * 2 - depth * 12).coerceIn(50, 99)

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
class Rosters private constructor(val home: String, val away: String,
                                  built: Pair<List<Player>, Map<Role, List<Player>>>) {
    constructor(seed: Long, home: String = "KC", away: String = "SF") : this(home, away, build(seed, home, away))
    /** A game between two season rosters: 22 starters and a backup for every position. */
    constructor(home: String, away: String, starters: List<Player>, reserves: List<Player>) :
        this(home, away, starters to reserves.groupBy { it.role })

    val starters: List<Player> = built.first
    private val bench = HashMap<Role, List<Player>>()
    /** Everyone behind the starters. */
    val reserves: List<Player> get() = Role.values().flatMap { bench[it].orEmpty() }
    init { bench.putAll(built.second) }
    /** Slots whose starter was ruled out and never came back. */
    val ruledOut: List<Int> get() = SLOTS.indices.filter { status[it] == Health.OUT && returnAt[it] == NEVER }

    private val status = Array(SLOTS.size) { Health.FINE }
    /** Game clock time, in seconds played, when each hurt man can return. */
    private val returnAt = FloatArray(SLOTS.size)
    /** Seconds of football played, and the length of a quarter. Kept current by the UI. */
    var now = 0f
        private set
    var quarterSeconds = 120
    /** Just back: marked on the field until the next snap. */
    val returning = HashSet<Int>()
    /** Comes back at full strength, rather than limited. */
    private val toughedOut = BooleanArray(SLOTS.size)
    private val substitute = arrayOfNulls<Player>(SLOTS.size)
    private val lost = HashSet<Player>()

    /** Streak per man: positive is heating up, negative is going cold. */
    private val tempers = HashMap<Pair<Boolean, Int>, Int>()
    /** Completions in a row without a bad throw. */
    internal var cleanThrows = 0

    /** 1 on fire, -1 iced, 0 neither. */
    fun mood(slot: Int): Int {
        val t = tempers[(slot < 11) to inSlot(slot).number] ?: 0
        return if (t >= STREAK) 1 else if (t <= -STREAK) -1 else 0
    }

    /** A big play or a failure. One big play thaws an iced man; one failure puts out a fire. */
    fun judge(slot: Int, good: Boolean) {
        val p = inSlot(slot)
        val key = (slot < 11) to p.number
        val t = tempers[key] ?: 0
        tempers[key] = if (good) {
            if (t <= -STREAK) 0 else minOf(maxOf(t, 0) + if (p.ability == Ability.HOT_HAND) 2 else 1, STREAK + 1)
        } else {
            val floor = if (p.ability == Ability.ICE_VEINS) 1 - STREAK else -STREAK - 1
            if (t >= STREAK) 0 else maxOf(minOf(t, 0) - 1, floor)
        }
    }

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

    /** The backup tight end, for two tight end sets, unless he is busy filling in. */
    fun secondTightEnd(): Player? =
        bench.getValue(Role.TE).firstOrNull { it !in lost && it !in substitute }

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
            returnAt[slot] = NEVER
            return Injury(slot, victim.number, role, "RULED OUT FOR GAME")
        }
        status[slot] = Health.OUT
        substitute[slot] = replacement
        returning.remove(slot)
        val roll = rng.nextFloat()
        val q = quarterSeconds.toFloat()
        val away = q * when {
            roll < 0.35f -> 0.15f + rng.nextFloat() * 0.3f
            roll < 0.70f -> 0.5f + rng.nextFloat() * 0.75f
            roll < 0.86f -> 1.25f + rng.nextFloat() * 1.25f
            else -> 0f
        }
        // Some of these never come back.
        val done = roll >= 0.86f && rng.nextFloat() < 0.8f || now + away >= q * 4f
        returnAt[slot] = if (done) NEVER else now + if (away > 0f) away else q * (2.5f + rng.nextFloat())
        toughedOut[slot] = rng.nextFloat() < if (away < q * 0.5f) 0.75f else if (away < q * 1.25f) 0.55f else 0.2f
        // The estimate is only rough.
        val guess = (((returnAt[slot] - now) * (0.85f + rng.nextFloat() * 0.3f) / 5f).roundToInt() * 5).coerceAtLeast(10)
        val estimate = if (done) "RULED OUT FOR GAME" else "${guess / 60}:${(guess % 60).toString().padStart(2, '0')}"
        return Injury(slot, victim.number, role, estimate)
    }

    /** Lets [seconds] of game time pass. Returns news of anyone coming back. */
    fun recover(seconds: Float): List<String> {
        now += seconds
        val news = mutableListOf<String>()
        for (slot in SLOTS.indices) {
            if (status[slot] != Health.OUT || returnAt[slot] > now) continue
            status[slot] = if (toughedOut[slot]) Health.BACK else Health.LIMITED
            substitute[slot] = null
            returning.add(slot)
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
        private const val NEVER = Float.MAX_VALUE
        private const val STREAK = 3

        private fun build(seed: Long, home: String, away: String): Pair<List<Player>, Map<Role, List<Player>>> {
            val offense = unit(seed, League.team(home), true)
            val defense = unit(seed, League.team(away), false)
            return (offense.first + defense.first) to (offense.second + defense.second)
        }

        /** One side of the ball for one club. The same seed always builds the same men. */
        private fun unit(seed: Long, sheet: TeamSheet, offense: Boolean): Pair<List<Player>, Map<Role, List<Player>>> {
            val rng = Random(seed * 31 + sheet.abbr.hashCode() * 2L + if (offense) 0 else 1)
            val roles = if (offense) SLOTS.subList(0, 11) else SLOTS.subList(11, 22)
            val numbers = if (offense) sheet.offense else sheet.defense
            // Some clubs are just better than others this time around.
            val club = rng.nextInt(9) - 4
            val seen = HashMap<Role, Int>()
            val quality = IntArray(11) { i ->
                val rank = seen.getOrDefault(roles[i], 0)
                seen[roles[i]] = rank + 1
                val base = when (roles[i]) {
                    Role.QB -> 80
                    Role.RB -> 80
                    Role.WR -> 85 - rank * 6
                    Role.CB -> 82 - rank * 5
                    Role.TE, Role.S -> 78
                    Role.DL -> 79
                    Role.OL, Role.LB -> 77
                }
                base + club + rng.nextInt(7) + rng.nextInt(7) - 6
            }
            // Depth chart order holds: the number one is never worse than the number two.
            for (role in listOf(Role.WR, Role.CB)) {
                val at = roles.indices.filter { roles[it] == role }
                at.map { quality[it] }.sortedDescending().forEachIndexed { n, q -> quality[at[n]] = q }
            }
            // One or two X factors and a few stars. Linemen on offense don't get the spotlight.
            val ranked = (0..10).filter { roles[it] != Role.OL }.sortedByDescending { quality[it] }
            val xCount = 1 + rng.nextInt(2)
            val tiers = Array(11) { Tier.NORMAL }
            ranked.take(xCount).forEach { tiers[it] = Tier.XFACTOR }
            ranked.drop(xCount).take(3).forEach { tiers[it] = Tier.STAR }

            fun make(role: Role, number: Int, depth: Int, like: Player?, q: Int = 70, tier: Tier = Tier.NORMAL): Player {
                // A backup is the starter minus something: sometimes barely, sometimes comically.
                val drop = when {
                    like == null -> 0
                    rng.nextFloat() < 0.15f -> 2
                    role == Role.QB -> 8 + rng.nextInt(20)
                    rng.nextFloat() < 0.1f -> 18 + rng.nextInt(10)
                    else -> 4 + rng.nextInt(10)
                }
                val target = when (tier) {
                    Tier.XFACTOR -> (q + 9).coerceIn(92, 97)
                    Tier.STAR -> (q + 3).coerceIn(85, 88)
                    Tier.NORMAL -> q.coerceIn(58, 81)
                }
                fun r(base: Int?) = if (base != null) (base - drop - rng.nextInt(3)).coerceIn(50, 99)
                    else (target + rng.nextInt(5) - 2).coerceIn(50, 99)
                val height = like?.let { it.height + rng.nextInt(3) - 1 } ?: heights(role).random(rng)
                val p = Player(number, role, r(like?.spd), r(like?.str), r(like?.agi), r(like?.awr),
                    r(like?.hnd), r(like?.tec), r(like?.tak), depth, height,
                    rng.nextInt(Player.SKIN_TONES), rng.nextInt(Player.CLEAT_COLORS))
                if (p.tier != Tier.NORMAL) p.ability = like?.ability ?: Ability.pool(role).randomOrNull(rng)
                if (p.tier == Tier.XFACTOR) p.zone = Zone.pool(role).randomOrNull(rng)
                return p
            }
            val starters = roles.mapIndexed { i, role -> make(role, numbers[i], 0, null, quality[i], tiers[i]) }
            val spare = if (offense) sheet.offenseBench else sheet.defenseBench
            val spareRoles = if (offense) listOf(Role.QB, Role.RB, Role.WR, Role.WR, Role.TE, Role.OL, Role.OL)
                else listOf(Role.DL, Role.DL, Role.LB, Role.CB, Role.CB, Role.S)
            val count = HashMap<Role, Int>()
            val backups = spareRoles.mapIndexed { i, role ->
                val depth = count.getOrDefault(role, 0) + 1
                count[role] = depth
                make(role, spare[i], depth, starters[roles.indexOf(role)])
            }
            return starters to backups.groupBy { it.role }
        }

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
