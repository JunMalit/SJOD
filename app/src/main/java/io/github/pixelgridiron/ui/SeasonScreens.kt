package io.github.pixelgridiron.ui

import android.graphics.Canvas
import io.github.pixelgridiron.engine.Difficulty
import io.github.pixelgridiron.engine.Draft
import io.github.pixelgridiron.engine.NewsKind
import io.github.pixelgridiron.engine.Pro
import io.github.pixelgridiron.engine.STAT_NAMES
import io.github.pixelgridiron.engine.keyIndexes
import io.github.pixelgridiron.engine.stats
import io.github.pixelgridiron.engine.League
import io.github.pixelgridiron.engine.Prospect
import io.github.pixelgridiron.engine.Role
import io.github.pixelgridiron.engine.Season
import io.github.pixelgridiron.engine.SeasonGame
import io.github.pixelgridiron.engine.SimDifficulty
import io.github.pixelgridiron.engine.Tier

typealias AddButton = (c: Canvas, cx: Int, y: Int, w: Int, label: String, h: Int, action: () -> Unit) -> Unit

private enum class Page { PREVIEW, GAME_LEVEL, SIM_LEVEL, TEAM, HUB, ROSTER, PLAYER, OFFICE, STUB, DRAFT, PROSPECT, RESULTS, NEWS, TODO }

