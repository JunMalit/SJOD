package io.github.pixelgridiron.engine

import kotlin.random.Random

private val DEPTH = listOf(
    Role.QB to 2, Role.RB to 2, Role.WR to 5, Role.TE to 2, Role.OL to 7,
    Role.DL to 6, Role.LB to 3, Role.CB to 5, Role.S to 3,
)

private fun startersAt(role: Role) = Rosters.SLOTS.count { it == role }

/**
 * A fresh save: a random league, played up to the last week. You take over a bad club
 * after the old coach was fired, with one game left and nothing to play for but pride.
 */
fun newCareer(team: String, games: Difficulty, sim: SimDifficulty, rng: Random = Random.Default,
              injuryScale: () -> Float = { 1f }): Season {
    val s = Season(team, games, sim, rng, injuryScale)
    for (c in s.clubs) if (c.abbr == team) rebuildingRoster(s, c) else contenderOrNot(s, c)
    for (y in 1..3) for (r in 1..Draft.ROUNDS) for (c in s.clubs) s.picks += Pick(y, r, c.abbr, c.abbr)
    s.newSchedule()
    repeat(Season.REGULAR_WEEKS - 1) { s.simulateWeek() }
    spoil(s)
    // A fresh start for the finale.
    for (p in s.mine.men) { p.weeksOut = 0; p.suspended = false; p.gained = 0 }
    s.news.clear()
    s.confidence = 55
    s.post(NewsKind.DRAMA, "$team FIRES HEAD COACH", "${s.record} WAS NOT GOOD ENOUGH.", true)
    s.post(NewsKind.SIGNING, "YOU ARE THE NEW COACH", "ONE GAME LEFT. THEN THE REBUILD.", true)
    return s
}

private fun contenderOrNot(s: Season, c: Club) {
    val rng = s.rng
    // Some clubs are just better than others.
    val quality = (rng.nextInt(5) + rng.nextInt(5)) - 4
    for ((role, count) in DEPTH) for (i in 0 until count) {
        val starter = i < startersAt(role)
        val overall = (if (starter) 78 - i * 2 else 67) + quality + rng.nextInt(7) + rng.nextInt(7) - 6
        val age = if (starter) 22 + minOf(rng.nextInt(13), rng.nextInt(13)) else 21 + rng.nextInt(8)
        s.join(c, s.create(role, overall.coerceAtMost(91), age))
    }
    // A face of the franchise or two.
    repeat(1 + rng.nextInt(2)) {
        val p = c.starters.filter { it.player.role != Role.OL && it.age <= 30 }.random(rng)
        p.grow((88 + rng.nextInt(8) - p.overall).coerceAtLeast(0), rng)
        p.potential = p.potential.coerceAtLeast(p.overall)
        p.gained = 0
    }
    c.form = (rng.nextFloat() - 0.5f) * 4f
    for (p in c.men) contract(p, rng)
    // Nobody starts over the cap.
    val limit = Season.CAP * 0.97f
    if (c.payroll > limit) { val k = limit / c.payroll; c.men.forEach { it.salary = (it.salary * k).coerceAtLeast(0.9f) } }
}

private fun contract(p: Pro, rng: Random) {
    val rookie = p.age <= 24
    p.salary = Season.market(p.player.role, p.overall, p.age) * if (rookie) 0.35f else 0.85f + rng.nextFloat() * 0.3f
    p.salary = p.salary.coerceAtLeast(0.9f)
    p.years = if (rookie) (25 - p.age).coerceIn(1, 4) else 1 + rng.nextInt(if (p.age >= 30) 2 else 4)
}

/** Thin and cheap nearly everywhere, with a few pieces worth keeping or trading. */
private fun rebuildingRoster(s: Season, c: Club) {
    val rng = s.rng
    for ((role, count) in DEPTH) for (i in 0 until count) {
        val starter = i < startersAt(role)
        val overall = (if (starter) 71 else 63) + rng.nextInt(7) - 3
        val age = if (starter) 23 + rng.nextInt(9) else 22 + rng.nextInt(7)
        s.join(c, s.create(role, overall, age))
    }
    fun best(role: Role, n: Int = 0) = c.men.filter { it.player.role == role }.sortedByDescending { it.overall }[n]
    fun star(p: Pro, overall: Int, age: Int, ceiling: Int, salary: Float, years: Int) {
        p.grow(overall - p.overall, rng)
        p.age = age
        p.seasons = age - 21
        p.potential = ceiling.coerceAtLeast(p.overall)
        p.salary = salary
        p.years = years
        p.gained = 0
    }
    for (p in c.men) { contract(p, rng); p.years = 2 + rng.nextInt(2) }
    val skill = listOf(Role.WR, Role.DL, Role.CB).shuffled(rng)
    // The crown jewel: huge trade value, and his deal is nearly up.
    star(best(skill[0]), 91 + rng.nextInt(3), 26, 95, Season.market(skill[0], 86, 26), 1)
    // A good one locked in, and a young one on the rise.
    star(best(skill[1]), 85 + rng.nextInt(3), 27, 88, Season.market(skill[1], 86, 27), 3)
    star(best(Role.OL), 84 + rng.nextInt(3), 25, 90, Season.market(Role.OL, 78, 25), 2)
    star(best(skill[2]), 79 + rng.nextInt(3), 23, 90, 3.2f, 3)
    // Expiring, and each one a real question.
    star(best(Role.RB), 83 + rng.nextInt(2), 28, 84, 9f, 1)
    star(best(Role.LB), 80 + rng.nextInt(2), 25, 86, 4f, 1)
    star(best(Role.S), 78 + rng.nextInt(2), 31, 79, 11f, 1)
    // The passer: expensive, ordinary and on the way down.
    star(best(Role.QB), 74 + rng.nextInt(2), 32, 76, 34f, 1)
    c.men.filter { it.player.role == Role.OL }.sortedByDescending { it.overall }.drop(2).take(2).forEach { it.years = 1; it.salary += 6f }
    c.men.filter { it.overall < 72 }.shuffled(rng).take(3).forEach { it.years = 1 }
    c.form = -2f
    // Pad the bad contracts so the books are tight until some of them run out.
    val target = Season.CAP * 0.92f
    val dead = c.men.filter { it.years == 1 && it.overall < 76 }
    if (c.payroll < target && dead.isNotEmpty()) {
        val extra = minOf((target - c.payroll) / dead.size, 9f)
        dead.forEach { it.salary += extra }
    }
}

/** Turns wins into narrow losses until the record is as bad as the story says. */
private fun spoil(s: Season) {
    val keep = 2 + s.rng.nextInt(2)
    val wins = (0 until s.week).mapNotNull { s.game(it) }.filter { it.won(s.team) }
    for (g in wins.drop(keep)) {
        val h = g.homeScore
        g.homeScore = g.awayScore
        g.awayScore = h
    }
}
