package io.github.pixelgridiron.engine

import kotlin.math.roundToInt

/*
 * Between seasons: the verdict, ageing, contracts, free agency, the draft and a new schedule.
 * Stages go IN_SEASON -> RESIGN -> FREE_AGENCY -> DRAFT -> IN_SEASON.
 */

/** Yearly price he asks of you. Stars want more to stay with a loser. */
fun Season.asking(p: Pro): Float {
    var price = Season.market(p.player.role, p.overall, p.age) * (1.08f - sim.help * 0.12f)
    if (p.overall >= 86 && record(team).wins < 7) price *= 1.1f
    // On the open market there is always another bidder.
    if (p in freeAgents) price *= if (p.overall >= 82) 1.3f else 1.1f
    return (price.coerceAtLeast(0.9f) * 10).roundToInt() / 10f
}

fun Season.contractYears(p: Pro) = if (p.age <= 26) 4 else if (p.age <= 29) 3 else if (p.age <= 31) 2 else 1

/** Your men whose deals ran out. */
val Season.expiring get() = mine.men.filter { it.years <= 0 }.sortedByDescending { it.overall }

private fun Season.finish(abbr: String): String {
    if (champion == abbr) return "CHAMPIONS"
    val rounds = (Season.REGULAR_WEEKS until schedule.size).filter { i -> schedule[i].any { it.has(abbr) } }
    return if (rounds.isEmpty()) "MISSED THE PLAYOFFS" else "OUT: ${weekName(rounds.last())}"
}

/** The owner weighs the year. Returns lines for the screen. */
private fun Season.verdict() {
    val r = record(team)
    val result = finish(team)
    history.add(History(year, team, r.text, result, champion))
    // Year one is the last coach's mess.
    if (year == 1) {
        post(NewsKind.DRAMA, "THE OWNER WANTS A PLAN", "BUILD A WINNER. YOU HAVE TIME, NOT FOREVER.", true)
        offers = emptyList()
        return
    }
    val expected = goal()
    var change = (r.wins - expected) * 5
    if (result == "CHAMPIONS") change += 40 else if (result.startsWith("OUT")) change += 12
    if (change < 0) change = (change * (1.2f - sim.help * 0.6f)).roundToInt()
    confidence = (confidence + change).coerceIn(0, 100)
    val rivals = clubs.filter { it.abbr != team }.sortedBy { record(it.abbr).wins }
    offers = if (confidence <= 15) {
        post(NewsKind.DRAMA, "$team LETS YOU GO", "OTHER CLUBS ARE CALLING.", true)
        rivals.take(10).shuffled(rng).take(3).map { it.abbr }
    } else if (result == "CHAMPIONS" || r.wins >= 11 || r.wins >= 9 && change >= 20) {
        post(NewsKind.SIGNING, "OTHER CLUBS WANT YOU", "STAY AND BUILD, OR TAKE A NEW CHALLENGE.", true)
        rivals.take(16).shuffled(rng).take(if (result == "CHAMPIONS") 3 else 2).map { it.abbr }
    } else emptyList()
}

/** You were let go and must pick one of the [offers]. */
val Season.fired get() = confidence <= 15 && offers.isNotEmpty()

fun Season.accept(abbr: String) {
    if (abbr !in offers) return
    team = abbr
    confidence = 60
    offers = emptyList()
    // A new building: its facilities and staff, not yours.
    levels.fill(0)
    oc = null
    dc = null
    offer = null
    funds = 16
    post(NewsKind.SIGNING, "YOU TAKE OVER $abbr", "A NEW BUILDING AND NEW PROBLEMS.", true)
}

/** Closes the season: results, birthdays, retirements and expired deals. */
fun Season.endSeason() {
    if (!over || stage != Stage.IN_SEASON) return
    stage = Stage.RESIGN
    offer = null
    awards()
    payDay()
    verdict()
    for (c in clubs) {
        val wins = record(c.abbr).wins
        // Good runs don't last, and bad clubs change things.
        c.form = c.form * 0.5f + (rng.nextFloat() - 0.5f) * 4f + if (wins <= 4) 1.2f else if (wins >= 12) -0.8f else 0f
        if (c.abbr == team) c.form = c.form.coerceAtLeast(-1f)
        val iterator = c.men.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            p.age++
            p.seasons++
            p.gained = 0
            p.weeksOut = 0
            p.suspended = false
            p.years--
            if (p.age >= 33 && rng.nextFloat() < (p.age - 32) * 0.22f) {
                if (c.abbr == team) post(NewsKind.RETIRE, "${who(p)} HANGS IT UP", "HE WAS ${p.age}.", true)
                iterator.remove()
                continue
            }
            progress(p)
        }
    }
    freeAgents.forEach { it.age++; progress(it) }
    freeAgents.removeAll { it.age >= 34 || it.overall < 66 }
    for (c in clubs) if (c.abbr != team) resignOwn(c)
}

