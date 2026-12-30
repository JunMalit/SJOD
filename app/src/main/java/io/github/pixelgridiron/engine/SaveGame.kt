package io.github.pixelgridiron.engine

/** The whole career as lines of text, one record per line, fields split by '|'. */
object SaveGame {
    private const val VERSION = 1

    fun write(s: Season): String {
        val out = StringBuilder()
        fun line(vararg f: Any) { out.append(f.joinToString("|")).append('\n') }
        line("SJOD", VERSION, s.team, s.gameDifficulty.name, s.sim.name, s.year, s.stage.name, s.week, s.confidence,
            s.faWave, s.draftSeed, s.nextId, s.offers.joinToString(","), s.draftLog.joinToString(","))
        fun man(where: String, p: Pro) {
            val x = p.player
            line("P", where, p.id, p.name, x.role.name, x.number, x.stats().joinToString(","), x.height, x.skin, x.cleat,
                x.ability?.name ?: "", x.zone?.name ?: "", p.age, p.potential, p.salary, p.years, p.xp, p.weeksOut,
                p.suspended, p.seasons, p.scouted, p.potentialMiss, p.gained)
        }
        for (c in s.clubs) { line("C", c.abbr, c.form); c.men.forEach { man(c.abbr, it) } }
        s.freeAgents.forEach { man("FA", it) }
        s.schedule.forEach { w -> line("W", w.joinToString(";") { "${it.home},${it.away},${it.homeScore},${it.awayScore}" }) }
        s.picks.forEach { line("K", it.year, it.round, it.original, it.owner) }
        s.news.forEach { line("N", it.kind.name, it.title, it.body, it.ours, it.year, it.week) }
        s.history.forEach { line("H", it.year, it.team, it.record, it.finish, it.champion) }
        line("O", s.funds, s.levels.joinToString(","), s.oc?.name ?: "", s.oc?.level ?: 0, s.dc?.name ?: "", s.dc?.level ?: 0)
        s.offer?.let { line("T", it.club, it.playerId, it.year, it.round) }
        return out.toString()
    }

    /** Null if the text isn't a save this version understands. */
    fun read(text: String, injuryScale: () -> Float = { 1f }): Season? = try {
        val lines = text.split('\n').filter { it.isNotEmpty() }.map { it.split('|') }
        val h = lines.first()
        require(h[0] == "SJOD" && h[1].toInt() == VERSION)
        val s = Season(h[2], Difficulty.valueOf(h[3]), SimDifficulty.valueOf(h[4]), injuryScale = injuryScale)
        s.year = h[5].toInt()
        s.stage = Stage.valueOf(h[6])
        s.week = h[7].toInt()
        s.confidence = h[8].toInt()
        s.faWave = h[9].toInt()
        s.draftSeed = h[10].toLong()
        s.nextId = h[11].toInt()
        s.offers = h[12].split(',').filter { it.isNotEmpty() }
        s.draftLog += h[13].split(',').filter { it.isNotEmpty() }
        for (f in lines.drop(1)) when (f[0]) {
            "C" -> s.club(f[1]).form = f[2].toFloat()
            "P" -> {
                val st = f[6].split(',').map { it.toInt() }
                val x = Player(f[5].toInt(), Role.valueOf(f[4]), st[0], st[1], st[2], st[3], st[4], st[5], st[6], 0,
                    f[7].toInt(), f[8].toInt(), f[9].toInt())
                if (f[10].isNotEmpty()) x.ability = Ability.valueOf(f[10])
                if (f[11].isNotEmpty()) x.zone = Zone.valueOf(f[11])
                val p = Pro(x, f[12].toInt(), f[13].toInt())
                p.id = f[2].toInt(); p.name = f[3]
                p.salary = f[14].toFloat(); p.years = f[15].toInt(); p.xp = f[16].toFloat(); p.weeksOut = f[17].toInt()
                p.suspended = f[18].toBoolean(); p.seasons = f[19].toInt(); p.scouted = f[20].toBoolean()
                p.potentialMiss = f[21].toInt(); p.gained = f[22].toInt()
                if (f[1] == "FA") s.freeAgents += p else s.club(f[1]).men += p
            }
            "W" -> s.schedule.add(f.getOrElse(1) { "" }.split(';').map { g ->
                val v = g.split(',')
                Game(v[0], v[1]).also { it.homeScore = v[2].toInt(); it.awayScore = v[3].toInt() }
            })
            "K" -> s.picks += Pick(f[1].toInt(), f[2].toInt(), f[3], f[4])
            "N" -> s.news += Headline(NewsKind.valueOf(f[1]), f[2], f[3], f[4].toBoolean())
                .also { it.year = f[5].toInt(); it.week = f[6].toInt() }
            "O" -> {
                s.funds = f[1].toInt()
                f[2].split(',').forEachIndexed { i, v -> s.levels[i] = v.toInt() }
                if (f[3].isNotEmpty()) s.oc = Coach(f[3], f[4].toInt())
                if (f[5].isNotEmpty()) s.dc = Coach(f[5], f[6].toInt())
            }
            "T" -> s.offer = TradeOffer(f[1], f[2].toInt(), f[3].toInt(), f[4].toInt())
            "H" -> s.history += History(f[1].toInt(), f[2], f[3], f[4], f[5])
        }
        s
    } catch (e: Exception) { null }
}
