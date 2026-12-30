package io.github.pixelgridiron.engine

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * Season mode: a whole league of 32 rosters. This file holds the data and the weekly football,
 * Offseason.kt the business between seasons, Trades.kt the deals and SaveGame.kt the save file.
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

/** A man under contract, or looking for one. */
class Pro(var player: Player, var age: Int, var potential: Int) {
    var id = 0
    var name = ""
    /** Millions a year. */
    var salary = 1f
    /** Seasons left, counting this one. */
    var years = 1
    var xp = 0f
    var weeksOut = 0
    var suspended = false
    /** Seasons played. A rookie's ceiling stays a mystery until he has one. */
    var seasons = 1
    var scouted = true
    /** How wrong the guess at his ceiling is while it is a mystery. */
    var potentialMiss = 0
    /** Overall gained (or lost) since the season began. */
    var gained = 0

    val healthy get() = weeksOut == 0
    val known get() = scouted || seasons > 0
    val overall get() = player.overall
    val shownPotential get() = if (known) potential
        else (potential + potentialMiss).coerceIn(player.overall, 99)
    val status get() = when {
        healthy -> ""
        suspended -> "SUSPENDED $weeksOut WK"
        weeksOut >= SEASON_LONG -> "OUT FOR SEASON"
        else -> "HURT $weeksOut WK"
    }
    /** "J. CRANE" */
    val shortName get() = name.split(' ').let { if (it.size > 1) "${it[0].first()}. ${it[1]}" else name }

    fun grow(by: Int, rng: Random) {
        val before = player.overall
        player = player.bumped(by, rng)
        gained += player.overall - before
    }

    companion object { const val SEASON_LONG = 40 }
}

class Club(val abbr: String) {
    val men = mutableListOf<Pro>()
    /** Coaching and chemistry: points a game, drifting from year to year. */
    var form = 0f
    val payroll get() = men.sumOf { it.salary.toDouble() }.toFloat()

    /** The best healthy men, in [Rosters.SLOTS] order. */
    val starters: List<Pro> get() {
        val pools = Role.values().associateWith { role ->
            men.filter { it.player.role == role && it.healthy }.sortedByDescending { it.overall }.toMutableList()
        }
        return Rosters.SLOTS.mapNotNull { pools.getValue(it).removeFirstOrNull() }
    }
    val bench: List<Pro> get() {
        val first = starters.toSet()
        return men.filter { it !in first }.sortedWith(compareBy<Pro> { it.player.role }.thenByDescending { it.overall })
    }

    private fun weighted(list: List<Pro>): Float {
        var sum = 0f
        var weights = 0f
        for (p in list) {
            val w = when (p.player.role) { Role.QB -> 4f; Role.WR, Role.DL, Role.CB -> 1.2f; else -> 1f }
            sum += p.overall * w
            weights += w
        }
        return if (weights == 0f) 60f else sum / weights
    }
    val offense get() = weighted(starters.filter { it.player.role <= Role.OL })
    val defense get() = weighted(starters.filter { it.player.role > Role.OL })
    val rating get() = ((offense + defense) / 2f).roundToInt()
}

class Game(val home: String, val away: String) {
    var homeScore = -1
    var awayScore = -1
    val played get() = homeScore >= 0
    fun has(team: String) = home == team || away == team
    fun other(team: String) = if (home == team) away else home
    fun score(team: String) = if (home == team) homeScore else awayScore
    fun won(team: String) = played && score(team) > score(other(team))
    val winner get() = if (homeScore > awayScore) home else away
    val loser get() = if (homeScore > awayScore) away else home
}

/** A draft pick. [original] sets where it falls; [owner] makes it. */
class Pick(val year: Int, val round: Int, val original: String, var owner: String)

class Record(val team: String, val wins: Int, val losses: Int, val points: Int, val against: Int) {
    val text get() = "$wins-$losses"
}

class History(val year: Int, val team: String, val record: String, val finish: String, val champion: String)

enum class Stage { IN_SEASON, RESIGN, FREE_AGENCY, DRAFT }

