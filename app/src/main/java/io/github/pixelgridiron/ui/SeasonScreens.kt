package io.github.pixelgridiron.ui

import android.graphics.Canvas
import io.github.pixelgridiron.engine.Difficulty
import io.github.pixelgridiron.engine.Draft
import io.github.pixelgridiron.engine.League
import io.github.pixelgridiron.engine.Player
import io.github.pixelgridiron.engine.Prospect
import io.github.pixelgridiron.engine.Role
import io.github.pixelgridiron.engine.Season
import io.github.pixelgridiron.engine.SeasonGame
import io.github.pixelgridiron.engine.SimDifficulty
import io.github.pixelgridiron.engine.Tier

typealias AddButton = (c: Canvas, cx: Int, y: Int, w: Int, label: String, h: Int, action: () -> Unit) -> Unit

private enum class Page { PREVIEW, GAME_LEVEL, SIM_LEVEL, TEAM, HUB, ROSTER, PLAYER, OFFICE, STUB, DRAFT, RESULTS, TODO }

/** Every season mode screen. All placeholders, held in memory only. */
class SeasonScreens(private val renderer: Renderer, private val button: AddButton, private val exit: () -> Unit) {
    private var page = Page.PREVIEW
    private var made: Season? = null
    private val season: Season get() = made ?: Season("KC", gameLevel, simLevel).also { made = it }
    private var gameLevel = Difficulty.NORMAL
    private var simLevel = SimDifficulty.PRO
    private var secretTaps = 0
    private var teamPick = 0
    private var scroll: Float? = null
    private var tab = 0
    private var benchPage = 0
    private var player: Player? = null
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
            Page.RESULTS -> go(Page.DRAFT)
            Page.ROSTER, Page.OFFICE, Page.DRAFT -> go(Page.HUB)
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
                    made = Season(abbr, gameLevel, simLevel)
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
            Page.RESULTS -> results(c)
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
        center(c, "PLACEHOLDERS ONLY. NOTHING IS SAVED YET.", 26, GREY)
        val items = listOf("NEW SEASON SETUP" to Page.GAME_LEVEL, "SEASON MAIN SCREEN" to Page.HUB,
            "ROSTER" to Page.ROSTER, "MAIN OFFICE" to Page.OFFICE, "MOCK DRAFT" to Page.DRAFT,
            "WHAT'S LEFT TO BUILD" to Page.TODO)
        items.forEachIndexed { i, (label, to) -> btn(c, mid, 40 + i * 21, 150, label, 18) { go(to) } }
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
        center(c, "SIM: ${s.sim.label}  -  GAMES: ${s.gameDifficulty.name}", 18, GREY)
        val card = 84
        val max = ((s.schedule.size - 1) * card).toFloat()
        val at = (scroll ?: (s.week.coerceAtMost(s.schedule.size - 1) * card).toFloat()).coerceIn(0f, max)
        scroll = at
        s.schedule.forEachIndexed { i, g ->
            val x = mid + i * card - at.toInt()
            if (x > -card && x < w + card) gameCard(c, g, x, i == s.week)
        }
        center(c, "SWIPE FOR PAST AND COMING WEEKS", 104, GREY)
        btn(c, mid - 72, 114, 136, "PLAY GAME - SOON", 18) { note = "PLAYABLE SEASON GAMES ARE NOT WIRED UP YET." }
        btn(c, mid + 72, 114, 136, if (s.week < s.schedule.size) "SIM WEEK" else "SEASON OVER", 18) { s.simulateWeek(); scroll = null }
        btn(c, mid - 96, 140, 92, "ROSTER", 20) { go(Page.ROSTER) }
        btn(c, mid, 140, 92, "OFFICE", 20) { go(Page.OFFICE) }
        btn(c, mid + 96, 140, 92, "DRAFT", 20) { go(Page.DRAFT) }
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

