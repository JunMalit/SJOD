package io.github.pixelgridiron.engine

import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * Season mode: your squad, the schedule, player growth and the weekly news.
 * Held in memory only for now. [SimDifficulty] is about running the club;
 * how hard the games play is [Difficulty].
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

class SeasonGame(val week: Int, val opponent: String?, val home: Boolean) {
    var us: Int? = null
    var them: Int? = null
}

/** A man under contract. */
class Pro(var player: Player, var age: Int, var potential: Int) {
    var xp = 0f
    var weeksOut = 0
    var suspended = false
    /** Seasons played for us. A rookie's ceiling stays a mystery until he has one. */
    var seasons = 1
    var scouted = true
    /** How wrong the guess at his ceiling is while it is a mystery. */
    var potentialMiss = 0
    /** Overall gained (or lost) since the season began. */
    var gained = 0
    var snaps = 0

    val healthy get() = weeksOut == 0
    val known get() = scouted || seasons > 0
    val shownPotential get() = if (known) potential
        else (potential + potentialMiss).coerceIn(player.overall, 99)
    val status get() = when {
        healthy -> ""
        suspended -> "SUSPENDED $weeksOut WK"
        weeksOut >= SEASON_LONG -> "OUT FOR SEASON"
        else -> "HURT $weeksOut WK"
    }

    fun grow(by: Int, rng: Random) {
        val before = player.overall
        player = player.bumped(by, rng)
        gained += player.overall - before
    }

    companion object { const val SEASON_LONG = 40 }
}

