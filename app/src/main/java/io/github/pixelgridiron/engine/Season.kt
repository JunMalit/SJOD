package io.github.pixelgridiron.engine

import kotlin.random.Random

/*
 * Season mode groundwork: placeholders with just enough behaviour to preview the screens.
 * [SimDifficulty] is about running the club; how hard the games play is [Difficulty].
 */

/** [help] is how much the front office sim leans your way: 1 is generous, 0 is realistic. */
enum class SimDifficulty(val label: String, val help: Float, val lines: List<String>) {
    ROOKIE("ROOKIE", 1f, listOf("DEEP DRAFTS WHERE YOU NEED THEM.", "FAST PLAYER GROWTH. LITTLE TO MANAGE.")),
    SOPHOMORE("SOPHOMORE", 0.75f, listOf("PLENTY OF HELP FROM THE FRONT OFFICE.", "FEW HEADACHES.")),
    PRO("PRO", 0.5f, listOf("A BIT OF MANAGING.", "MISTAKES ARE EASY TO FIX.")),
    SEASONED("SEASONED", 0.25f, listOf("MONEY AND EGOS START TO MATTER.", "PLAN A YEAR AHEAD.")),
    VETERAN("VETERAN", 0f, listOf("REALISTIC DRAFTS, CONTRACTS,", "BUDGETS AND LOCKER ROOM.")),
    NIGHTMARE("NIGHTMARE", -0.5f, listOf("THE LEAGUE IS OUT TO GET YOU.", "THIN DRAFTS. ANGRY EVERYBODY.")),
}

class Prospect(val role: Role, val overall: Int, val potential: Int, val age: Int, val height: Int) {
    val grade get() = when {
        potential >= 90 -> "A"
        potential >= 82 -> "B"
        potential >= 74 -> "C"
        else -> "D"
    }
}

class DraftPick(val round: Int, val number: Int, val team: String, val prospect: Prospect)

/** A four round mock draft with a new class every time. */
class Draft(private val team: String, sim: SimDifficulty, val needs: List<Role>, private val rng: Random = Random.Default) {
    val order = League.teams.map { it.abbr }.shuffled(rng)
    val board: MutableList<Prospect>
    val picks = mutableListOf<DraftPick>()
    val done get() = picks.size >= order.size * ROUNDS
    val round get() = picks.size / order.size + 1

    init {
        val roles = listOf(Role.QB, Role.RB, Role.WR, Role.WR, Role.TE, Role.OL, Role.OL, Role.OL,
            Role.DL, Role.DL, Role.LB, Role.CB, Role.CB, Role.S)
        board = MutableList(order.size * ROUNDS + 24) { i ->
            // Easier settings stock the positions you need; harder ones leave them thin.
            val wanted = rng.nextFloat() < sim.help * 0.35f
            val role = if (wanted && needs.isNotEmpty()) needs[rng.nextInt(needs.size)] else roles[rng.nextInt(roles.size)]
            val bonus = if (role in needs) (sim.help * 6f).toInt() else -(sim.help * 3f).toInt()
            val overall = (80 - i / 8 + rng.nextInt(9) - 4 + bonus).coerceIn(52, 88)
            Prospect(role, overall, (overall + rng.nextInt(15)).coerceAtMost(99), 21 + rng.nextInt(3),
                70 + rng.nextInt(9))
        }.apply { sortByDescending { it.overall + it.potential } }
        cpuPicks()
    }

    private fun take(p: Prospect) {
        board.remove(p)
        picks.add(DraftPick(round, picks.size + 1, order[picks.size % order.size], p))
    }

    private fun cpuPicks() {
        while (!done && order[picks.size % order.size] != team) take(board[rng.nextInt(4)])
    }

    fun pick(p: Prospect) {
        if (done || p !in board) return
        take(p)
        cpuPicks()
    }

    companion object { const val ROUNDS = 4 }
}

class SeasonGame(val week: Int, val opponent: String?, val home: Boolean) {
    var us: Int? = null
    var them: Int? = null
}

class Season(val team: String, val gameDifficulty: Difficulty, val sim: SimDifficulty, seed: Long = Random.nextLong()) {
    private val rng = Random(seed)
    val rosters = Rosters(seed, team, team)
    val schedule: List<SeasonGame>
    /** Index of the next game. */
    var week = 0
        private set

    init {
        val others = League.teams.map { it.abbr }.filter { it != team }.shuffled(rng).take(17)
        val bye = 5 + rng.nextInt(9)
        schedule = List(18) { i ->
            val opp = if (i == bye) null else others[if (i < bye) i else i - 1]
            SeasonGame(i + 1, opp, rng.nextBoolean())
        }
        // Start a few weeks in so there is history to scroll through.
        repeat(4) { simulateWeek() }
    }

    val record: String get() {
        val played = schedule.filter { it.us != null }
        return "${played.count { it.us!! > it.them!! }}-${played.count { it.us!! < it.them!! }}"
    }

    fun simulateWeek() {
        val g = schedule.getOrNull(week) ?: return
        if (g.opponent != null) {
            fun score() = 7 * rng.nextInt(5) + 3 * rng.nextInt(3)
            var us = score() + (sim.help * 6).toInt()
            val them = score() + 1
            if (us == them) us += 3
            g.us = us.coerceAtLeast(0)
            g.them = them
        }
        week++
    }

    /** The two thinnest positions among the starters. */
    val needs: List<Role> get() = rosters.starters.groupBy { it.role }
        .toList().sortedBy { (_, men) -> men.map { it.overall }.average() }.take(2).map { it.first }
}