    private fun roster(c: Canvas) {
        val r = season.rosters
        listOf("OFFENSE", "DEFENSE", "BENCH").forEachIndexed { i, label ->
            btn(c, mid - 96 + i * 96, 3, 90, if (tab == i) "> $label <" else label) { tab = i; benchPage = 0 }
        }
        val bench = r.reserves
        val men = when (tab) {
            0 -> r.starters.subList(0, 11)
            1 -> r.starters.subList(11, 22)
            else -> bench.drop(benchPage * 11).take(11)
        }
        men.forEachIndexed { i, p ->
            val x = mid - 108 + i % 4 * 72
            val y = 24 + i / 4 * 48
            btn(c, x, y, 70, "", 46) { player = p; go(Page.PLAYER) }
            center(c, "#${p.number} ${p.role.name}", y + 5, CREAM, x = x)
            center(c, "${p.overall}", y + 16, if (p.tier == Tier.NORMAL) CREAM else GOLD, 3, x)
            center(c, when (p.tier) { Tier.XFACTOR -> "X FACTOR"; Tier.STAR -> "STAR"; else -> "" }, y + 36, GOLD, x = x)
        }
        btn(c, mid - 96, 176, 90, if (tab == 2) "MORE BENCH" else "DEPTH CHART") {
            if (tab == 2) benchPage = (benchPage + 1) % ((bench.size + 10) / 11) else note = "DEPTH CHART IS COMING SOON"
        }
        btn(c, mid, 176, 90, "TRADE BLOCK") { note = "TRADING IS COMING SOON" }
        btn(c, mid + 96, 176, 90, "BACK") { back() }
        center(c, note, 168, GREY)
    }

    private fun playerPage(c: Canvas) {
        val p = player ?: return go(Page.ROSTER)
        center(c, "#${p.number} ${p.role.name}  -  ${p.overall} OVR", 6, GOLD, 2)
        center(c, "HEIGHT ${p.height / 12}'${p.height % 12}   ${p.tier.name}", 22)
        listOf("SPEED" to p.spd, "STRENGTH" to p.str, "AGILITY" to p.agi, "AWARENESS" to p.awr,
            "HANDS" to p.hnd, "TECHNIQUE" to p.tec, "TACKLING" to p.tak).forEachIndexed { i, (name, v) ->
            val y = 36 + i * 11
            text(c, name, mid - 130, y)
            renderer.fill(c, mid - 80, y, 100, 5, OUTLINE)
            renderer.fill(c, mid - 80, y, (v - 40) * 100 / 59, 5, if (v >= 85) GOLD else CREAM)
            text(c, "$v", mid + 26, y)
        }
        text(c, p.ability?.label ?: "NO ABILITY", mid + 46, 36, GOLD)
        text(c, p.zone?.buff ?: "", mid + 46, 47, GOLD)
        text(c, "CONTRACT: TBD", mid + 46, 69, GREY)
        text(c, "MORALE: TBD", mid + 46, 80, GREY)
        listOf("CONTRACT", "TRAIN", "TALK", "TRADE", "RELEASE").forEachIndexed { i, label ->
            btn(c, mid - 116 + i * 58, 130, 54, label, 20) { note = "$label IS COMING SOON" }
        }
        center(c, note, 158, CREAM)
        btn(c, mid, 176, 80, "BACK") { back() }
    }

    private fun newDraft() = Draft(season.team, season.sim, season.needs).also { draft = it; boardPage = 0; chosen = null }

    private fun draftPage(c: Canvas) {
        val d = draft ?: newDraft()
        if (d.done) {
            center(c, "DRAFT COMPLETE", 10, GOLD, 2)
            d.picks.filter { it.team == season.team }.forEachIndexed { i, pick ->
                val p = pick.prospect
                center(c, "ROUND ${pick.round}: ${p.role.name}  ${p.overall} OVR  POTENTIAL ${p.grade}", 40 + i * 16)
            }
            btn(c, mid - 96, 176, 90, "NEW CLASS") { newDraft() }
            btn(c, mid, 176, 90, "RESULTS") { resultRound = 1; resultPage = 0; go(Page.RESULTS) }
            btn(c, mid + 96, 176, 90, "BACK") { back() }
        } else draftBoard(c, d)
    }