class Season(val team: String, val gameDifficulty: Difficulty, val sim: SimDifficulty, seed: Long = Random.nextLong(),
             /** The injury slider, read every week so changes apply at once. */
             private val injuryScale: () -> Float = { 1f }) {
    private val rng = Random(seed)
    val men = mutableListOf<Pro>()
    var schedule: List<SeasonGame> = emptyList()
        private set
    /** Index of the next game. */
    var week = 0
        private set
    var year = 1
        private set
    /** Newest first. */
    val news = mutableListOf<Headline>()
    val over get() = week >= schedule.size

    init {
        val r = Rosters(seed, team, team)
        for (p in r.starters + r.reserves) {
            val starter = p.depth == 0
            val age = if (starter) 22 + minOf(rng.nextInt(12), rng.nextInt(12)) else 21 + rng.nextInt(9)
            val room = if (age <= 25) 2 + rng.nextInt(9) else rng.nextInt(3)
            men += Pro(p, age, (p.overall + room).coerceAtMost(99))
        }
        newSchedule()
        // Start a few weeks in so there is history to scroll through.
        repeat(4) { simulateWeek() }
    }

    private fun newSchedule() {
        val others = League.teams.map { it.abbr }.filter { it != team }.shuffled(rng).take(17)
        val bye = 5 + rng.nextInt(9)
        schedule = List(18) { i ->
            val opp = if (i == bye) null else others[if (i < bye) i else i - 1]
            SeasonGame(i + 1, opp, rng.nextBoolean())
        }
        week = 0
    }

    val record: String get() {
        val played = schedule.filter { it.us != null }
        return "${played.count { it.us!! > it.them!! }}-${played.count { it.us!! < it.them!! }}"
    }

    // ---- depth chart ----

    private fun slots(role: Role) = Rosters.SLOTS.count { it == role }

    /** The best healthy men, in [Rosters.SLOTS] order. Rookies take jobs by being better. */
    val starters: List<Pro> get() {
        val pools = Role.values().associateWith { role ->
            men.filter { it.player.role == role && it.healthy }.sortedByDescending { it.player.overall }.toMutableList()
        }
        return Rosters.SLOTS.mapNotNull { pools.getValue(it).removeFirstOrNull() }
    }
    val bench: List<Pro> get() {
        val first = starters.toSet()
        return men.filter { it !in first }.sortedWith(compareBy<Pro> { it.player.role }.thenByDescending { it.player.overall })
    }

    /** The two thinnest positions among the starters. */
    val needs: List<Role> get() = starters.groupBy { it.player.role }
        .toList().sortedBy { (_, m) -> m.map { it.player.overall }.average() }.take(2).map { it.first }

    private fun freeNumber(): Int {
        val used = men.map { it.player.number }.toSet()
        return (0..99).filter { it !in used }.randomOrNull(rng) ?: rng.nextInt(100)
    }

    private fun freeAgent(role: Role, target: Int, age: Int): Pro {
        val p = Prospect.roll(0, role, target, rng).player.with(number = freeNumber(), rng = rng)
        return Pro(p, age, (p.overall + if (age <= 25) rng.nextInt(7) else 0).coerceAtMost(99)).also { men += it }
    }

    private fun who(p: Pro) = "${p.player.role} #${p.player.number}"

    // ---- the week ----

    private fun post(items: List<Headline>) {
        items.forEach { it.year = year; it.week = week + 1 }
        // Our own news leads.
        news.addAll(0, items.sortedByDescending { it.ours })
        while (news.size > 120) news.removeAt(news.lastIndex)
    }

    fun simulateWeek() {
        val g = schedule.getOrNull(week) ?: return
        val out = mutableListOf<Headline>()
        heal(out)
        val first = starters
        val big = HashSet<Pro>()
        first.forEach { it.snaps = 0 }
        if (g.opponent != null) {
            val strength = first.map { it.player.overall }.average()
            fun score() = 7 * rng.nextInt(5) + 3 * rng.nextInt(3)
            var us = (score() + sim.help * 6 + (strength - 79) * 0.6).roundToInt().coerceAtLeast(0)
            val them = score() + 1
            if (us == them) us += 3
            g.us = us
            g.them = them
            out += Headline(NewsKind.GAME, "$team ${if (us > them) "BEATS" else "FALLS TO"} ${g.opponent} $us-$them",
                if (us > them) "THE LOCKER ROOM IS LOUD." else "THE FILM ROOM WILL BE QUIET.", true)
            for (p in first) {
                p.snaps = 1
                if (rng.nextFloat() < 0.006f + (p.player.overall - 76).coerceAtLeast(0) * 0.0012f + if (us > them) 0.004f else 0f)
                    big += p
            }
            big.filter { it.player.role != Role.OL }.sortedByDescending { it.player.overall }.take(2).forEach {
                out += Headline(NewsKind.STAR, "${who(it)} TAKES OVER", performance(it.player.role), true)
            }
            injuries(first, out)
        }
        develop(first, big, out)
        frontOffice(out)
        out += LeagueWire.week(team, week, rng)
        post(out)
        week++
    }

    private fun performance(role: Role) = when (role) {
        Role.QB -> "${260 + rng.nextInt(180)} YARDS AND ${2 + rng.nextInt(4)} TOUCHDOWNS."
        Role.RB -> "${110 + rng.nextInt(110)} RUSHING YARDS. NOBODY WANTED TO TACKLE HIM."
        Role.WR, Role.TE -> "${7 + rng.nextInt(6)} CATCHES FOR ${100 + rng.nextInt(100)} YARDS."
        Role.DL -> "${2 + rng.nextInt(3)} SACKS. THE PASSER STILL HEARS FOOTSTEPS."
        Role.LB -> "${11 + rng.nextInt(9)} TACKLES, SIDELINE TO SIDELINE."
        Role.CB, Role.S -> "${1 + rng.nextInt(2)} PICKS. THEY STOPPED THROWING HIS WAY."
        Role.OL -> "NOBODY GOT PAST HIM ALL DAY."
    }

    private fun heal(out: MutableList<Headline>) {
        for (p in men) {
            if (p.healthy || p.weeksOut >= Pro.SEASON_LONG) continue
            if (--p.weeksOut == 0) {
                out += Headline(NewsKind.RETURN, "${who(p)} IS BACK",
                    if (p.suspended) "HE HAS SERVED HIS TIME." else "FULL GO AT PRACTICE.", true)
                p.suspended = false
            }
        }
    }

    private fun injuries(first: List<Pro>, out: MutableList<Headline>) {
        for (p in men) {
            if (!p.healthy) continue
            if (rng.nextFloat() >= (if (p in first) 0.018f else 0.003f) * injuryScale()) continue
            val roll = rng.nextFloat()
            p.weeksOut = when {
                roll < 0.55f -> 2 + rng.nextInt(2)
                roll < 0.85f -> 4 + rng.nextInt(3)
                roll < 0.96f -> 7 + rng.nextInt(5)
                else -> Pro.SEASON_LONG
            }
            // Big injuries can take something from a man for good.
            val lost = if (p.weeksOut >= 7) rng.nextInt(3) else 0
            p.potential = (p.potential - lost).coerceAtLeast(p.player.overall)
            out += Headline(NewsKind.INJURY, "${who(p)} IS HURT", p.status +
                if (lost > 0) ". DOCTORS WORRY ABOUT THE LONG TERM." else ".", true)
        }
    }

    /** Everyone healthy learns; playing and playing well teach more. */
    private fun develop(first: List<Pro>, big: Set<Pro>, out: MutableList<Headline>) {
        for (p in men) {
            if (!p.healthy) continue
            val age = if (p.age <= 24) 1.4f else if (p.age >= 30) 0.5f else 1f
            p.xp += (4f + (if (p in first && p.snaps > 0) 5f else 1f) + if (p in big) 20f else 0f) * age *
                (1f + sim.help * 0.2f)
            // A special week can raise the ceiling itself.
            if (p in big && p.age <= 27 && rng.nextFloat() < (if (p.player.overall >= p.potential) 0.12f else 0.03f)) {
                p.potential = (p.potential + 2 + rng.nextInt(2)).coerceAtMost(99)
                p.grow(1, rng)
                out += Headline(NewsKind.GROWTH, "${who(p)} BREAKS HIS CEILING", "SCOUTS ARE TEARING UP OLD REPORTS.", true)
            }
            while (p.xp >= 100f) {
                p.xp -= 100f
                if (p.player.overall < p.potential) p.grow(1, rng)
            }
        }
    }

    /** Signings, the odd trade and the things that should hardly ever happen. */
    private fun frontOffice(out: MutableList<Headline>) {
        // Cover a position that has run out of bodies.
        for (role in Role.values()) {
            if (men.count { it.player.role == role && it.healthy } >= slots(role)) continue
            val p = freeAgent(role, 64 + rng.nextInt(8), 24 + rng.nextInt(9))
            out += Headline(NewsKind.SIGNING, "$team SIGNS ${who(p)}", "AN EMERGENCY ADDITION. ${p.player.overall} OVR.", true)
        }
        if (week < 9 && rng.nextFloat() < 0.012f) {
            val gone = bench.filter { it.healthy }.randomOrNull(rng)
            if (gone != null) {
                men.remove(gone)
                val p = freeAgent(gone.player.role, gone.player.overall + rng.nextInt(9) - 3, 23 + rng.nextInt(7))
                out += Headline(NewsKind.TRADE, "$team TRADES ${who(gone)} FOR ${who(p)}",
                    "${gone.player.overall} OVR OUT, ${p.player.overall} OVR IN.", true)
            }
        }
        if (rng.nextFloat() < 0.025f) {
            val p = men.filter { it.healthy }.randomOrNull(rng)
            if (p != null) {
                if (rng.nextFloat() < 0.2f) {
                    p.suspended = true
                    p.weeksOut = 2 + rng.nextInt(2)
                    out += Headline(NewsKind.DRAMA, "${who(p)} SUSPENDED", "HE SITS FOR ${p.weeksOut - 1} WEEK(S).", true)
                } else out += Headline(NewsKind.DRAMA, "${who(p)} ${listOf("CALLS OUT THE PLAYBOOK",
                    "IS LATE TO PRACTICE", "ARGUES ON THE SIDELINE", "ASKS FOR A NEW DEAL").random(rng)}",
                    "THE COACHES SAY IT IS HANDLED.", true)
            }
        }
        if (rng.nextFloat() < 0.004f) {
            val p = freeAgent(listOf(Role.QB, Role.WR, Role.DL, Role.LB, Role.S).random(rng), 79 + rng.nextInt(6),
                35 + rng.nextInt(3))
            out += Headline(NewsKind.COMEBACK, "${who(p)} UNRETIRES FOR $team", "ONE LAST RIDE. ${p.player.overall} OVR.", true)
        }
    }

    // ---- offseason ----

    /** Adds your picks to the club. Safe to call twice. */
    fun sign(draft: Draft) {
        if (!draft.real || !draft.done || draft.signed) return
        draft.signed = true
        val out = mutableListOf<Headline>()
        for (pick in draft.picks.filter { it.team == team }) {
            val r = pick.prospect
            val p = Pro(r.player.with(number = freeNumber(), rng = rng), r.age, r.potential)
            p.seasons = 0
            p.scouted = r.scouted
            p.potentialMiss = r.potentialMiss
            men += p
            out += Headline(NewsKind.DRAFT, "ROUND ${pick.round}: $team TAKES ${who(p)}",
                "PICK ${pick.number} OVERALL. ${p.player.overall} OVR ROOKIE.", true)
        }
        post(out)
    }

    fun nextSeason() {
        if (!over) return
        year++
        week = -1
        val out = mutableListOf<Headline>()
        val iterator = men.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            p.age++
            p.seasons++
            p.gained = 0
            p.weeksOut = 0
            p.suspended = false
            if (p.age >= 33 && rng.nextFloat() < (p.age - 32) * 0.2f) {
                out += Headline(NewsKind.RETIRE, "${who(p)} HANGS IT UP", "HE WAS ${p.age}. THANKS FOR THE MEMORIES.", true)
                iterator.remove()
            } else if (p.age >= 30) {
                p.grow(-rng.nextInt(3), rng)
                p.potential = p.player.overall
            }
        }
        // Trim to the roster limit, keeping a backup everywhere.
        while (men.size > ROSTER_LIMIT) {
            val cut = men.filter { p -> men.count { it.player.role == p.player.role } > slots(p.player.role) + 1 }
                .minByOrNull { it.player.overall * 2 + (it.potential - it.player.overall) } ?: break
            men.remove(cut)
        }
        for (role in Role.values()) while (men.count { it.player.role == role } < slots(role) + 1)
            freeAgent(role, 66 + rng.nextInt(8), 22 + rng.nextInt(8))
        post(out)
        newSchedule()
    }

    private companion object { const val ROSTER_LIMIT = 40 }
}
