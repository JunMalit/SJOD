package io.github.pixelgridiron.engine

import kotlin.math.roundToInt

/** Money from the owner, what it buys, the coaching staff, calls from other clubs and the awards. */

enum class Facility(val label: String, val blurb: String) {
    TRAINING("TRAINING ROOM", "YOUR PLAYERS GROW FASTER."),
    MEDICAL("MEDICAL STAFF", "FEWER INJURIES."),
    SCOUTING("SCOUTING DEPT.", "THREE MORE DRAFT SCOUTS A LEVEL."),
}

/** [level] 0 is nobody, 3 is the best in the business. */
class Coach(val name: String, val level: Int) {
    val price get() = level * 6
}

/** "We will give you this pick for that man." */
class TradeOffer(val club: String, val playerId: Int, val year: Int, val round: Int)

const val MAX_LEVEL = 3

fun Season.upgradeCost(f: Facility) = 8 * (levels[f.ordinal] + 1)

fun Season.upgrade(f: Facility): Boolean {
    val cost = upgradeCost(f)
    if (levels[f.ordinal] >= MAX_LEVEL || funds < cost) return false
    funds -= cost
    levels[f.ordinal]++
    return true
}

/** [offense] true is the offensive coordinator. */
fun Season.hire(offense: Boolean, coach: Coach): Boolean {
    if (coach !in candidates(offense) || funds < coach.price) return false
    funds -= coach.price
    if (offense) oc = coach else dc = coach
    return true
}

/** The men on the market this year. The same list all year long. */
fun Season.candidates(offense: Boolean): List<Coach> {
    val rng = kotlin.random.Random(year * 977L + team.hashCode() + if (offense) 1 else 2)
    val taken = setOf(oc?.name, dc?.name)
    return listOf(1, 2, 3).map { Coach(Names.roll(rng), it) }.filter { it.name !in taken }
}

/** Wins the owner expects this year. */
fun Season.goal() = (if (year == 1) 0 else 5 + ((mine.rating - 72) / 2).coerceIn(0, 5) + if (year > 3) 2 else 0)

/** Ticket, shirt and television money left over for you to spend. */
internal fun Season.payDay() {
    val playoffGames = (Season.REGULAR_WEEKS until schedule.size).count { i -> schedule[i].any { it.has(team) } }
    val income = 10 + record(team).wins + playoffGames * 4 + if (champion == team) 10 else 0
    funds = (funds + income + (sim.help * 6).roundToInt()).coerceIn(0, 120)
}

internal fun Season.awards() {
    val winners = clubs.sortedByDescending { record(it.abbr).wins }.take(6)
    val mvp = winners.flatMap { c -> c.starters.filter { it.player.role != Role.OL }.map { c to it } }
        .maxByOrNull { (_, p) -> p.overall + (if (p.player.role == Role.QB) 4 else 0) + rng.nextInt(6) }
    if (mvp != null) post(NewsKind.STAR, "MVP: ${mvp.first.abbr} ${who(mvp.second)}", "THE BEST PLAYER IN THE LEAGUE.",
        mvp.first.abbr == team)
    val rookie = clubs.flatMap { c -> c.men.filter { it.seasons == 0 }.map { c to it } }
        .maxByOrNull { (_, p) -> p.overall + rng.nextInt(5) }
    if (rookie != null) post(NewsKind.DRAFT, "TOP ROOKIE: ${rookie.first.abbr} ${who(rookie.second)}",
        "REMEMBER THE NAME.", rookie.first.abbr == team)
}

/** Now and then somebody rings about one of your men. */
internal fun Season.phone() {
    if (!tradesOpen) { offer = null; return }
    if (offer != null && rng.nextFloat() < 0.6f) return
    offer = null
    if (rng.nextFloat() > 0.18f) return
    val man = mine.men.filter { it.overall >= 76 }.randomOrNull(rng) ?: return
    val buyer = clubs.filter { it.abbr != team && it.payroll + man.salary <= Season.CAP && it.men.size < Season.ROSTER_MAX }
        .randomOrNull(rng) ?: return
    // Their best pick that doesn't overpay.
    val pick = tradablePicks(buyer.abbr).filter { value(it) <= value(man) * 1.05f }.maxByOrNull { value(it) } ?: return
    offer = TradeOffer(buyer.abbr, man.id, pick.year, pick.round)
    post(NewsKind.TRADE, "${buyer.abbr} CALLS ABOUT ${who(man)}", "THEY OFFER A ROUND ${pick.round} PICK. SEE TRADES.", true)
}

/** The man and pick in [offer], if both are still where they were. */
fun Season.offerParts(): Pair<Pro, Pick>? {
    val o = offer ?: return null
    val man = mine.men.firstOrNull { it.id == o.playerId } ?: return null
    val pick = tradablePicks(o.club).firstOrNull { it.year == o.year && it.round == o.round } ?: return null
    return man to pick
}

fun Season.acceptOffer(): Boolean {
    val (man, pick) = offerParts() ?: return false
    val them = club(offer!!.club)
    if (!tradesOpen) return false
    mine.men.remove(man)
    join(them, man)
    pick.owner = team
    post(NewsKind.TRADE, "$team TRADES ${who(man)}", "${them.abbr} SENDS A ROUND ${pick.round} PICK.", true)
    offer = null
    fillRoster(mine)
    fillRoster(them)
    return true
}

/** How the league shifted over the summer. */
internal fun Season.powerRankings(before: Map<String, Int>) {
    val after = clubs.associate { it.abbr to it.rating }
    val best = clubs.sortedByDescending { it.rating + it.form }.take(3).joinToString("  ") { it.abbr }
    val up = after.maxByOrNull { it.value - (before[it.key] ?: it.value) }!!.key
    val down = after.minByOrNull { it.value - (before[it.key] ?: it.value) }!!.key
    post(NewsKind.SIGNING, "$down TAKES A STEP BACK", "AGE AND DEPARTURES CATCH UP.", down == team)
    post(NewsKind.GROWTH, "$up LOOKS MUCH BETTER", "A BUSY SUMMER PAYS OFF.", up == team)
    post(NewsKind.STAR, "PRESEASON FAVORITES", best, false)
}
