package io.github.pixelgridiron.engine

import kotlin.random.Random

/** Stat order used by cards: matches [stats]. */
val STAT_NAMES = listOf("SPEED", "STRENGTH", "AGILITY", "AWARENESS", "HANDS", "TECHNIQUE", "TACKLING")

/** Which of [STAT_NAMES] make up the overall at a position. Mirrors [Player.keyStats]. */
fun keyIndexes(role: Role): IntArray = when (role) {
    Role.QB -> intArrayOf(0, 1, 5, 3)
    Role.RB -> intArrayOf(0, 2, 1, 4)
    Role.WR -> intArrayOf(0, 4, 5, 2)
    Role.TE -> intArrayOf(0, 4, 5, 1)
    Role.OL -> intArrayOf(1, 5, 2, 3)
    Role.DL -> intArrayOf(1, 5, 6, 0)
    Role.LB -> intArrayOf(0, 6, 3, 1)
    Role.CB, Role.S -> intArrayOf(0, 5, 3, 6)
}

fun Player.stats() = intArrayOf(spd, str, agi, awr, hnd, tec, tak)

/** A copy with new ratings or number. Earns an ability or Zone on reaching a new tier. */
fun Player.with(s: IntArray = stats(), number: Int = this.number, rng: Random = Random.Default): Player {
    val p = Player(number, role, s[0], s[1], s[2], s[3], s[4], s[5], s[6], depth, height, skin, cleat)
    if (p.tier != Tier.NORMAL) p.ability = ability ?: Ability.pool(role).randomOrNull(rng)
    if (p.tier == Tier.XFACTOR) p.zone = zone ?: Zone.pool(role).randomOrNull(rng)
    return p
}

/** Moves every key stat by [by], which moves the overall by the same amount. */
fun Player.bumped(by: Int, rng: Random = Random.Default): Player {
    val s = stats()
    for (i in keyIndexes(role)) s[i] = (s[i] + by).coerceIn(50, 99)
    return with(s, rng = rng)
}

/**
 * A rookie. [player] and [potential] are the truth; screens must only show the estimates
 * ([seenOverall], [range], [ceiling]) until the coach spends a scout on him.
 */
class Prospect(val id: Int, val player: Player, val potential: Int, val age: Int, rng: Random) {
    val role get() = player.role
    val height get() = player.height
    var scouted = false
    /** How wrong the scouting report is, per stat, and for the overall (last). Never rerolls. */
    private val miss = IntArray(8) { rng.nextInt(7) - 3 }
    /** How wrong the guess at his ceiling is. */
    val potentialMiss = rng.nextInt(11) - 5

    private fun value(i: Int) = if (i == OVERALL) player.overall else player.stats()[i]

    /** Where he probably is today. The truth is always inside it. */
    fun range(i: Int = OVERALL): IntRange {
        val v = value(i)
        return if (scouted) (v - 1).coerceAtLeast(40)..(v + 1).coerceAtMost(99)
        else (v + miss[i] - 4).coerceAtLeast(40)..(v + miss[i] + 4).coerceAtMost(99)
    }

    /** The upper bound: exact once scouted, a guess before. */
    fun ceiling(i: Int = OVERALL): Int {
        val top = value(i) + (potential - player.overall) + if (scouted) 0 else potentialMiss
        return top.coerceIn((range(i).last + 2).coerceAtMost(99), 99)
    }

    /** The one number on the draft board. */
    val seenOverall get() = if (scouted) player.overall else player.overall + miss[OVERALL]
    val seenPotential get() = ceiling()
    val grade get() = when {
        seenPotential >= 90 -> "A"
        seenPotential >= 82 -> "B"
        seenPotential >= 74 -> "C"
        else -> "D"
    }

