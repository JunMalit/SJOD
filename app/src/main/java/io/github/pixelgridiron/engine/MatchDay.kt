package io.github.pixelgridiron.engine

/** The bridge between a season and a game you play yourself. */

/** A copy for game day, with his place on the depth chart. */
private fun Player.at(depth: Int) =
    Player(number, role, spd, str, agi, awr, hnd, tec, tak, depth, height, skin, cleat).also {
        it.ability = ability
        it.zone = zone
    }

/** Your offense against their defense. */
class MatchDay(val opponent: String, val rosters: Rosters, val cpuEdge: Float, private val slots: List<Pro>) {
    /** Men carried off for the day miss some real time. */
    fun settle(s: Season) {
        for (slot in rosters.ruledOut.filter { it < 11 }) slots.getOrNull(slot)?.let { s.hurt(it, 1 + s.rng.nextInt(3)) }
    }
}

fun Season.matchDay(): MatchDay? {
    val g = nextGame ?: return null
    if (over || stage != Stage.IN_SEASON || g.played) return null
    val them = club(g.other(team))
    fun side(c: Club, offense: Boolean): Triple<List<Player>, List<Player>, List<Pro>> {
        val roles = if (offense) Rosters.SLOTS.subList(0, 11) else Rosters.SLOTS.subList(11, 22)
        val pools = Role.values().associateWith { role ->
            c.men.filter { it.player.role == role && it.healthy }.sortedByDescending { it.overall }.toMutableList()
        }
        fun fill(role: Role) = create(role, 60, 23).also { it.player = it.player.with(number = freeNumber(c, role), rng = rng) }
        val first = roles.map { pools.getValue(it).removeFirstOrNull() ?: fill(it) }
        val backups = roles.distinct().flatMap { role ->
            val rest = pools.getValue(role).ifEmpty { mutableListOf(fill(role)) }
            rest.mapIndexed { i, p -> p.player.at(i + 1) }
        }
        return Triple(first.map { it.player.at(0) }, backups, first)
    }
    val us = side(mine, true)
    val cpu = side(them, false)
    val rosters = Rosters(team, them.abbr, us.first + cpu.first, us.second + cpu.second)
    val edge = 1f + (them.offense - mine.defense) * 0.008f + them.form * 0.006f - sim.help * 0.04f
    return MatchDay(them.abbr, rosters, edge, us.third)
}