class Season(team: String, val gameDifficulty: Difficulty, val sim: SimDifficulty,
             internal val rng: Random = Random.Default,
             /** The injury slider, read every week so changes apply at once. */
             var injuryScale: () -> Float = { 1f }) {
    var team = team
        internal set
    var year = 1
        internal set
    var stage = Stage.IN_SEASON
        internal set
    val clubs: List<Club> = League.teams.map { Club(it.abbr) }
    val freeAgents = mutableListOf<Pro>()
    /** One list per week; playoff rounds are added as they are set. */
    val schedule = mutableListOf<List<Game>>()
    /** Index of the next week. */
    var week = 0
        internal set
    val picks = mutableListOf<Pick>()
    val news = mutableListOf<Headline>()
    val history = mutableListOf<History>()
    /** 0..100: how safe your job is. */
    var confidence = 55
        internal set
    var offers = listOf<String>()
        internal set
    var faWave = 0
        internal set
    var draftSeed = 0L
        internal set
    /** Your draft choices in order, so a saved draft can be replayed. */
    val draftLog = mutableListOf<String>()
    /** Millions to spend on facilities and coordinators. */
    var funds = 16
        internal set
    /** One per [Facility]. */
    val levels = IntArray(Facility.values().size)
    var oc: Coach? = null
        internal set
    var dc: Coach? = null
        internal set
    var offer: TradeOffer? = null
        internal set
    internal var nextId = 1

    fun club(abbr: String) = clubs.first { it.abbr == abbr }
    val mine get() = club(team)
    val men: List<Pro> get() = mine.men
    val starters get() = mine.starters
    val bench get() = mine.bench
    val cap get() = CAP + sim.help.coerceAtLeast(0f) * 15f
    val capRoom get() = cap - mine.payroll

    /** The two thinnest positions among the starters. */
    val needs: List<Role> get() = starters.groupBy { it.player.role }
        .toList().sortedBy { (_, m) -> m.map { it.overall }.average() }.take(2).map { it.first }

    val playoffs get() = week >= REGULAR_WEEKS
    /** The championship has been played. */
    val over get() = schedule.size >= REGULAR_WEEKS + 4 && week >= schedule.size
    val champion get() = if (over) schedule.last().first().winner else ""

    fun game(at: Int, who: String = team) = schedule.getOrNull(at)?.firstOrNull { it.has(who) }
    val nextGame get() = game(week)

    fun weekName(at: Int) = when (at - REGULAR_WEEKS) {
        0 -> "WILD CARD"; 1 -> "DIVISIONAL"; 2 -> "CONF. TITLE"; 3 -> "CHAMPIONSHIP"
        else -> "WEEK ${at + 1}"
    }

    // ---- standings ----

    fun record(abbr: String): Record {
        var w = 0; var l = 0; var f = 0; var a = 0
        for (i in 0 until minOf(schedule.size, REGULAR_WEEKS)) {
            val g = game(i, abbr) ?: continue
            if (!g.played) continue
            if (g.won(abbr)) w++ else l++
            f += g.score(abbr); a += g.score(g.other(abbr))
        }
        return Record(abbr, w, l, f, a)
    }
    val record get() = record(team).text

    /** Best first. Ties on wins go to point difference. */
    fun standings(conference: Int): List<Record> = clubs.filter { conferenceOf(it.abbr) == conference }
        .map { record(it.abbr) }.sortedWith(compareByDescending<Record> { it.wins }
            .thenByDescending { it.points - it.against }.thenBy { it.team })

    fun eliminated(abbr: String): Boolean {
        if (playoffs) return schedule.drop(week).none { w -> w.any { it.has(abbr) } }
        val c = conferenceOf(abbr)
        val left = REGULAR_WEEKS - week
        val best = record(abbr).wins + minOf(left, 17 - record(abbr).wins - record(abbr).losses)
        return standings(c).count { it.team != abbr && it.wins > best } >= SEEDS
    }

    // ---- schedule ----

    internal fun newSchedule() {
        schedule.clear()
        week = 0
        repeat(40) {
            val s = tryBuildSchedule()
            if (s != null) { schedule.addAll(s); return }
        }
        error("no schedule")
    }

    /** 17 games each (six in the division) over 18 weeks, one bye apiece. */
    private fun tryBuildSchedule(): List<List<Game>>? {
        val divisions = DIVISIONS.map { it.shuffled(rng) }.shuffled(rng)
        fun game(a: String, b: String) = if (rng.nextBoolean()) Game(a, b) else Game(b, a)
        val rounds = mutableListOf<List<Game>>()
        val inside = listOf(listOf(0 to 1, 2 to 3), listOf(0 to 2, 1 to 3), listOf(0 to 3, 1 to 2))
        for (pairs in inside) {
            val first = divisions.flatMap { d -> pairs.map { (a, b) -> game(d[a], d[b]) } }
            rounds += first
            rounds += first.map { Game(it.away, it.home) }
        }
        val cross = mutableListOf<List<Game>>()
        val circle = (0..7).toMutableList()
        repeat(7) {
            for (shift in 0..3) cross += (0..3).flatMap { i ->
                val a = divisions[circle[i]]
                val b = divisions[circle[7 - i]]
                (0..3).map { game(a[it], b[(it + shift) % 4]) }
            }
            circle.add(1, circle.removeAt(7))
        }
        rounds += cross.shuffled(rng).take(11)
        val weeks = rounds.shuffled(rng).map { it.toMutableList() }.toMutableList()
        // Move one matching's worth of games from mid season into week 18 to make the byes.
        val late = mutableListOf<Game>()
        val busy = HashSet<String>()
        for ((g, w) in (4..13).flatMap { w -> weeks[w].map { it to w } }.shuffled(rng)) {
            if (g.home in busy || g.away in busy) continue
            busy += g.home; busy += g.away
            late += g
            weeks[w].remove(g)
        }
        if (late.size < 16) return null
        weeks += late
        return weeks
    }

    // ---- the week ----

    internal fun post(kind: NewsKind, title: String, body: String, ours: Boolean = false) {
        val h = Headline(kind, title, body, ours)
        h.year = year
        h.week = if (stage == Stage.IN_SEASON) week + 1 else 0
        news.add(0, h)
        while (news.size > 80) news.removeAt(news.lastIndex)
    }

    /** "QB J. CRANE" */
    fun who(p: Pro) = "${p.player.role} ${p.shortName}"

    private fun noise() = (rng.nextFloat() + rng.nextFloat() + rng.nextFloat() - 1.5f) * 18f

    /** Simulates one game from the ratings. There are no ties. */
    private fun simScore(g: Game) {
        val h = club(g.home)
        val a = club(g.away)
        fun edge(c: Club) = if (c.abbr == team) sim.help * 2f + (oc?.level ?: 0) * 0.6f else 0f
        fun wall(c: Club) = if (c.abbr == team) (dc?.level ?: 0) * 0.6f else 0f
        fun points(off: Club, def: Club, bonus: Float) =
            (21f + (off.offense - def.defense) * 0.75f + off.form + bonus + edge(off) - wall(def) + noise()).roundToInt().coerceIn(0, 52)
                .let { if (it == 1) 0 else it }
        var x = points(h, a, 1.5f)
        var y = points(a, h, 0f)
        if (x == y) if (rng.nextBoolean()) x += 3 else y += 3
        g.homeScore = x
        g.awayScore = y
    }

    /**
     * Plays the next week. [us] and [them] are the score of your game if you played it
     * yourself; otherwise it is simulated with the rest.
     */
    fun simulateWeek(us: Int? = null, them: Int? = null) {
        if (stage != Stage.IN_SEASON || over) return
        heal()
        val games = schedule[week]
        for (g in games) {
            if (g.has(team) && us != null && them != null) {
                g.homeScore = if (g.home == team) us else them
                g.awayScore = if (g.home == team) them else us
            } else simScore(g)
        }
        val g = games.firstOrNull { it.has(team) }
        if (g != null) {
            val won = g.won(team)
            post(NewsKind.GAME, "$team ${if (won) "BEATS" else "FALLS TO"} ${g.other(team)} " +
                "${g.score(team)}-${g.score(g.other(team))}",
                if (won) "THE LOCKER ROOM IS LOUD." else "THE FILM ROOM WILL BE QUIET.", true)
        }
        for (c in clubs) {
            val playing = games.firstOrNull { it.has(c.abbr) } ?: continue
            develop(c, playing.won(c.abbr))
            injuries(c)
        }
        events()
        phone()
        if (week == schedule.lastIndex && week >= REGULAR_WEEKS + 3) {
            val last = games.first()
            post(NewsKind.STAR, "${last.winner} ARE CHAMPIONS", "THEY BEAT ${last.loser} ${last.score(last.winner)}-" +
                "${last.score(last.loser)}.", last.winner == team)
        }
        week++
        if (week >= REGULAR_WEEKS && week == schedule.size && week < REGULAR_WEEKS + 4) nextPlayoffRound()
    }

    private fun nextPlayoffRound() {
        val round = week - REGULAR_WEEKS
        if (round == 3) {
            val (a, b) = schedule.last().map { it.winner }
            schedule.add(listOf(Game(a, b)))
            return
        }
        val games = mutableListOf<Game>()
        for (conference in 0..1) {
            val seeds = standings(conference).take(SEEDS).map { it.team }
            var alive = seeds
            for (i in REGULAR_WEEKS until week) {
                val losers = schedule[i].map { it.loser }.toSet()
                alive = alive.filter { it !in losers }
            }
            // The top seed rests the first week.
            val field = if (round == 0) alive.drop(1) else alive
            for (i in 0 until field.size / 2) games += Game(field[i], field[field.size - 1 - i])
        }
        schedule.add(games)
        if (round == 0 && games.any { it.has(team) })
            post(NewsKind.STAR, "$team IS IN THE PLAYOFFS", "WIN OR GO HOME.", true)
    }

    private fun heal() {
        for (c in clubs) for (p in c.men) {
            if (p.healthy || p.weeksOut >= Pro.SEASON_LONG) continue
            if (--p.weeksOut == 0) {
                if (c.abbr == team) post(NewsKind.RETURN, "${who(p)} IS BACK",
                    if (p.suspended) "HE HAS SERVED HIS TIME." else "FULL GO AT PRACTICE.", true)
                p.suspended = false
            }
        }
    }

    /** You saw him get carried off in a game you played. */
    fun hurt(p: Pro, weeks: Int) {
        p.weeksOut = weeks + 1
        post(NewsKind.INJURY, "${who(p)} IS HURT", "EXPECTED TO MISS $weeks WEEK(S).", true)
    }

    private fun injuries(c: Club) {
        val first = c.starters.toHashSet()
        val ours = c.abbr == team
        val care = if (ours) (1f - sim.help * 0.25f) * (1f - levels[Facility.MEDICAL.ordinal] * 0.14f) else 1f
        for (p in c.men) {
            if (!p.healthy) continue
            if (rng.nextFloat() >= (if (p in first) 0.014f else 0.003f) * injuryScale() * care) continue
            val roll = rng.nextFloat()
            p.weeksOut = when {
                roll < 0.55f -> 2 + rng.nextInt(2)
                roll < 0.85f -> 4 + rng.nextInt(3)
                roll < 0.96f -> 7 + rng.nextInt(5)
                else -> Pro.SEASON_LONG
            }
            // Big injuries can take something from a man for good.
            val lost = if (p.weeksOut >= 7) rng.nextInt(3) else 0
            p.potential = (p.potential - lost).coerceAtLeast(p.overall)
            if (ours) post(NewsKind.INJURY, "${who(p)} IS HURT", p.status +
                if (lost > 0) ". DOCTORS WORRY ABOUT THE LONG TERM." else ".", true)
            else if (p.overall >= 87) post(NewsKind.INJURY, "${c.abbr} LOSES ${who(p)}", p.status + ".")
        }
    }

    /** Everyone healthy learns; playing and winning teach more. */
    private fun develop(c: Club, won: Boolean) {
        val first = c.starters.toHashSet()
        val help = if (c.abbr == team) 1f + sim.help * 0.2f + levels[Facility.TRAINING.ordinal] * 0.15f else 1f
        for (p in c.men) {
            if (!p.healthy) continue
            val age = if (p.age <= 24) 1.4f else if (p.age >= 30) 0.4f else 1f
            val coach = if (c.abbr != team) null else if (p.player.role <= Role.OL) oc else dc
            p.xp += (2f + (if (p in first) 4f else 1f) + if (won) 1f else 0f) * age * help * (1f + (coach?.level ?: 0) * 0.08f)
            while (p.xp >= 100f) {
                p.xp -= 100f
                if (p.overall < p.potential) p.grow(1, rng)
            }
        }
    }

    /** The random happenings. A small pool for now. */
    private fun events() {
        val ours = mine.starters
        if (rng.nextFloat() < 0.35f) {
            val p = ours.filter { it.player.role != Role.OL }.randomOrNull(rng)
            val g = game(week)
            if (p != null && g != null && g.won(team)) post(NewsKind.STAR, "${who(p)} TAKES OVER",
                when (p.player.role) {
                    Role.QB -> "${260 + rng.nextInt(180)} YARDS AND ${2 + rng.nextInt(4)} TOUCHDOWNS."
                    Role.RB -> "${110 + rng.nextInt(110)} RUSHING YARDS."
                    Role.WR, Role.TE -> "${7 + rng.nextInt(6)} CATCHES FOR ${100 + rng.nextInt(100)} YARDS."
                    Role.DL -> "${2 + rng.nextInt(3)} SACKS."
                    Role.LB -> "${11 + rng.nextInt(9)} TACKLES, SIDELINE TO SIDELINE."
                    else -> "${1 + rng.nextInt(2)} PICKS. THEY STOPPED THROWING HIS WAY."
                }, true)
        }
        if (rng.nextFloat() < 0.05f) {
            val young = ours.filter { it.age <= 25 }.randomOrNull(rng)
            if (young != null) {
                young.potential = (young.potential + 2 + rng.nextInt(2)).coerceAtMost(99)
                young.grow(1, rng)
                post(NewsKind.GROWTH, "${who(young)} BREAKS OUT", "SCOUTS ARE TEARING UP OLD REPORTS.", true)
            }
        }
        if (rng.nextFloat() < 0.07f) {
            val p = mine.men.filter { it.healthy }.randomOrNull(rng)
            if (p != null) {
                if (rng.nextFloat() < 0.12f) {
                    p.suspended = true
                    p.weeksOut = 2 + rng.nextInt(2)
                    post(NewsKind.DRAMA, "${who(p)} SUSPENDED", "HE SITS FOR ${p.weeksOut - 1} WEEK(S).", true)
                } else post(NewsKind.DRAMA, "${who(p)} ${listOf("CALLS OUT THE PLAYBOOK", "IS LATE TO PRACTICE",
                    "ARGUES ON THE SIDELINE", "POSTS AT 3 AM", "WANTS THE BALL MORE").random(rng)}",
                    "THE COACHES SAY IT IS HANDLED.", true)
            }
        }
        if (rng.nextFloat() < 0.3f) {
            val c = clubs.filter { it.abbr != team }.random(rng)
            val p = c.starters.maxByOrNull { it.overall + rng.nextInt(12) }
            if (p != null) post(NewsKind.STAR, "${c.abbr} ${who(p)} IS ON A TEAR", "THE LEAGUE IS TAKING NOTICE.")
        }
    }

    // ---- making men ----

    internal fun register(p: Pro, name: String = Names.roll(rng)): Pro {
        p.id = nextId++
        if (p.name.isEmpty()) p.name = name
        return p
    }

    internal fun freeNumber(c: Club, role: Role): Int {
        val used = c.men.map { it.player.number }.toSet()
        val usual = when (role) {
            Role.QB -> 1..19
            Role.RB -> 20..39
            Role.WR -> 10..19
            Role.TE -> 80..89
            Role.OL -> 60..79
            Role.DL -> 90..99
            Role.LB -> 40..59
            Role.CB, Role.S -> 20..39
        }
        return usual.filter { it !in used }.randomOrNull(rng) ?: (0..99).filter { it !in used }.random(rng)
    }

    /** A new man of the given overall. */
    internal fun create(role: Role, overall: Int, age: Int, ceiling: Int? = null): Pro {
        val target = overall.coerceIn(56, 97)
        var player = Prospect.roll(0, role, target.coerceAtMost(92), rng).player
        player = player.bumped(target - player.overall, rng)
        val room = if (age <= 25) 2 + rng.nextInt(9) else rng.nextInt(2)
        val p = Pro(player, age, (ceiling ?: (player.overall + room)).coerceIn(player.overall, 99))
        p.seasons = (age - 21).coerceAtLeast(1)
        return register(p)
    }

    internal fun join(c: Club, p: Pro) {
        if (c.men.any { it.player.number == p.player.number }) p.player = p.player.with(number = freeNumber(c, p.player.role), rng = rng)
        c.men += p
    }

    companion object {
        const val CAP = 300f
        const val REGULAR_WEEKS = 18
        const val SEEDS = 7
        const val ROSTER_MAX = 42
        val DIVISIONS = listOf(
            listOf("BUF", "MIA", "NE", "NYJ"), listOf("BAL", "CIN", "CLE", "PIT"),
            listOf("HOU", "IND", "JAX", "TEN"), listOf("DEN", "KC", "LV", "LAC"),
            listOf("DAL", "NYG", "PHI", "WAS"), listOf("CHI", "DET", "GB", "MIN"),
            listOf("ATL", "CAR", "NO", "TB"), listOf("ARI", "LAR", "SF", "SEA"),
        )
        val DIVISION_NAMES = listOf("AFC EAST", "AFC NORTH", "AFC SOUTH", "AFC WEST",
            "NFC EAST", "NFC NORTH", "NFC SOUTH", "NFC WEST")
        val CONFERENCES = listOf("AFC", "NFC")
        fun conferenceOf(abbr: String) = DIVISIONS.indexOfFirst { abbr in it } / 4

        /** What a man of this kind is worth a year, in millions. */
        fun market(role: Role, overall: Int, age: Int): Float {
            val position = when (role) {
                Role.QB -> 1.3f; Role.DL -> 1f; Role.WR -> 0.95f; Role.CB -> 0.9f; Role.OL -> 0.8f
                Role.LB, Role.S -> 0.65f; Role.TE -> 0.6f; Role.RB -> 0.55f
            }
            val quality = ((overall - 62).coerceAtLeast(0) / 35f).toDouble().pow(2.4).toFloat()
            val years = if (age > 33) 0.6f else if (age > 30) 0.8f else 1f
            return ((0.9f + quality * 55f * position) * years * 10).roundToInt() / 10f
        }
    }
}