/** A summer of getting better or worse. */
private fun Season.progress(p: Pro) {
    val roll = rng.nextFloat()
    var change = when {
        p.age <= 24 -> rng.nextInt(5) - if (roll < 0.1f) 3 else 0
        p.age <= 27 -> rng.nextInt(3)
        p.age <= 29 -> rng.nextInt(3) - 1
        p.age <= 31 -> -rng.nextInt(3)
        else -> -1 - rng.nextInt(3)
    }
    if (p.age <= 25 && roll > 0.93f) change += 4
    if (p.age in 26..29 && roll < 0.07f) change -= 4
    if (change > 0) change = minOf(change, (p.potential - p.overall).coerceAtLeast(0))
    p.grow(change, rng)
    p.gained = 0
    if (p.age >= 29) p.potential = p.overall
    p.potential = p.potential.coerceAtLeast(p.overall)
}

private fun Season.release(c: Club, p: Pro) {
    c.men.remove(p)
    p.years = 0
    freeAgents.add(p)
}

/** A CPU club keeps who is worth it. */
private fun Season.resignOwn(c: Club) {
    for (p in c.men.filter { it.years <= 0 }.sortedByDescending { it.overall }) {
        val price = Season.market(p.player.role, p.overall, p.age)
        val room = Season.CAP - (c.payroll - p.salary)
        val keep = price <= room && (p.overall >= 84 && rng.nextFloat() < 0.95f ||
            p.overall >= 79 && p.age <= 31 && rng.nextFloat() < 0.85f ||
            p.overall >= 68 && p.age <= 30 && rng.nextFloat() < 0.65f)
        if (keep) { p.salary = price; p.years = contractYears(p) } else release(c, p)
    }
}

/** Keeps one of your expiring men. False if the money isn't there. */
fun Season.resign(p: Pro): Boolean {
    val price = asking(p)
    if (p !in mine.men || mine.payroll - p.salary + price > cap) return false
    p.salary = price
    p.years = contractYears(p)
    return true
}

/** Lets a man go. His money comes off the books. */
fun Season.cut(p: Pro): Boolean {
    if (p !in mine.men || mine.men.count { it.player.role == p.player.role } <= 1) return false
    release(mine, p)
    post(NewsKind.SIGNING, "$team RELEASES ${who(p)}", "HE IS A FREE AGENT.", true)
    return true
}

fun Season.startFreeAgency() {
    if (stage != Stage.RESIGN || fired) return
    for (p in expiring) release(mine, p)
    offers = emptyList()
    stage = Stage.FREE_AGENCY
    faWave = 0
    freeAgents.sortByDescending { it.overall }
    // The best are often spoken for before the doors open.
    for (p in freeAgents.filter { it.overall >= 81 }) if (rng.nextFloat() < 0.6f) cpuSigns(p, 1.1f)
}

private fun Season.cpuSigns(p: Pro, premium: Float) {
    val price = (Season.market(p.player.role, p.overall, p.age) * premium).coerceAtLeast(0.9f)
    val c = clubs.filter { c ->
        c.abbr != team && c.men.size < Season.ROSTER_MAX && c.payroll + price <= Season.CAP &&
            (c.men.filter { it.player.role == p.player.role }.map { it.overall }.sortedDescending()
                .getOrNull(Rosters.SLOTS.count { it == p.player.role } - 1) ?: 0) < p.overall
    }.randomOrNull(rng) ?: return
    freeAgents.remove(p)
    p.salary = price
    p.years = contractYears(p)
    join(c, p)
    if (p.overall >= 85) post(NewsKind.SIGNING, "${c.abbr} LANDS ${who(p)}", "A ${p.overall} OVR ADDITION.")
}

/** Some stars won't join a loser at any price. */
fun Season.refuses(p: Pro) = p.overall >= 84 && p.age < 31 && record(team).wins < 7 && (p.id + year) % 3 != 0

fun Season.sign(p: Pro): Boolean {
    if (refuses(p)) return false
    val price = asking(p)
    if (p !in freeAgents || mine.payroll + price > cap || mine.men.size >= Season.ROSTER_MAX) return false
    freeAgents.remove(p)
    p.salary = price
    p.years = contractYears(p)
    join(mine, p)
    post(NewsKind.SIGNING, "$team SIGNS ${who(p)}", "${p.overall} OVR FOR ${p.years} YEAR(S).", true)
    return true
}

/** The other clubs shop. After the third wave comes the draft. */
fun Season.nextWave() {
    if (stage != Stage.FREE_AGENCY) return
    faWave++
    for (p in freeAgents.sortedByDescending { it.overall }.toList()) {
        if (rng.nextFloat() > if (faWave == 1) 0.45f else 0.35f) continue
        cpuSigns(p, 1f - (faWave - 1) * 0.15f)
    }
    if (faWave >= 3) startDraft()
}

private fun Season.startDraft() {
    stage = Stage.DRAFT
    draftSeed = rng.nextLong()
    draftLog.clear()
}