    private fun draftBoard(c: Canvas, d: Draft) {
        val grade = GRADES[gradeFilter]
        val shown = d.board.filter { (roleFilter == null || it.role == roleFilter) && (grade == "ALL" || it.grade == grade) }
        val sorted = when (sortBy) {
            0 -> shown.sortedByDescending { it.overall }
            1 -> shown.sortedByDescending { it.potential }
            2 -> shown.sortedWith(compareBy<Prospect> { it.age }.thenByDescending { it.overall })
            3 -> shown.sortedWith(compareByDescending<Prospect> { it.height }.thenByDescending { it.overall })
            else -> shown.sortedWith(compareBy<Prospect> { it.role }.thenByDescending { it.overall })
        }
        val pages = maxOf(1, (sorted.size + 17) / 18)
        boardPage = boardPage.coerceIn(0, pages - 1)
        center(c, "ROUND ${d.round} PICK ${d.picks.size + 1}  -  NEEDS: ${d.needs.joinToString(" ") { it.name }}", 3, GOLD)
        btn(c, mid - 111, 11, 70, "POS: ${roleFilter?.name ?: "ALL"}", 15) {
            val next = (roleFilter?.ordinal ?: -1) + 1
            roleFilter = Role.values().getOrNull(next)
            boardPage = 0
        }
        btn(c, mid - 37, 11, 70, "GRADE: $grade", 15) { gradeFilter = (gradeFilter + 1) % GRADES.size; boardPage = 0 }
        btn(c, mid + 37, 11, 70, "SORT: ${SORTS[sortBy]}", 15) { sortBy = (sortBy + 1) % SORTS.size; boardPage = 0 }
        btn(c, mid + 111, 11, 70, "NEW CLASS", 15) { newDraft() }

        if (sorted.isEmpty()) center(c, "NOBODY MATCHES THOSE FILTERS", 90, GREY)
        sorted.drop(boardPage * 18).take(18).forEachIndexed { i, p ->
            val x = mid - 120 + i % 6 * 48
            val y = 29 + i / 6 * 47
            if (p === chosen) renderer.fill(c, x - 24, y - 1, 48, 48, FLAG_YELLOW)
            btn(c, x, y, 46, "", 46) { chosen = p }
            center(c, p.role.name, y + 3, if (p.role in d.needs) GREEN else CREAM, x = x)
            center(c, "${p.overall}", y + 11, GOLD, 3, x)
            center(c, "POT ${p.grade}", y + 30, CREAM, x = x)
            center(c, "${p.age}  ${p.height / 12}'${p.height % 12}", y + 38, GREY, x = x)
        }

        btn(c, mid - 133, 177, 24, "<") { boardPage = (boardPage + pages - 1) % pages }
        center(c, "${boardPage + 1}/$pages", 183, CREAM, x = mid - 103)
        btn(c, mid - 73, 177, 24, ">") { boardPage = (boardPage + 1) % pages }
        val pick = chosen?.takeIf { it in d.board }
        btn(c, mid - 14, 177, 82, if (pick == null) "TAP A CARD" else "DRAFT ${pick.role.name} ${pick.overall}") {
            if (pick != null) { d.pick(pick); chosen = null }
        }
        btn(c, mid + 64, 177, 66, "RESULTS") { resultRound = 1; resultPage = 0; go(Page.RESULTS) }
        btn(c, mid + 124, 177, 46, "BACK") { back() }
    }

    private fun results(c: Canvas) {
        val d = draft ?: return go(Page.DRAFT)
        center(c, "DRAFT RESULTS - ROUND $resultRound", 4, GOLD)
        val picks = d.picks.filter { it.round == resultRound }.drop(resultPage * 16).take(16)
        if (picks.isEmpty()) center(c, "NO PICKS YET", 80, GREY)
        picks.forEachIndexed { i, pick ->
            val x = mid - 145 + i / 8 * 150
            val color = if (pick.team == season.team) GOLD else CREAM
            text(c, "${pick.number}. ${pick.team} ${pick.prospect.role.name} ${pick.prospect.overall} ${pick.prospect.grade}",
                x, 20 + i % 8 * 16, color)
        }
        btn(c, mid - 96, 176, 90, "ROUND ${resultRound % Draft.ROUNDS + 1} >") { resultRound = resultRound % Draft.ROUNDS + 1; resultPage = 0 }
        btn(c, mid, 176, 90, if (resultPage == 0) "PICKS 17-32" else "PICKS 1-16") { resultPage = 1 - resultPage }
        btn(c, mid + 96, 176, 90, "BACK") { back() }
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
            "- REAL NFL SCHEDULE, BYES AND STANDINGS",
            "- PLAY SEASON GAMES WITH YOUR ROSTER",
            "- SIM OTHER GAMES FROM TEAM RATINGS",
            "- PLAYOFFS AND CHAMPIONSHIP",
            "- PLAYER AGES, GROWTH, XP AND RETIREMENT",
            "- SALARY CAP AND CONTRACT TALKS",
            "- FREE AGENCY AND TRADES",
            "- DRAFT ORDER, SCOUTING AND PICK TRADES",
            "- ROOKIES JOIN THE ROSTER",
            "- DEPTH CHART AND INJURIES ACROSS WEEKS",
            "- FUNDING, TICKETS AND FACILITY UPGRADES",
            "- FAN AND OWNER OPINION, JOB SECURITY",
            "- CONTROVERSIES AND SOCIAL EVENTS",
            "- COORDINATORS AND STAFF",
            "- TUNE EVERY SIM DIFFICULTY LEVEL",
            "- SHORT TUTORIAL FOR NEW COACHES",
        )
    }
}