/** Every season mode screen. Held in memory only. */
class SeasonScreens(private val renderer: Renderer, private val button: AddButton,
                    private val injuryScale: () -> Float, private val exit: () -> Unit) {
    private var page = Page.PREVIEW
    private var made: Season? = null
    private val season: Season get() = made
        ?: Season("KC", gameLevel, simLevel, injuryScale = injuryScale).also { made = it }
    private var gameLevel = Difficulty.NORMAL
    private var simLevel = SimDifficulty.PRO
    private var secretTaps = 0
    private var teamPick = 0
    private var scroll: Float? = null
    private var tab = 0
    private var benchPage = 0
    private var player: Pro? = null
    private var note = ""
    private var stub = 0
    private var draft: Draft? = null
    private var resultRound = 1
    private var resultPage = 0
    private var boardPage = 0
    private var sortBy = 0
    private var roleFilter: Role? = null
    private var gradeFilter = 0
    private var chosen: Prospect? = null
    private var newsPage = 0
    private var todoPage = 0

    private val w get() = renderer.width
    private val mid get() = renderer.width / 2

    fun open() { page = Page.PREVIEW }

    private fun go(to: Page) { page = to; note = "" }

    /** Returns false when already on the first page. */
    fun back(): Boolean {
        when (page) {
            Page.PREVIEW -> return false
            Page.PLAYER -> go(Page.ROSTER)
            Page.STUB -> go(Page.OFFICE)
            Page.RESULTS, Page.PROSPECT -> go(Page.DRAFT)
            Page.ROSTER, Page.OFFICE, Page.DRAFT, Page.NEWS -> go(Page.HUB)
            Page.SIM_LEVEL -> go(Page.GAME_LEVEL)
            Page.TEAM -> go(Page.SIM_LEVEL)
            else -> go(Page.PREVIEW)
        }
        return true
    }

    fun drag(dx: Float) {
        if (page == Page.HUB) scroll = scroll?.minus(dx)
    }

    private fun text(c: Canvas, s: String, x: Int, y: Int, color: Int = CREAM, scale: Int = 1) =
        PixelFont.draw(c, renderer.paint, s, x, y, color, scale)

    private fun center(c: Canvas, s: String, y: Int, color: Int = CREAM, scale: Int = 1, x: Int = mid) =
        PixelFont.centered(c, renderer.paint, s, x, y, color, scale)

    private fun btn(c: Canvas, cx: Int, y: Int, width: Int, label: String, h: Int = 16, action: () -> Unit) =
        button(c, cx, y, width, label, h, action)

    fun draw(c: Canvas) {
        renderer.fill(c, 0, 0, w, 200, NAVY)
        when (page) {
            Page.PREVIEW -> preview(c)
            Page.GAME_LEVEL -> {
                center(c, "FIRST: HOW HARD ARE THE GAMES?", 20, GOLD)
                Difficulty.values().forEachIndexed { i, d ->
                    btn(c, mid, 46 + i * 30, 140, d.name, 22) { gameLevel = d; go(Page.SIM_LEVEL) }
                }
                btn(c, mid, 176, 80, "BACK") { back() }
            }
            Page.SIM_LEVEL -> simPage(c)
            Page.TEAM -> {
                center(c, "PICK YOUR CLUB", 20, GOLD, 2)
                val abbr = League.teams[teamPick].abbr
                val team = uniform(abbr)
                renderer.fill(c, mid - 31, 60, 62, 30, team.jersey)
                renderer.fill(c, mid - 31, 90, 62, 8, team.helmet)
                center(c, abbr, 70, CREAM, 2)
                val n = League.teams.size
                btn(c, mid - 60, 68, 26, "<", 20) { teamPick = (teamPick + n - 1) % n }
                btn(c, mid + 60, 68, 26, ">", 20) { teamPick = (teamPick + 1) % n }
                btn(c, mid, 120, 130, "START SEASON", 22) {
                    made = Season(abbr, gameLevel, simLevel, injuryScale = injuryScale)
                    draft = null
                    scroll = null
                    go(Page.HUB)
                }
                btn(c, mid, 176, 80, "BACK") { back() }
            }
            Page.HUB -> hub(c)
            Page.ROSTER -> roster(c)
            Page.PLAYER -> playerPage(c)
            Page.OFFICE -> {
                center(c, "${season.team} FRONT OFFICE", 6, GOLD, 2)
                STUBS.forEachIndexed { i, s ->
                    btn(c, mid + if (i % 2 == 0) -72 else 72, 30 + i / 2 * 32, 136, s.first, 26) { stub = i; go(Page.STUB) }
                }
                btn(c, mid, 176, 80, "BACK") { back() }
            }
            Page.STUB -> {
                val (name, lines) = STUBS[stub]
                center(c, name, 14, GOLD, 2)
                renderer.panel(c, mid - 140, 36, 280, 92, OUTLINE)
                lines.forEachIndexed { i, line -> center(c, line, 46 + i * 16) }
                btn(c, mid - 56, 136, 104, "APPROVE", 18) { note = "APPROVED. NOTHING CHANGES YET." }
                btn(c, mid + 56, 136, 104, "DECLINE", 18) { note = "DECLINED. NOTHING CHANGES YET." }
                center(c, note, 162, GREY)
                btn(c, mid, 176, 80, "BACK") { back() }
            }
            Page.DRAFT -> draftPage(c)
            Page.PROSPECT -> prospectPage(c)
            Page.RESULTS -> results(c)
            Page.NEWS -> newsPage(c)
            Page.TODO -> {
                center(c, "BEFORE SEASON MODE IS READY", 6, GOLD)
                TODO.drop(todoPage * 9).take(9).forEachIndexed { i, line -> text(c, line, mid - 140, 24 + i * 15) }
                val pages = (TODO.size + 8) / 9
                btn(c, mid - 60, 176, 100, "PAGE ${todoPage + 1}/$pages") { todoPage = (todoPage + 1) % pages }
                btn(c, mid + 60, 176, 100, "BACK") { back() }
            }
        }
    }

    private fun preview(c: Canvas) {
        center(c, "SEASON MODE PREVIEW", 8, GOLD, 2)
        center(c, "IN PROGRESS. NOTHING IS SAVED YET.", 26, GREY)
        val items = listOf("NEW SEASON SETUP" to Page.GAME_LEVEL, "SEASON MAIN SCREEN" to Page.HUB,
            "HEADLINES" to Page.NEWS, "ROSTER" to Page.ROSTER, "MAIN OFFICE" to Page.OFFICE,
            "DRAFT" to Page.DRAFT, "WHAT'S LEFT TO BUILD" to Page.TODO)
        items.forEachIndexed { i, (label, to) -> btn(c, mid, 37 + i * 19, 150, label, 17) { go(to) } }
        btn(c, mid, 176, 80, "MAIN MENU") { exit() }
    }

    private fun simPage(c: Canvas) {
        val secret = secretTaps >= 5 || simLevel == SimDifficulty.NIGHTMARE
        // Tap the heading five times to find the sixth notch.
        btn(c, mid, 8, 170, "SIM DIFFICULTY", 18) { secretTaps++ }
        val count = if (secret) 6 else 5
        val left = mid - 125
        val step = 250 / (count - 1)
        renderer.fill(c, left, 58, step * (count - 1), 3, OUTLINE)
        for (i in 0 until count) {
            val level = SimDifficulty.values()[i]
            val color = if (level == simLevel) FLAG_YELLOW else if (level == SimDifficulty.NIGHTMARE) RED else GREY
            btn(c, left + i * step, 48, 18, "${i + 1}", 22) { simLevel = level }
            if (level == simLevel) renderer.fill(c, left + i * step - 9, 73, 18, 3, color)
        }
        center(c, simLevel.label, 84, if (simLevel == SimDifficulty.NIGHTMARE) RED else GOLD, 2)
        simLevel.lines.forEachIndexed { i, line -> center(c, line, 104 + i * 10) }
        center(c, "GAMES PLAY ON ${gameLevel.name} EITHER WAY.", 132, GREY)
        btn(c, mid, 148, 130, "PICK YOUR CLUB", 20) { go(Page.TEAM) }
        btn(c, mid, 176, 80, "BACK") { back() }
    }

    private fun hub(c: Canvas) {
        val s = season
        center(c, "${s.team}  ${s.record}", 4, GOLD, 2)
        center(c, "YEAR ${s.year}  -  SIM: ${s.sim.label}  -  GAMES: ${s.gameDifficulty.name}", 18, GREY)
        val card = 84
        val max = ((s.schedule.size - 1) * card).toFloat()
        val at = (scroll ?: (s.week.coerceAtMost(s.schedule.size - 1) * card).toFloat()).coerceIn(0f, max)
        scroll = at
        s.schedule.forEachIndexed { i, g ->
            val x = mid + i * card - at.toInt()
            if (x > -card && x < w + card) gameCard(c, g, x, i == s.week)
        }
        center(c, "SWIPE FOR PAST AND COMING WEEKS", 104, GREY)
        if (!s.over) {
            btn(c, mid - 96, 114, 92, "PLAY - SOON", 18) { note = "PLAYABLE SEASON GAMES ARE NOT WIRED UP YET." }
            btn(c, mid, 114, 92, "SIM WEEK", 18) { s.simulateWeek(); scroll = null; newsPage = 0 }
            btn(c, mid + 96, 114, 92, "SIM SEASON", 18) { while (!s.over) s.simulateWeek(); scroll = null; newsPage = 0 }
        } else btn(c, mid, 114, 180, "SEASON OVER - GO TO THE DRAFT", 18) { go(Page.DRAFT) }
        btn(c, mid - 111, 140, 70, "ROSTER", 20) { go(Page.ROSTER) }
        btn(c, mid - 37, 140, 70, "HEADLINES", 20) { newsPage = 0; go(Page.NEWS) }
        btn(c, mid + 37, 140, 70, "OFFICE", 20) { go(Page.OFFICE) }
        btn(c, mid + 111, 140, 70, if (s.over) "DRAFT" else "MOCK DRAFT", 20) { go(Page.DRAFT) }
        center(c, note, 165, CREAM)
        btn(c, mid, 176, 80, "BACK") { back() }
    }

    private fun gameCard(c: Canvas, g: SeasonGame, x: Int, current: Boolean) {
        renderer.panel(c, x - 40, 30, 80, 70, if (current) 0xFF3F7A45.toInt() else OUTLINE)
        center(c, "WEEK ${g.week}", 36, GOLD, x = x)
        val opp = g.opponent
        if (opp == null) { center(c, "BYE", 58, GREY, 2, x); return }
        center(c, (if (g.home) "VS " else "AT ") + opp, 52, CREAM, 2, x)
        val us = g.us
        val them = g.them
        if (us != null && them != null) center(c, "${if (us > them) "W" else "L"} $us-$them", 76, if (us > them) GREEN else RED, 2, x)
        else center(c, if (current) "UP NEXT" else "SCHEDULED", 80, if (current) CREAM else GREY, x = x)
    }

    private fun height(inches: Int) = "${inches / 12}'${inches % 12}"

    private fun roster(c: Canvas) {
        val s = season
        listOf("OFFENSE", "DEFENSE", "BENCH").forEachIndexed { i, label ->
            btn(c, mid - 96 + i * 96, 3, 90, if (tab == i) "> $label <" else label) { tab = i; benchPage = 0 }
        }
        val bench = s.bench
        val pages = maxOf(1, (bench.size + 11) / 12)
        benchPage %= pages
        val men = when (tab) {
            0 -> s.starters.filter { it.player.role <= Role.OL }
            1 -> s.starters.filter { it.player.role > Role.OL }
            else -> bench.drop(benchPage * 12).take(12)
        }
        men.forEachIndexed { i, pro ->
            val p = pro.player
            val x = mid - 108 + i % 4 * 72
            val y = 24 + i / 4 * 48
            btn(c, x, y, 70, "", 46) { player = pro; go(Page.PLAYER) }
            center(c, "#${p.number} ${p.role.name}", y + 5, CREAM, x = x)
            center(c, "${p.overall}", y + 16, if (p.tier == Tier.NORMAL) CREAM else GOLD, 3, x)
            val tag = when {
                !pro.healthy -> pro.status
                pro.seasons == 0 -> "ROOKIE"
                p.tier == Tier.XFACTOR -> "X FACTOR"
                p.tier == Tier.STAR -> "STAR"
                else -> ""
            }
            center(c, tag, y + 36, if (pro.healthy) GOLD else RED, x = x)
        }
        if (tab == 2) btn(c, mid - 56, 176, 100, "PAGE ${benchPage + 1}/$pages") { benchPage = (benchPage + 1) % pages }
        btn(c, if (tab == 2) mid + 56 else mid, 176, 100, "BACK") { back() }
    }

    /**
     * Dim up to the low number, yellow across the range he might be at today,
     * green up to the best he can become.
     */
    private fun gauge(c: Canvas, label: String, y: Int, low: Int, high: Int, top: Int, mystery: Boolean, key: Boolean) {
        text(c, label, mid - 146, y, if (key) GOLD else CREAM)
        val x = mid - 92
        val width = 156
        fun at(v: Int) = x + (v.coerceIn(40, 99) - 40) * width / 59
        renderer.fill(c, x - 1, y - 1, width + 2, 7, OUTLINE)
        renderer.fill(c, x, y, at(low) - x, 5, GREY)
        renderer.fill(c, at(low), y, at(high) - at(low), 5, FLAG_YELLOW)
        renderer.fill(c, at(high), y, at(top) - at(high), 5, GREEN)
        var tx = mid + 70
        fun part(s: String, color: Int) {
            text(c, s, tx, y, color)
            tx += PixelFont.width(s) + 1
        }
        part("$low", CREAM)
        if (high != low) { part("-", GREY); part("$high", FLAG_YELLOW) }
        part("-", GREY)
        part(if (mystery) "$top?" else "$top", GREEN)
    }

    private fun playerPage(c: Canvas) {
        val pro = player ?: return go(Page.ROSTER)
        val p = pro.player
        center(c, "#${p.number} ${p.role.name}  -  ${p.overall} OVR", 4, GOLD, 2)
        center(c, "AGE ${pro.age}   ${height(p.height)}   " +
            if (pro.seasons == 0) "ROOKIE" else p.tier.name, 17)
        val room = (pro.shownPotential - p.overall).coerceAtLeast(0)
        val mystery = !pro.known
        gauge(c, "OVERALL", 29, p.overall, p.overall, p.overall + room, mystery, true)
        val keys = keyIndexes(p.role)
        p.stats().forEachIndexed { i, v ->
            gauge(c, STAT_NAMES[i], 42 + i * 12, v, v, (v + room).coerceAtMost(99), mystery, i in keys)
        }
        center(c, p.ability?.let { "${it.label}: ${it.blurb}" } ?: "NO ABILITY YET", 128, GOLD)
        p.zone?.let { center(c, "ZONE: ${it.buff} - ${it.objective}", 137, GOLD) }
        val change = if (pro.gained >= 0) "+${pro.gained}" else "${pro.gained}"
        center(c, if (pro.healthy) "OVR THIS SEASON: $change" else pro.status, 146, if (pro.healthy) GREY else RED)
        listOf("CONTRACT", "TALK", "TRADE", "RELEASE").forEachIndexed { i, label ->
            btn(c, mid - 108 + i * 72, 154, 68, label, 17) { note = "$label IS COMING SOON" }
        }
        center(c, note, 173, CREAM)
        btn(c, mid, 181, 80, "BACK", 15) { back() }
    }

    // ---- draft ----

    private fun currentDraft(): Draft {
        val s = season
        val d = draft
        if (d != null && d.real == s.over) return d
        return newDraft()
    }

    private fun newDraft() = Draft(season.team, season.sim, season.needs, season.over)
        .also { draft = it; boardPage = 0; chosen = null }

    private fun draftPage(c: Canvas) {
        val d = currentDraft()
        if (!d.done) return draftBoard(c, d)
        season.sign(d)
        center(c, if (d.real) "DRAFT COMPLETE" else "MOCK DRAFT COMPLETE", 10, GOLD, 2)
        d.picks.filter { it.team == season.team }.forEachIndexed { i, pick ->
            val p = pick.prospect
            val ovr = if (d.real) "${p.player.overall}" else "~${p.seenOverall}"
            center(c, "ROUND ${pick.round}: ${p.role.name}  $ovr OVR  CEILING ${p.seenPotential}" +
                if (p.scouted) "" else "?", 40 + i * 16)
        }
        center(c, if (d.real) "YOUR ROOKIES ARE ON THE ROSTER." else "PRACTICE ONLY. NOBODY JOINS YOUR CLUB.", 112, GREY)
        if (d.real) btn(c, mid, 130, 160, "START YEAR ${season.year + 1}", 24) {
            season.nextSeason()
            draft = null
            scroll = null
            newsPage = 0
            go(Page.HUB)
        } else btn(c, mid - 96, 176, 90, "NEW CLASS") { newDraft() }
        btn(c, mid, 176, 90, "RESULTS") { resultRound = 1; resultPage = 0; go(Page.RESULTS) }
        btn(c, mid + 96, 176, 90, "BACK") { back() }
    }

    private fun draftBoard(c: Canvas, d: Draft) {
        val grade = GRADES[gradeFilter]
        val shown = d.board.filter { (roleFilter == null || it.role == roleFilter) && (grade == "ALL" || it.grade == grade) }
        val sorted = when (sortBy) {
            0 -> shown.sortedByDescending { it.seenOverall }
            1 -> shown.sortedByDescending { it.seenPotential }
            2 -> shown.sortedWith(compareBy<Prospect> { it.age }.thenByDescending { it.seenOverall })
            3 -> shown.sortedWith(compareByDescending<Prospect> { it.height }.thenByDescending { it.seenOverall })
            else -> shown.sortedWith(compareBy<Prospect> { it.role }.thenByDescending { it.seenOverall })
        }
        val pages = maxOf(1, (sorted.size + 17) / 18)
        boardPage = boardPage.coerceIn(0, pages - 1)
        center(c, "${if (d.real) "" else "MOCK "}ROUND ${d.round} PICK ${d.picks.size + 1}  -  NEEDS: " +
            "${d.needs.joinToString(" ") { it.name }}  -  SCOUTS: ${d.scoutsLeft}", 3, GOLD)
        btn(c, mid - 111, 11, 70, "POS: ${roleFilter?.name ?: "ALL"}", 15) {
            val next = (roleFilter?.ordinal ?: -1) + 1
            roleFilter = Role.values().getOrNull(next)
            boardPage = 0
        }
        btn(c, mid - 37, 11, 70, "GRADE: $grade", 15) { gradeFilter = (gradeFilter + 1) % GRADES.size; boardPage = 0 }
        btn(c, mid + 37, 11, 70, "SORT: ${SORTS[sortBy]}", 15) { sortBy = (sortBy + 1) % SORTS.size; boardPage = 0 }
        if (!d.real) btn(c, mid + 111, 11, 70, "NEW CLASS", 15) { newDraft() }

        if (sorted.isEmpty()) center(c, "NOBODY MATCHES THOSE FILTERS", 90, GREY)
        sorted.drop(boardPage * 18).take(18).forEachIndexed { i, p ->
            val x = mid - 120 + i % 6 * 48
            val y = 29 + i / 6 * 47
            if (p.scouted) renderer.fill(c, x - 24, y - 1, 48, 48, GREEN)
            btn(c, x, y, 46, "", 46) { chosen = p; go(Page.PROSPECT) }
            center(c, p.role.name, y + 3, if (p.role in d.needs) GREEN else CREAM, x = x)
            center(c, if (p.scouted) "${p.seenOverall}" else "~${p.seenOverall}", y + 11, GOLD, 3, x)
            center(c, "POT ${p.grade}${if (p.scouted) "" else "?"}", y + 30, CREAM, x = x)
            center(c, "${p.age}  ${height(p.height)}", y + 38, GREY, x = x)
        }

        btn(c, mid - 133, 177, 24, "<") { boardPage = (boardPage + pages - 1) % pages }
        center(c, "${boardPage + 1}/$pages", 183, CREAM, x = mid - 103)
        btn(c, mid - 73, 177, 24, ">") { boardPage = (boardPage + 1) % pages }
        btn(c, mid - 12, 177, 86, "AUTO ROUND") {
            d.autoPick()?.let { note = "STAFF TOOK ${it.role.name} #${it.id}" }
        }
        btn(c, mid + 64, 177, 62, "RESULTS") { resultRound = 1; resultPage = 0; go(Page.RESULTS) }
        btn(c, mid + 123, 177, 48, "BACK") { back() }
        if (note.isNotEmpty()) center(c, note, 170, CREAM)
    }

    private fun prospectPage(c: Canvas) {
        val d = draft ?: return go(Page.DRAFT)
        val p = chosen?.takeIf { it in d.board } ?: return go(Page.DRAFT)
        val mystery = !p.scouted
        center(c, "PROSPECT #${p.id}  -  ${p.role.name}", 4, GOLD, 2)
        center(c, "AGE ${p.age}   ${height(p.height)}   GRADE ${p.grade}${if (mystery) "?" else ""}", 17)
        fun row(label: String, i: Int, y: Int, key: Boolean) {
            val r = p.range(i)
            gauge(c, label, y, r.first, r.last, p.ceiling(i), mystery, key)
        }
        row("OVERALL", Prospect.OVERALL, 30, true)
        val keys = keyIndexes(p.role)
        STAT_NAMES.forEachIndexed { i, name -> row(name, i, 45 + i * 13, i in keys) }
        center(c, "YELLOW: WHERE HE IS TODAY.  GREEN: HOW GOOD HE CAN GET.", 142, GREY)
        center(c, if (mystery) "SCOUT HIM TO TIGHTEN THE REPORT." else "SCOUTED. THE REPORT IS SOLID.", 153,
            if (mystery) CREAM else GREEN)
        center(c, note, 165, CREAM)
        btn(c, mid - 96, 176, 90, if (p.scouted) "SCOUTED" else "SCOUT (${d.scoutsLeft})", 18) {
            if (!d.scout(p) && !p.scouted) note = "NO SCOUTS LEFT THIS DRAFT."
        }
        btn(c, mid, 176, 90, "DRAFT HIM", 18) { d.pick(p); chosen = null; go(Page.DRAFT) }
        btn(c, mid + 96, 176, 90, "BACK", 18) { back() }
    }

    private fun results(c: Canvas) {
        val d = draft ?: return go(Page.DRAFT)
        center(c, "DRAFT RESULTS - ROUND $resultRound", 4, GOLD)
        val picks = d.picks.filter { it.round == resultRound }.drop(resultPage * 16).take(16)
        if (picks.isEmpty()) center(c, "NO PICKS YET", 80, GREY)
        picks.forEachIndexed { i, pick ->
            val x = mid - 145 + i / 8 * 150
            val color = if (pick.team == season.team) GOLD else CREAM
            text(c, "${pick.number}. ${pick.team} ${pick.prospect.role.name} ~${pick.prospect.seenOverall} ${pick.prospect.grade}",
                x, 20 + i % 8 * 16, color)
        }
        btn(c, mid - 96, 176, 90, "ROUND ${resultRound % Draft.ROUNDS + 1} >") { resultRound = resultRound % Draft.ROUNDS + 1; resultPage = 0 }
        btn(c, mid, 176, 90, if (resultPage == 0) "PICKS 17-32" else "PICKS 1-16") { resultPage = 1 - resultPage }
        btn(c, mid + 96, 176, 90, "BACK") { back() }
    }

    // ---- headlines ----

    private fun tint(kind: NewsKind) = when (kind) {
        NewsKind.INJURY, NewsKind.DRAMA -> RED
        NewsKind.RETURN, NewsKind.GROWTH -> GREEN
        NewsKind.STAR, NewsKind.COMEBACK, NewsKind.DRAFT -> FLAG_YELLOW
        else -> GREY
    }

    private fun newsPage(c: Canvas) {
        val all = season.news
        val pages = maxOf(1, (all.size + 3) / 4)
        newsPage = newsPage.coerceIn(0, pages - 1)
        center(c, "${season.team} HEADLINES", 4, GOLD, 2)
        if (all.isEmpty()) center(c, "A QUIET WEEK. SO FAR.", 90, GREY)
        all.drop(newsPage * 4).take(4).forEachIndexed { i, h ->
            val y = 18 + i * 39
            val left = mid - 148
            renderer.panel(c, left, y, 296, 36, OUTLINE)
            renderer.fill(c, left + 2, y + 2, 4, 32, tint(h.kind))
            val at = if (h.week == 0) "OFFSEASON" else "WEEK ${h.week}"
            text(c, "${h.kind.label}  -  YEAR ${h.year} $at", left + 11, y + 4, tint(h.kind))
            text(c, h.title, left + 11, y + 15, if (h.ours) GOLD else CREAM)
            text(c, h.body, left + 11, y + 26, GREY)
        }
        btn(c, mid - 96, 177, 90, "< NEWER") { if (newsPage > 0) newsPage-- }
        btn(c, mid, 177, 90, "BACK") { back() }
        btn(c, mid + 96, 177, 90, "OLDER >") { if (newsPage < pages - 1) newsPage++ }
    }

    private companion object {
        val SORTS = listOf("OVR", "POT", "AGE", "HGT", "POS")
        val GRADES = listOf("ALL", "A", "B", "C", "D")
        val STUBS = listOf(
            "CONTRACTS" to listOf("#12 QB WANTS A NEW DEAL.", "ASKING: 4 YEARS, BIG MONEY.", "CAP ROOM: TBD"),
            "UPGRADES" to listOf("TRAINING ROOM - LEVEL 1", "UPGRADE COST: TBD", "FEWER AND SHORTER INJURIES."),
            "FUNDING" to listOf("TICKETS, SHIRTS AND TV MONEY.", "OWNER'S BUDGET: TBD"),
            "FANS" to listOf("MOOD: HOPEFUL", "THEY WANT A WINNING STREAK."),
            "NEWS AND DRAMA" to listOf("A RECEIVER POSTED AT 3 AM.", "BACK HIM OR BENCH HIM?"),
            "STAFF" to listOf("OFFENSIVE COORDINATOR: VACANT", "DEFENSIVE COORDINATOR: VACANT"),
            "FREE AGENTS" to listOf("THE MARKET OPENS IN THE OFFSEASON.", "SCOUTING LIST: TBD"),
            "OWNER" to listOf("GOAL: MAKE THE PLAYOFFS.", "JOB SECURITY: FINE, FOR NOW."),
        )
        val TODO = listOf(
            "- SAVE AND LOAD A SEASON",
            "- REAL NFL SCHEDULE AND STANDINGS",
            "- PLAY SEASON GAMES WITH YOUR ROSTER",
            "- SIM OTHER GAMES FROM TEAM RATINGS",
            "- PLAYOFFS AND CHAMPIONSHIP",
            "- SALARY CAP AND CONTRACT TALKS",
            "- YOUR OWN TRADES AND FREE AGENT PICKS",
            "- DRAFT ORDER BY RECORD AND PICK TRADES",
            "- FUNDING, TICKETS AND FACILITY UPGRADES",
            "- FAN AND OWNER OPINION, JOB SECURITY",
            "- COORDINATORS AND STAFF",
            "- TUNE EVERY SIM DIFFICULTY LEVEL",
            "- SHORT TUTORIAL FOR NEW COACHES",
        )
    }
}