/** Pick owners for a year's draft: worst club first, playoff teams by how far they got. */
fun Season.draftOrder(year: Int): List<String> {
    fun depth(abbr: String) = (Season.REGULAR_WEEKS until schedule.size).count { i -> schedule[i].any { it.has(abbr) } } +
        if (champion == abbr) 1 else 0
    val order = clubs.map { it.abbr }.sortedWith(compareBy<String> { depth(it) }
        .thenBy { record(it).wins }.thenBy { record(it).let { r -> r.points - r.against } })
    return (1..Draft.ROUNDS).flatMap { round ->
        order.map { club -> picks.firstOrNull { it.year == year && it.round == round && it.original == club }?.owner ?: club }
    }
}

/** This year's draft, or a practice one. A saved draft replays your choices. */
fun Season.makeDraft(real: Boolean): Draft {
    val d = Draft(team, sim, needs, real, if (real) kotlin.random.Random(draftSeed) else kotlin.random.Random(rng.nextLong()),
        draftOrder(year), levels[Facility.SCOUTING.ordinal] * 3)
    if (real) for (entry in draftLog) {
        val p = d.board.firstOrNull { it.id == entry.drop(1).toInt() } ?: continue
        if (entry[0] == 'S') d.scout(p) else d.pick(p)
    }
    return d
}

fun Season.prospectName(id: Int) = Names.roll(kotlin.random.Random(draftSeed * 31 + id))

/** Every rookie joins his club and the next season starts. */
fun Season.finishDraft(d: Draft) {
    if (stage != Stage.DRAFT || !d.real || !d.done || d.signed) return
    d.signed = true
    for (pick in d.picks) {
        val r = pick.prospect
        val c = club(pick.team)
        val p = register(Pro(r.player.with(number = freeNumber(c, r.role), rng = rng), r.age, r.potential), prospectName(r.id))
        p.seasons = 0
        p.scouted = r.scouted || pick.team != team
        p.potentialMiss = r.potentialMiss
        p.years = 4
        p.salary = (9.5f - (pick.number - 1) * 0.09f).coerceAtLeast(0.9f)
        join(c, p)
        if (pick.team == team) post(NewsKind.DRAFT, "ROUND ${pick.round}: $team TAKES ${who(p)}",
            "PICK ${pick.number} OVERALL. ${p.overall} OVR ROOKIE.", true)
    }
    startSeason()
}

private fun Season.startSeason() {
    picks.removeAll { it.year <= year }
    val before = clubs.associate { it.abbr to it.rating }
    year++
    offer = null
    for (r in 1..Draft.ROUNDS) for (c in clubs) picks += Pick(year + 2, r, c.abbr, c.abbr)
    for (c in clubs) fillRoster(c)
    if (mine.payroll > cap) {
        val k = cap / mine.payroll
        mine.men.forEach { it.salary = (it.salary * k * 10).toInt() / 10f }
        post(NewsKind.SIGNING, "$team RESTRUCTURES DEALS", "THE BOOKS SQUEEZE UNDER THE CAP.", true)
    }
    newSchedule()
    stage = Stage.IN_SEASON
    powerRankings(before)
}

/** Everyone needs a starter and a backup at each position, and no more than the limit. */
internal fun Season.fillRoster(c: Club) {
    for (role in Role.values()) {
        val need = Rosters.SLOTS.count { it == role } + 1
        while (c.men.count { it.player.role == role } < need) {
            // Only a man the books can carry; otherwise a camp body on the minimum.
            val room = (if (c.abbr == team) cap else Season.CAP) - c.payroll
            val found = freeAgents.filter { it.player.role == role && Season.market(role, it.overall, it.age) <= minOf(room, 8f) }
                .maxByOrNull { it.overall }
            val p = if (found != null) { freeAgents.remove(found); found } else create(role, 62 + rng.nextInt(9), 22 + rng.nextInt(6))
            p.salary = if (found != null) Season.market(role, p.overall, p.age) else 0.9f
            p.years = 1 + rng.nextInt(2)
            join(c, p)
        }
    }
    fun spare() = c.men.filter { p ->
        c.men.count { it.player.role == p.player.role } > Rosters.SLOTS.count { it == p.player.role } + 1
    }.minByOrNull { it.overall * 2 + (it.potential - it.overall) - if (it.seasons == 0) -20 else 0 }
    while (c.men.size > Season.ROSTER_MAX) release(c, spare() ?: break)
    // CPU clubs stay under the cap by cutting their worst value.
    if (c.abbr != team) while (c.payroll > Season.CAP) {
        val cut = c.men.filter { p -> c.men.count { it.player.role == p.player.role } > Rosters.SLOTS.count { it == p.player.role } + 1 }
            .maxByOrNull { it.salary - Season.market(it.player.role, it.overall, it.age) }
        if (cut == null) { c.men.forEach { it.salary *= 0.95f }; continue }
        release(c, cut)
    }
    if (freeAgents.size > 200) { freeAgents.sortByDescending { it.overall }; while (freeAgents.size > 200) freeAgents.removeAt(200) }
}