    companion object {
        const val OVERALL = 7

        fun roll(id: Int, role: Role, target: Int, rng: Random): Prospect {
            val keys = keyIndexes(role)
            val s = IntArray(7) { i ->
                (if (i in keys) target + rng.nextInt(9) - 4 else target - 10 + rng.nextInt(11)).coerceIn(50, 95)
            }
            val heights = when (role) {
                Role.QB, Role.LB -> 72..77
                Role.RB, Role.CB, Role.S -> 69..74
                Role.WR -> 69..76
                Role.TE, Role.OL, Role.DL -> 74..79
            }
            val p = Player(0, role, s[0], s[1], s[2], s[3], s[4], s[5], s[6], 0, heights.random(rng),
                rng.nextInt(Player.SKIN_TONES), rng.nextInt(Player.CLEAT_COLORS))
            // Most have a bit of room; a few are gems.
            val room = 2 + rng.nextInt(11) + if (rng.nextFloat() < 0.08f) 8 else 0
            return Prospect(id, p, (p.overall + room).coerceAtMost(99), 21 + rng.nextInt(3), rng)
        }
    }
}

class DraftPick(val round: Int, val number: Int, val team: String, val prospect: Prospect)

/** A four round draft. [real] drafts add rookies to your club; the others are practice. */
class Draft(private val team: String, sim: SimDifficulty, val needs: List<Role>, val real: Boolean = false,
            private val rng: Random = Random.Default,
            /** Who owns each pick, first to last. */
            val order: List<String> = League.teams.map { it.abbr }.shuffled(rng).let { r -> List(r.size * ROUNDS) { r[it % r.size] } },
            extraScouts: Int = 0) {
    val board: MutableList<Prospect>
    val picks = mutableListOf<DraftPick>()
    val done get() = picks.size >= order.size
    val round get() = (picks.size / CLUBS + 1).coerceAtMost(ROUNDS)
    var scoutsLeft = 8 + (sim.help * 4f).toInt() + extraScouts
        private set
    /** The rookies have joined the club. */
    var signed = false

    init {
        val roles = listOf(Role.QB, Role.RB, Role.WR, Role.WR, Role.TE, Role.OL, Role.OL, Role.OL,
            Role.DL, Role.DL, Role.LB, Role.CB, Role.CB, Role.S)
        board = MutableList(order.size + 24) { i ->
            // Easier settings stock the positions you need; harder ones leave them thin.
            val wanted = rng.nextFloat() < sim.help * 0.35f
            val role = if (wanted && needs.isNotEmpty()) needs[rng.nextInt(needs.size)] else roles[rng.nextInt(roles.size)]
            val bonus = if (role in needs) (sim.help * 4f).toInt() else -(sim.help * 2f).toInt()
            val target = (74 - i / 8 + rng.nextInt(9) - 4 + bonus).coerceIn(56, 80)
            Prospect.roll(i + 1, role, target, rng)
        }.apply { sortByDescending { it.player.overall + it.potential } }
        cpuPicks()
    }

    fun scout(p: Prospect): Boolean {
        if (scoutsLeft <= 0 || p.scouted || p !in board) return false
        scoutsLeft--
        p.scouted = true
        return true
    }

    private fun take(p: Prospect) {
        board.remove(p)
        picks.add(DraftPick(round, picks.size + 1, order[picks.size], p))
    }

    private fun cpuPicks() {
        while (!done && order[picks.size] != team) take(board[rng.nextInt(4)])
    }

    fun pick(p: Prospect) {
        if (done || p !in board) return
        take(p)
        cpuPicks()
    }

    /** Skips this round: your staff takes the best report that fits a need. Uses no hidden truth. */
    fun autoPick(): Prospect? {
        if (done) return null
        val mine = picks.filter { it.team == team }.map { it.prospect.role }
        val best = board.maxByOrNull {
            it.seenOverall + it.seenPotential + (if (it.role in needs && it.role !in mine) 6 else 0) -
                (if (it.role in mine) 5 else 0)
        } ?: return null
        pick(best)
        return best
    }

    companion object { const val ROUNDS = 4; const val CLUBS = 32 }
}
