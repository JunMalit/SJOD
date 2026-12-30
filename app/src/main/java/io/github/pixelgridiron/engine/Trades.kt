package io.github.pixelgridiron.engine

import kotlin.math.pow

/** Trades: open until week nine and again in the offseason. */
val Season.tradesOpen get() = stage == Stage.RESIGN || stage == Stage.FREE_AGENCY || stage == Stage.IN_SEASON && week < 9

/** What a man is worth on the market: quality most of all, then youth, ceiling and contract. */
fun Season.value(p: Pro): Float {
    val quality = ((p.overall - 60).coerceAtLeast(1) / 10f).toDouble().pow(3.0).toFloat() * 10f
    val age = if (p.age <= 24) 1.3f else if (p.age <= 27) 1.15f else if (p.age <= 29) 0.9f else if (p.age <= 31) 0.6f else 0.35f
    val position = when (p.player.role) {
        Role.QB -> 1.6f; Role.WR, Role.DL, Role.CB -> 1.1f; Role.OL -> 1f; Role.RB, Role.TE -> 0.7f; else -> 0.8f
    }
    val ceiling = (p.shownPotential - p.overall).coerceAtLeast(0) * 2.5f
    val deal = (Season.market(p.player.role, p.overall, p.age) - p.salary) * 0.8f
    val control = if (p.years <= 1) 0.8f else 1f
    return ((quality * position * age + ceiling) * control + deal).coerceAtLeast(1f)
}

fun Season.value(pick: Pick): Float {
    // Where it will probably land, going by how that club looks.
    val strength = clubs.sortedBy { it.rating + it.form }.indexOfFirst { it.abbr == pick.original }
    val spot = (pick.round - 1) * 32 + strength
    val base = 240f * 0.965f.pow(spot) + 6f
    return base * if (pick.year > year) 0.75f else 1f
}

private fun Float.pow(n: Int) = toDouble().pow(n).toFloat()

/** Picks that can still be dealt. */
fun Season.tradablePicks(owner: String) = picks.filter {
    it.owner == owner && it.year <= year + 1 && !(it.year == year && stage == Stage.DRAFT)
}.sortedWith(compareBy<Pick> { it.year }.thenBy { it.round })

/** What they need to get back, compared with what they give. */
fun Season.tradeMargin() = 1.15f - sim.help * 0.12f

/** Why the deal can't happen, or null if both sides agree. */
fun Season.refusal(other: String, give: List<Pro>, givePicks: List<Pick>, get: List<Pro>, getPicks: List<Pick>): String? {
    if (!tradesOpen) return "THE TRADE DEADLINE HAS PASSED."
    if (give.isEmpty() && givePicks.isEmpty() || get.isEmpty() && getPicks.isEmpty()) return "BOTH SIDES MUST SEND SOMETHING."
    val them = club(other)
    val offered = give.sumOf { value(it).toDouble() } + givePicks.sumOf { value(it).toDouble() }
    val asked = get.sumOf { value(it).toDouble() } + getPicks.sumOf { value(it).toDouble() }
    if (offered < asked * tradeMargin()) return if (offered > asked * 0.9f) "CLOSE. SWEETEN IT A LITTLE." else "THEY HANG UP THE PHONE."
    if (them.payroll - get.sumOf { it.salary.toDouble() } + give.sumOf { it.salary.toDouble() } > Season.CAP + 5f)
        return "THEY CAN'T FIT THAT UNDER THEIR CAP."
    if (mine.payroll - give.sumOf { it.salary.toDouble() } + get.sumOf { it.salary.toDouble() } > cap)
        return "YOU CAN'T FIT THAT UNDER YOUR CAP."
    if (mine.men.size - give.size + get.size > Season.ROSTER_MAX) return "YOUR ROSTER IS FULL."
    if (them.men.size - get.size + give.size > Season.ROSTER_MAX + 2) return "THEIR ROSTER IS FULL."
    return null
}

fun Season.trade(other: String, give: List<Pro>, givePicks: List<Pick>, get: List<Pro>, getPicks: List<Pick>): Boolean {
    if (refusal(other, give, givePicks, get, getPicks) != null) return false
    val them = club(other)
    mine.men.removeAll(give.toSet())
    them.men.removeAll(get.toSet())
    give.forEach { join(them, it) }
    get.forEach { join(mine, it) }
    givePicks.forEach { it.owner = other }
    getPicks.forEach { it.owner = team }
    val got = (get.map { who(it) } + getPicks.map { "A ROUND ${it.round} PICK" }).first()
    val gave = (give.map { who(it) } + givePicks.map { "A ROUND ${it.round} PICK" }).first()
    post(NewsKind.TRADE, "$team GETS $got", "$other GETS $gave.", true)
    fillRoster(them)
    fillRoster(mine)
    return true
}
