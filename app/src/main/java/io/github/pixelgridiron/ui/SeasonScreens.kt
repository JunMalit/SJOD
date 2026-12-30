package io.github.pixelgridiron.ui

import android.graphics.Canvas
import io.github.pixelgridiron.engine.*
import java.io.File

typealias AddButton = (c: Canvas, cx: Int, y: Int, w: Int, label: String, h: Int, action: () -> Unit) -> Unit

private enum class Page { TITLE, GAME_LEVEL, SIM_LEVEL, TEAM, INTRO, HUB, ROSTER, PLAYER, STANDINGS, NEWS,
    REVIEW, OFFERS, MARKET, DRAFT, PROSPECT, RESULTS, TRADE, OFFICE, STAFF, HISTORY, GUIDE }

/** Every season mode screen. The career is written to [saveFile] after each change. */
class SeasonScreens(private val renderer: Renderer, private val button: AddButton,
                    private val injuryScale: () -> Float, private val saveFile: File,
                    private val play: (MatchDay) -> Unit, private val exit: () -> Unit) {
    private var page = Page.TITLE
    private var career: Season? = null
    /** Only used on pages that can't be reached without a career. */
    private val season: Season get() = career!!
    val team: String? get() = career?.team
    val difficulty: Difficulty? get() = career?.gameDifficulty

    private var gameLevel = Difficulty.NORMAL
    private var simLevel = SimDifficulty.PRO
    private var secretTaps = 0
    private var teamPick = 0
    private var scroll: Float? = null
    private var tab = 0
    private var listPage = 0
    private var player: Pro? = null
    private var cameFrom = Page.ROSTER
    private var note = ""
    private var confirm = ""
    private var draft: Draft? = null
    private var resultRound = 1
    private var resultPage = 0
    private var boardPage = 0
    private var sortBy = 0
    private var roleFilter: Role? = null
    private var gradeFilter = 0
    private var chosen: Prospect? = null
    private var newsPage = 0
    private var partner = 0
    private val give = mutableSetOf<Any>()
    private val get = mutableSetOf<Any>()
    private var givePage = 0
    private var getPage = 0
    private var inspect = false
    private var hiringOffense = true

    private val w get() = renderer.width
    private val mid get() = renderer.width / 2

    fun open() {
        if (career == null) career = load()
        note = ""
        if (career == null || page == Page.TITLE) page = Page.TITLE else go(Page.HUB)
    }

    private fun load(): Season? = try {
        if (saveFile.exists()) SaveGame.read(saveFile.readText(), injuryScale) else null
    } catch (e: Exception) { null }

    private fun save() {
        val s = career ?: return
        try {
            val temp = File(saveFile.path + ".tmp")
            temp.writeText(SaveGame.write(s))
            if (!temp.renameTo(saveFile)) saveFile.writeText(temp.readText())
        } catch (e: Exception) {
            note = "COULD NOT SAVE!"
        }
    }

    /** A game you played yourself is over. */
    fun record(day: MatchDay, us: Int, them: Int) {
        val s = career ?: return
        day.settle(s)
        s.simulateWeek(us, them)
        scroll = null
        newsPage = 0
        save()
    }

    private fun go(to: Page) { page = to; note = ""; confirm = ""; listPage = 0 }

    private fun showPlayer(p: Pro) {
        cameFrom = page
        val keep = listPage
        player = p
        go(Page.PLAYER)
        listPage = keep
    }

    /** Returns false when already on the first page. */
    fun back(): Boolean {
        when (page) {
            Page.TITLE -> return false
            Page.GAME_LEVEL -> go(Page.TITLE)
            Page.SIM_LEVEL -> go(Page.GAME_LEVEL)
            Page.TEAM -> go(Page.SIM_LEVEL)
            Page.HUB -> go(Page.TITLE)
            Page.PLAYER -> { val keep = listPage; go(cameFrom); listPage = keep }
            Page.RESULTS, Page.PROSPECT -> go(Page.DRAFT)
            Page.OFFERS -> go(Page.REVIEW)
            Page.STAFF, Page.HISTORY, Page.GUIDE -> go(Page.OFFICE)
            else -> go(Page.HUB)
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

    /** Runs [action] on the second tap. */
    private fun twice(key: String, action: () -> Unit) {
        if (confirm == key) { confirm = ""; note = ""; action() }
        else { confirm = key; note = "TAP AGAIN TO CONFIRM." }
    }

    private fun money(v: Float) = "$${Math.round(v * 10) / 10f}M"

    fun draw(c: Canvas) {
        renderer.fill(c, 0, 0, w, 200, NAVY)
        if (career == null && page > Page.TEAM) page = Page.TITLE
        when (page) {
            Page.TITLE -> titlePage(c)
            Page.GAME_LEVEL -> {
                center(c, "FIRST: HOW HARD ARE THE GAMES?", 20, GOLD)
                Difficulty.values().forEachIndexed { i, d ->
                    btn(c, mid, 46 + i * 30, 140, d.name, 22) { gameLevel = d; go(Page.SIM_LEVEL) }
                }
                btn(c, mid, 176, 80, "BACK") { back() }
            }
            Page.SIM_LEVEL -> simPage(c)
            Page.TEAM -> teamPage(c)
            Page.INTRO -> intro(c)
            Page.HUB -> hub(c)
            Page.ROSTER -> roster(c)
            Page.PLAYER -> playerPage(c)
            Page.STANDINGS -> standings(c)
            Page.NEWS -> newsPage(c)
            Page.REVIEW -> review(c)
            Page.OFFERS -> offers(c)
            Page.MARKET -> market(c)
            Page.DRAFT -> draftPage(c)
            Page.PROSPECT -> prospectPage(c)
            Page.RESULTS -> results(c)
            Page.TRADE -> trade(c)
            Page.OFFICE -> office(c)
            Page.STAFF -> staff(c)
            Page.HISTORY -> history(c)
            Page.GUIDE -> guide(c)
        }
    }

    // ---- setup ----

    private fun titlePage(c: Canvas) {
        center(c, "SEASON MODE", 14, GOLD, 3)
        val s = career
        if (s != null) {
            center(c, "${s.team}  -  YEAR ${s.year}  -  ${s.record}", 46, CREAM, 2)
            btn(c, mid, 70, 150, "CONTINUE CAREER", 26) { go(Page.HUB) }
            btn(c, mid, 102, 150, "NEW CAREER", 20) { twice("new") { go(Page.GAME_LEVEL) } }
            center(c, if (confirm == "new") "THIS REPLACES YOUR SAVED CAREER." else "", 130, RED)
        } else {
            center(c, "A BAD TEAM. A NEW COACH. YOUR MOVE.", 46, GREY)
            btn(c, mid, 70, 150, "NEW CAREER", 26) { go(Page.GAME_LEVEL) }
        }
        center(c, note, 142, CREAM)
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

    private fun teamPage(c: Canvas) {
        center(c, "WHO HIRES YOU?", 20, GOLD, 2)
        val abbr = League.teams[teamPick].abbr
        val team = uniform(abbr)
        renderer.fill(c, mid - 31, 60, 62, 30, team.jersey)
        renderer.fill(c, mid - 31, 90, 62, 8, team.helmet)
        center(c, abbr, 70, CREAM, 2)
        val n = League.teams.size
        btn(c, mid - 60, 68, 26, "<", 20) { teamPick = (teamPick + n - 1) % n }
        btn(c, mid + 60, 68, 26, ">", 20) { teamPick = (teamPick + 1) % n }
        center(c, "EVERY ROSTER IN THE LEAGUE IS NEW.", 104, GREY)
        btn(c, mid, 120, 130, "START CAREER", 22) {
            career = newCareer(abbr, gameLevel, simLevel, injuryScale = injuryScale)
            draft = null
            scroll = null
            go(Page.INTRO)
            save()
        }
        btn(c, mid, 176, 80, "BACK") { back() }
    }

    private fun intro(c: Canvas) {
        val s = season
        center(c, "WELCOME TO ${s.team}", 10, GOLD, 2)
        listOf("THE LAST COACH WAS FIRED AT ${s.record}.",
            "ONE GAME IS LEFT. THE PLAYOFFS ARE GONE.",
            "",
            "THE ROSTER IS THIN, BUT A FEW MEN ARE WORTH A LOT.",
            "SEVERAL CONTRACTS RUN OUT AFTER THIS GAME:",
            "KEEP THEM, OR KEEP THE MONEY.",
            "YOU HOLD EVERY ONE OF YOUR DRAFT PICKS.",
            "",
            "BUILD A WINNER HERE, OR EARN A BETTER OFFER.",
        ).forEachIndexed { i, line -> center(c, line, 34 + i * 12) }
        btn(c, mid, 158, 130, "TO THE BUILDING", 24) { go(Page.HUB) }
    }

    // ---- hub ----

    private fun hub(c: Canvas) {
        val s = season
        center(c, "${s.team}  ${s.record}", 4, GOLD, 2)
        center(c, "YEAR ${s.year}   OVR ${s.mine.rating}   CAP ROOM ${money(s.capRoom)}   OWNER ${s.confidence}%", 18, GREY)
        val card = 84
        val weeks = maxOf(s.schedule.size, 1)
        val max = ((weeks - 1) * card).toFloat()
        val at = (scroll ?: (s.week.coerceAtMost(weeks - 1) * card).toFloat()).coerceIn(0f, max)
        scroll = at
        s.schedule.indices.forEach { i ->
            val x = mid + i * card - at.toInt()
            if (x > -card && x < w + card) gameCard(c, i, x)
        }
        val g = s.nextGame
        center(c, when {
            s.over -> "${s.champion} WON THE CHAMPIONSHIP."
            s.playoffs && g != null -> "PLAYOFFS: ${s.weekName(s.week)}. WIN OR GO HOME."
            s.playoffs -> "YOUR SEASON IS OVER. THE PLAYOFFS GO ON."
            s.eliminated(s.team) -> "ELIMINATED. PLAY FOR PRIDE."
            else -> "SWIPE FOR PAST AND COMING WEEKS"
        }, 104, if (s.playoffs && g != null) GOLD else GREY)
        when (s.stage) {
            Stage.IN_SEASON -> if (!s.over) {
                if (g != null) btn(c, mid - 96, 114, 92, "PLAY GAME", 20) {
                    s.matchDay()?.let { play(it) }
                }
                btn(c, mid, 114, 92, "SIM WEEK", 20) { advance(1) }
                btn(c, mid + 96, 114, 92, if (s.playoffs) "SIM PLAYOFFS" else "SIM TO END", 20) {
                    twice("sim") { advance(30) }
                }
            } else btn(c, mid, 114, 180, "END THE SEASON", 20) {
                s.endSeason()
                draft = null
                go(Page.REVIEW)
                save()
            }
            Stage.RESIGN -> btn(c, mid, 114, 180, "OFFSEASON: CONTRACTS", 20) { go(Page.REVIEW) }
            Stage.FREE_AGENCY -> btn(c, mid, 114, 180, "OFFSEASON: FREE AGENCY", 20) { go(Page.MARKET) }
            Stage.DRAFT -> btn(c, mid, 114, 180, "OFFSEASON: THE DRAFT", 20) { go(Page.DRAFT) }
        }
        btn(c, mid - 111, 138, 70, "ROSTER", 20) { go(Page.ROSTER) }
        btn(c, mid - 37, 138, 70, "STANDINGS", 20) { tab = Season.conferenceOf(s.team); go(Page.STANDINGS) }
        btn(c, mid + 37, 138, 70, "HEADLINES", 20) { newsPage = 0; go(Page.NEWS) }
        btn(c, mid + 111, 138, 70, if (s.stage == Stage.DRAFT) "DRAFT" else "MOCK DRAFT", 20) { go(Page.DRAFT) }
        center(c, note, 163, CREAM)
        btn(c, mid - 82, 176, 78, if (s.offerParts() != null) "TRADES (1)" else "TRADES", 18) { openTrade(null) }
        btn(c, mid, 176, 78, "OFFICE", 18) { go(Page.OFFICE) }
        btn(c, mid + 82, 176, 78, "MAIN MENU", 18) { exit() }
    }

    private fun advance(weeks: Int) {
        val s = season
        var left = weeks
        while (left-- > 0 && !s.over) s.simulateWeek()
        scroll = null
        newsPage = 0
        save()
    }

    private fun gameCard(c: Canvas, at: Int, x: Int) {
        val s = season
        val g = s.game(at)
        val current = at == s.week
        renderer.panel(c, x - 40, 30, 80, 70, if (current) 0xFF3F7A45.toInt() else OUTLINE)
        center(c, s.weekName(at), 36, GOLD, x = x)
        if (g == null) {
            center(c, if (at < Season.REGULAR_WEEKS) "BYE" else "OUT", 58, GREY, 2, x)
            return
        }
        center(c, (if (g.home == s.team) "VS " else "AT ") + g.other(s.team), 52, CREAM, 2, x)
        if (g.played) center(c, "${if (g.won(s.team)) "W" else "L"} ${g.score(s.team)}-${g.score(g.other(s.team))}",
            76, if (g.won(s.team)) GREEN else RED, 2, x)
        else center(c, "${s.record(g.other(s.team)).text}  ${if (current) "UP NEXT" else ""}", 80,
            if (current) CREAM else GREY, x = x)
    }

    private fun standings(c: Canvas) {
        val s = season
        Season.CONFERENCES.forEachIndexed { i, name ->
            btn(c, mid - 48 + i * 96, 3, 90, if (tab == i) "> $name <" else name) { tab = i }
        }
        s.standings(tab).forEachIndexed { i, r ->
            val x = mid - 146 + i / 8 * 150
            val y = 26 + i % 8 * 16
            val color = if (r.team == s.team) GOLD else if (i < Season.SEEDS) CREAM else GREY
            val diff = r.points - r.against
            text(c, "${i + 1}.", x, y, color)
            text(c, r.team, x + 16, y, color)
            text(c, r.text, x + 40, y, color)
            text(c, if (diff > 0) "+$diff" else "$diff", x + 72, y, color)
            text(c, "OVR ${s.club(r.team).rating}", x + 100, y, color)
        }
        center(c, "THE TOP ${Season.SEEDS} REACH THE PLAYOFFS.", 160, GREY)
        btn(c, mid, 176, 80, "BACK") { back() }
    }

    // ---- roster ----

    private fun height(inches: Int) = "${inches / 12}'${inches % 12}"

    private fun roster(c: Canvas) {
        val s = season
        listOf("OFFENSE", "DEFENSE", "BENCH").forEachIndexed { i, label ->
            btn(c, mid - 96 + i * 96, 3, 90, if (tab % 3 == i) "> $label <" else label) { tab = i; listPage = 0 }
        }
        val bench = s.bench
        val pages = maxOf(1, (bench.size + 11) / 12)
        listPage %= pages
        val men = when (tab % 3) {
            0 -> s.starters.filter { it.player.role <= Role.OL }
            1 -> s.starters.filter { it.player.role > Role.OL }
            else -> bench.drop(listPage * 12).take(12)
        }
        men.forEachIndexed { i, pro ->
            val p = pro.player
            val x = mid - 108 + i % 4 * 72
            val y = 22 + i / 4 * 50
            btn(c, x, y, 70, "", 48) { showPlayer(pro) }
            center(c, "#${p.number} ${p.role.name}", y + 4, CREAM, x = x)
            center(c, "${p.overall}", y + 13, if (p.tier == Tier.NORMAL) CREAM else GOLD, 3, x)
            center(c, pro.shortName.take(16), y + 31, CREAM, x = x)
            val tag = when {
                !pro.healthy -> pro.status
                pro.years <= 0 -> "EXPIRED"
                pro.seasons == 0 -> "ROOKIE"
                pro.years == 1 -> "LAST YEAR"
                p.tier == Tier.XFACTOR -> "X FACTOR"
                p.tier == Tier.STAR -> "STAR"
                else -> ""
            }
            center(c, tag, y + 40, if (pro.healthy) GOLD else RED, x = x)
        }
        if (tab % 3 == 2) btn(c, mid - 56, 177, 100, "PAGE ${listPage + 1}/$pages") { listPage = (listPage + 1) % pages }
        btn(c, if (tab % 3 == 2) mid + 56 else mid, 177, 100, "BACK") { back() }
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
        val s = season
        val p = pro.player
        center(c, "${pro.name}  -  ${p.overall} OVR", 4, GOLD, 2)
        center(c, "#${p.number} ${p.role.name}   AGE ${pro.age}   ${height(p.height)}   " +
            if (pro.seasons == 0) "ROOKIE" else p.tier.name, 17)
        val room = (pro.shownPotential - p.overall).coerceAtLeast(0)
        val mystery = !pro.known
        gauge(c, "OVERALL", 29, p.overall, p.overall, p.overall + room, mystery, true)
        val keys = keyIndexes(p.role)
        p.stats().forEachIndexed { i, v ->
            gauge(c, STAT_NAMES[i], 41 + i * 11, v, v, (v + room).coerceAtMost(99), mystery, i in keys)
        }
        center(c, p.ability?.let { "${it.label}: ${it.blurb}" } ?: "NO ABILITY", 121, GOLD)
        p.zone?.let { center(c, "ZONE: ${it.buff} - ${it.objective}", 130, GOLD) }
        val mine = pro in s.men
        val free = pro in s.freeAgents
        val deal = if (free || pro.years <= 0) "ASKING ${money(s.asking(pro))} FOR ${s.contractYears(pro)} YR"
            else "${money(pro.salary)} A YEAR, ${pro.years} YR LEFT"
        center(c, deal, 141)
        center(c, if (!pro.healthy) pro.status else "CAP ROOM ${money(s.capRoom)}", 150, if (pro.healthy) GREY else RED)
        if (mine && pro.years <= 0) btn(c, mid - 56, 160, 104, "RE-SIGN", 17) {
            note = if (s.resign(pro)) { save(); "DONE. HE STAYS." } else "NOT ENOUGH CAP ROOM."
        }
        if (mine && pro.years > 0 && s.tradesOpen) btn(c, mid - 56, 160, 104, "SHOP HIM", 17) { openTrade(pro) }
        if (mine) btn(c, if (pro.years <= 0 || s.tradesOpen) mid + 56 else mid, 160, 104, "RELEASE", 17) {
            twice("cut") {
                if (s.cut(pro)) { save(); back() } else note = "HE IS YOUR ONLY ${p.role.name}."
            }
        }
        if (free && s.stage == Stage.FREE_AGENCY) btn(c, mid, 160, 104, "SIGN", 17) { note = signNote(pro) }
        center(c, note, 178, CREAM)
        btn(c, mid, 185, 80, "BACK", 13) { back() }
    }

    // ---- offseason ----

    private fun review(c: Canvas) {
        val s = season
        if (s.stage != Stage.RESIGN) return go(Page.HUB)
        val h = s.history.lastOrNull()
        center(c, "OFFSEASON - YEAR ${s.year}", 3, GOLD, 2)
        if (h != null) center(c, "${h.team} WENT ${h.record}. ${h.finish}. CHAMPIONS: ${h.champion}", 16)
        center(c, "OWNER CONFIDENCE ${s.confidence}%   CAP ROOM ${money(s.capRoom)}", 25,
            if (s.capRoom < 0) RED else GREY)
        val list = s.expiring
        center(c, "EXPIRING CONTRACTS: RE-SIGN THEM OR THEY WALK", 35, GOLD)
        val pages = maxOf(1, (list.size + 5) / 6)
        listPage %= pages
        list.drop(listPage * 6).take(6).forEachIndexed { i, p ->
            val y = 44 + i * 18
            btn(c, mid - 36, y, 224, "${p.player.role} ${p.shortName}  ${p.overall} OVR  AGE ${p.age}  ${money(s.asking(p))}", 16) {
                showPlayer(p)
            }
            btn(c, mid + 114, y, 68, "RE-SIGN", 16) {
                note = if (s.resign(p)) { save(); "${p.shortName} STAYS." } else "NOT ENOUGH CAP ROOM."
            }
        }
        if (list.isEmpty()) center(c, "NOBODY LEFT TO DECIDE ON.", 90, GREY)
        center(c, note, 154, CREAM)
        if (pages > 1) btn(c, mid - 111, 166, 70, "PAGE ${listPage + 1}/$pages") { listPage = (listPage + 1) % pages }
        if (s.offers.isNotEmpty()) btn(c, mid - 37, 166, 70, "JOB OFFERS") { go(Page.OFFERS) }
        btn(c, mid + 74, 166, 140, "FREE AGENCY >") {
            if (s.fired) go(Page.OFFERS) else twice("fa") {
                s.startFreeAgency()
                go(Page.MARKET)
                save()
            }
        }
        btn(c, mid, 184, 80, "BACK", 14) { back() }
    }

    private fun offers(c: Canvas) {
        val s = season
        center(c, if (s.fired) "YOU ARE OUT OF A JOB" else "JOB OFFERS", 8, GOLD, 2)
        center(c, if (s.fired) "PICK YOUR NEXT CLUB." else "TAKE ONE, OR STAY WITH ${s.team}.", 26, GREY)
        s.offers.forEachIndexed { i, abbr ->
            val club = s.club(abbr)
            val line = "$abbr   ${s.record(abbr).text}   OVR ${club.rating}   CAP ROOM ${money(s.cap - club.payroll)}"
            btn(c, mid, 44 + i * 30, 240, line, 24) {
                twice(abbr) { s.accept(abbr); draft = null; scroll = null; go(Page.REVIEW); save() }
            }
        }
        center(c, note, 150, CREAM)
        if (!s.fired) btn(c, mid, 176, 90, "BACK") { back() }
    }

    private fun signNote(p: Pro): String {
        val s = season
        return when {
            s.refuses(p) -> "HE WON'T JOIN A LOSING CLUB."
            s.sign(p) -> { save(); "${p.shortName} SIGNS!" }
            s.men.size >= Season.ROSTER_MAX -> "YOUR ROSTER IS FULL."
            else -> "NOT ENOUGH CAP ROOM."
        }
    }

    private fun market(c: Canvas) {
        val s = season
        if (s.stage == Stage.DRAFT) return go(Page.DRAFT)
        if (s.stage != Stage.FREE_AGENCY) return go(Page.HUB)
        center(c, "FREE AGENCY  -  WAVE ${s.faWave + 1} OF 3", 3, GOLD)
        center(c, "CAP ROOM ${money(s.capRoom)}   ROSTER ${s.men.size}/${Season.ROSTER_MAX}   NEEDS: " +
            s.needs.joinToString(" ") { it.name }, 12, GREY)
        btn(c, mid, 21, 80, "POS: ${roleFilter?.name ?: "ALL"}", 14) {
            roleFilter = Role.values().getOrNull((roleFilter?.ordinal ?: -1) + 1)
            listPage = 0
        }
        val list = s.freeAgents.filter { roleFilter == null || it.player.role == roleFilter }.sortedByDescending { it.overall }
        val pages = maxOf(1, (list.size + 5) / 6)
        listPage %= pages
        list.drop(listPage * 6).take(6).forEachIndexed { i, p ->
            val y = 38 + i * 19
            btn(c, mid - 36, y, 224, "${p.player.role} ${p.shortName}  ${p.overall} OVR  AGE ${p.age}  ${money(s.asking(p))}", 17) {
                showPlayer(p)
            }
            btn(c, mid + 114, y, 68, "SIGN", 17) { note = signNote(p) }
        }
        center(c, note, 155, CREAM)
        btn(c, mid - 111, 168, 24, "<") { listPage = (listPage + pages - 1) % pages }
        center(c, "${listPage + 1}/$pages", 174, x = mid - 82)
        btn(c, mid - 53, 168, 24, ">") { listPage = (listPage + 1) % pages }
        btn(c, mid + 74, 168, 140, if (s.faWave >= 2) "TO THE DRAFT >" else "NEXT WAVE >") {
            s.nextWave()
            if (s.stage == Stage.DRAFT) go(Page.DRAFT)
            save()
        }
        btn(c, mid, 185, 80, "BACK", 13) { back() }
    }

    // ---- trades and the office ----

    private fun openTrade(shop: Pro?) {
        give.clear(); get.clear(); givePage = 0; getPage = 0
        shop?.let { give.add(it) }
        go(Page.TRADE)
    }

    private fun label(item: Any) = when (item) {
        is Pro -> "${item.player.role} ${item.name.substringAfter(' ').take(9)} ${item.overall} ${Math.round(item.salary)}M"
        is Pick -> "Y${item.year} R${item.round} PICK" + if (item.owner != item.original) " (${item.original})" else ""
        else -> ""
    }

    private fun column(c: Canvas, cx: Int, items: List<Any>, chosen: MutableSet<Any>, at: Int, turn: (Int) -> Unit) {
        val pages = maxOf(1, (items.size + 6) / 7)
        val shown = at % pages
        items.drop(shown * 7).take(7).forEachIndexed { i, item ->
            val y = 36 + i * 16
            if (item in chosen) renderer.fill(c, cx - 73, y - 1, 146, 16, FLAG_YELLOW)
            btn(c, cx, y, 144, (if (item in chosen) "> " else "") + label(item), 14) {
                if (inspect && item is Pro) showPlayer(item)
                else if (!chosen.remove(item) && chosen.size < 5) chosen.add(item)
                note = ""
            }
        }
        btn(c, cx, 149, 90, "MORE ${shown + 1}/$pages", 13) { turn((shown + 1) % pages) }
    }

    private fun trade(c: Canvas) {
        val s = season
        val others = s.clubs.filter { it.abbr != s.team }
        partner %= others.size
        val them = others[partner]
        // Anyone who has moved since he was picked drops out.
        give.retainAll((s.men + s.tradablePicks(s.team)).toSet())
        get.retainAll((them.men + s.tradablePicks(them.abbr)).toSet())
        center(c, "CAP ${money(s.capRoom)}", 4, GREY, x = mid - 110)
        center(c, "${them.abbr} ${s.record(them.abbr).text} OVR ${them.rating}", 4, GOLD)
        btn(c, mid - 62, 12, 24, "<", 13) { partner = (partner + others.size - 1) % others.size; get.clear(); getPage = 0 }
        btn(c, mid + 62, 12, 24, ">", 13) { partner = (partner + 1) % others.size; get.clear(); getPage = 0 }
        btn(c, mid, 12, 90, if (inspect) "TAP: DETAILS" else "TAP: SELECT", 13) { inspect = !inspect }
        center(c, "YOU SEND", 28, CREAM, x = mid - 75)
        center(c, "THEY SEND", 28, CREAM, x = mid + 75)
        column(c, mid - 75, s.tradablePicks(s.team) + s.men.sortedByDescending { it.overall }, give, givePage) { givePage = it }
        column(c, mid + 75, s.tradablePicks(them.abbr) + them.men.sortedByDescending { it.overall }, get, getPage) { getPage = it }
        center(c, note, 165, CREAM)
        val offer = s.offerParts()
        if (offer != null) btn(c, mid - 82, 174, 110, "${s.offer!!.club} OFFER: R${offer.second.round}", 14) {
            note = "${s.offer!!.club}: ROUND ${offer.second.round} PICK FOR ${offer.first.shortName}."
            twice("offer") { note = if (s.acceptOffer()) { save(); "DEAL DONE." } else "THE OFFER FELL THROUGH." }
        }
        btn(c, mid + 26, 174, 90, if (s.tradesOpen) "PROPOSE" else "DEADLINE PASSED", 14) {
            val gm = give.filterIsInstance<Pro>(); val gp = give.filterIsInstance<Pick>()
            val tm = get.filterIsInstance<Pro>(); val tp = get.filterIsInstance<Pick>()
            val no = s.refusal(them.abbr, gm, gp, tm, tp)
            if (no != null) note = no else {
                s.trade(them.abbr, gm, gp, tm, tp)
                give.clear(); get.clear(); draft = null
                note = "DEAL DONE."
                save()
            }
        }
        btn(c, mid + 112, 174, 70, "BACK", 14) { back() }
    }

    private fun office(c: Canvas) {
        val s = season
        center(c, "${s.team} FRONT OFFICE", 4, GOLD, 2)
        center(c, "BUDGET $${s.funds}M     OWNER CONFIDENCE ${s.confidence}%", 17)
        center(c, if (s.year == 1) "GOAL THIS YEAR: EVALUATE THE ROSTER." else "GOAL THIS YEAR: WIN ${s.goal()} GAMES.", 26, GREY)
        Facility.values().forEachIndexed { i, f ->
            val y = 36 + i * 30
            val level = s.levels[i]
            text(c, "${f.label}  LEVEL $level/$MAX_LEVEL", mid - 148, y + 3, GOLD)
            text(c, f.blurb, mid - 148, y + 13, GREY)
            btn(c, mid + 100, y, 96, if (level >= MAX_LEVEL) "MAXED" else "UPGRADE $${s.upgradeCost(f)}M", 22) {
                note = if (s.upgrade(f)) { save(); "UPGRADED." } else "THE BUDGET WON'T COVER IT."
            }
        }
        fun coach(x: Coach?) = if (x == null) "VACANT" else "${x.name} ${"*".repeat(x.level)}"
        btn(c, mid - 75, 128, 144, "OFF. COORD: ${coach(s.oc)}", 18) { hiringOffense = true; go(Page.STAFF) }
        btn(c, mid + 75, 128, 144, "DEF. COORD: ${coach(s.dc)}", 18) { hiringOffense = false; go(Page.STAFF) }
        center(c, note, 152, CREAM)
        btn(c, mid - 96, 176, 90, "CAREER") { go(Page.HISTORY) }
        btn(c, mid, 176, 90, "HOW IT WORKS") { go(Page.GUIDE) }
        btn(c, mid + 96, 176, 90, "BACK") { back() }
    }

    private fun staff(c: Canvas) {
        val s = season
        center(c, if (hiringOffense) "OFFENSIVE COORDINATOR" else "DEFENSIVE COORDINATOR", 8, GOLD, 2)
        center(c, "BUDGET $${s.funds}M", 24)
        center(c, "MORE STARS: BETTER RESULTS AND FASTER GROWTH.", 34, GREY)
        s.candidates(hiringOffense).forEachIndexed { i, x ->
            btn(c, mid, 48 + i * 30, 220, "${x.name}  ${"*".repeat(x.level)}  -  HIRE FOR $${x.price}M", 24) {
                note = if (s.hire(hiringOffense, x)) { save(); "WELCOME, ${x.name}." } else "THE BUDGET WON'T COVER HIM."
            }
        }
        center(c, note, 150, CREAM)
        btn(c, mid, 176, 90, "BACK") { back() }
    }

    private fun history(c: Canvas) {
        val s = season
        center(c, "YOUR CAREER", 6, GOLD, 2)
        if (s.history.isEmpty()) center(c, "NOTHING WRITTEN YET.", 90, GREY)
        s.history.takeLast(10).reversed().forEachIndexed { i, h ->
            center(c, "YEAR ${h.year}  ${h.team}  ${h.record}  ${h.finish}  -  CHAMPS: ${h.champion}", 28 + i * 13,
                if (h.finish == "CHAMPIONS") GOLD else CREAM)
        }
        btn(c, mid, 176, 90, "BACK") { back() }
    }

    private fun guide(c: Canvas) {
        center(c, "HOW IT WORKS", 6, GOLD, 2)
        listOf("PLAY YOUR GAMES OR SIM THEM. SEVEN PER CONFERENCE",
            "REACH THE PLAYOFFS.",
            "AFTER THE SEASON: RE-SIGN, THEN FREE AGENCY,",
            "THEN THE DRAFT. UNSIGNED MEN WALK.",
            "TRADES ARE OPEN UNTIL WEEK 9 AND IN THE OFFSEASON.",
            "AGE CATCHES EVERYONE. ROOKIES GROW. RIVALS TOO.",
            "WIN MORE THAN THE OWNER'S GOAL TO KEEP YOUR JOB.",
            "WIN BIG AND OTHER CLUBS WILL CALL.",
            "WINS, PLAYOFFS AND TITLES FILL YOUR BUDGET.",
            "THE CAREER SAVES AFTER EVERY DECISION.",
        ).forEachIndexed { i, line -> center(c, line, 30 + i * 13) }
        btn(c, mid, 176, 90, "BACK") { back() }
    }

    // ---- draft ----

    private fun currentDraft(): Draft {
        val s = season
        val real = s.stage == Stage.DRAFT
        draft?.let { if (it.real == real) return it }
        return s.makeDraft(real).also { draft = it; boardPage = 0; chosen = null }
    }

    private fun take(d: Draft, p: Prospect) {
        d.pick(p)
        if (d.real) { season.draftLog.add("P${p.id}"); save() }
    }

    private fun draftPage(c: Canvas) {
        val d = currentDraft()
        if (!d.done) return draftBoard(c, d)
        center(c, if (d.real) "DRAFT COMPLETE" else "MOCK DRAFT COMPLETE", 10, GOLD, 2)
        d.picks.filter { it.team == season.team }.take(8).forEachIndexed { i, pick ->
            val p = pick.prospect
            val ovr = if (d.real) "${p.player.overall}" else "~${p.seenOverall}"
            center(c, "ROUND ${pick.round}: ${p.role.name} ${season.prospectName(p.id)}  $ovr OVR  CEILING ${p.seenPotential}" +
                if (p.scouted) "" else "?", 32 + i * 12)
        }
        center(c, if (d.real) "" else "PRACTICE ONLY. NOBODY JOINS YOUR CLUB.", 130, GREY)
        if (d.real) btn(c, mid, 144, 160, "START YEAR ${season.year + 1}", 24) {
            season.finishDraft(d)
            draft = null
            scroll = null
            newsPage = 0
            go(Page.HUB)
            save()
        } else btn(c, mid - 96, 176, 90, "NEW CLASS") { draft = null }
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
            roleFilter = Role.values().getOrNull((roleFilter?.ordinal ?: -1) + 1)
            boardPage = 0
        }
        btn(c, mid - 37, 11, 70, "GRADE: $grade", 15) { gradeFilter = (gradeFilter + 1) % GRADES.size; boardPage = 0 }
        btn(c, mid + 37, 11, 70, "SORT: ${SORTS[sortBy]}", 15) { sortBy = (sortBy + 1) % SORTS.size; boardPage = 0 }
        if (!d.real) btn(c, mid + 111, 11, 70, "NEW CLASS", 15) { draft = null }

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
        btn(c, mid - 12, 177, 86, "AUTO PICK") {
            val before = d.board.toList()
            d.autoPick()?.let {
                note = "STAFF TOOK ${it.role.name} ${season.prospectName(it.id)}"
                if (d.real && it in before) { season.draftLog.add("P${it.id}"); save() }
            }
        }
        btn(c, mid + 64, 177, 62, "RESULTS") { resultRound = 1; resultPage = 0; go(Page.RESULTS) }
        btn(c, mid + 123, 177, 48, "BACK") { back() }
        if (note.isNotEmpty()) center(c, note, 170, CREAM)
    }

    private fun prospectPage(c: Canvas) {
        val d = draft ?: return go(Page.DRAFT)
        val p = chosen?.takeIf { it in d.board } ?: return go(Page.DRAFT)
        val mystery = !p.scouted
        center(c, "${season.prospectName(p.id)}  -  ${p.role.name}", 4, GOLD, 2)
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
            if (d.scout(p)) { if (d.real) { season.draftLog.add("S${p.id}"); save() } }
            else if (!p.scouted) note = "NO SCOUTS LEFT THIS DRAFT."
        }
        btn(c, mid, 176, 90, "DRAFT HIM", 18) { take(d, p); chosen = null; go(Page.DRAFT) }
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
        center(c, "HEADLINES", 4, GOLD, 2)
        if (all.isEmpty()) center(c, "A QUIET WEEK. SO FAR.", 90, GREY)
        all.drop(newsPage * 4).take(4).forEachIndexed { i, h ->
            val y = 18 + i * 39
            val left = mid - 148
            renderer.panel(c, left, y, 296, 36, OUTLINE)
            renderer.fill(c, left + 2, y + 2, 4, 32, tint(h.kind))
            val at = if (h.week == 0) "OFFSEASON" else season.weekName(h.week - 1)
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
    }
}
