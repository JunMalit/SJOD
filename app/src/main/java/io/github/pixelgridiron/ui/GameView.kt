package io.github.pixelgridiron.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import io.github.pixelgridiron.engine.Actor
import io.github.pixelgridiron.engine.Announcer
import io.github.pixelgridiron.engine.Voice
import io.github.pixelgridiron.engine.CpuDrive
import io.github.pixelgridiron.engine.Difficulty
import io.github.pixelgridiron.engine.Flag
import io.github.pixelgridiron.engine.YARD
import io.github.pixelgridiron.engine.GOAL
import io.github.pixelgridiron.engine.Foul
import io.github.pixelgridiron.engine.Health
import io.github.pixelgridiron.engine.PlayEnd
import io.github.pixelgridiron.engine.PlayResult
import io.github.pixelgridiron.engine.foulOdds
import io.github.pixelgridiron.engine.DriveEvent
import io.github.pixelgridiron.engine.Kick
import io.github.pixelgridiron.engine.League
import io.github.pixelgridiron.engine.Match
import io.github.pixelgridiron.engine.MatchDay
import io.github.pixelgridiron.engine.Move
import io.github.pixelgridiron.engine.lateralTo
import io.github.pixelgridiron.engine.Adjust
import io.github.pixelgridiron.engine.skillMove
import io.github.pixelgridiron.engine.Phase
import io.github.pixelgridiron.engine.PlayCall
import io.github.pixelgridiron.engine.PlaySim
import io.github.pixelgridiron.engine.Player
import io.github.pixelgridiron.engine.Rosters
import io.github.pixelgridiron.engine.Tempo
import io.github.pixelgridiron.engine.Tier
import io.github.pixelgridiron.engine.Side
import kotlin.math.abs
import kotlin.math.hypot

private enum class Screen { MENU, HELP, PLAY, PAT_CHOICE, KICK, CPU, HALFTIME, FINAL, PAUSED, COACH, ROSTER, STARS, TEAMS, SEASON, SETTINGS }

private class Button(val x: Int, val y: Int, val w: Int, val h: Int, val label: String, val action: () -> Unit) {
    fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
}

/** Owns the game loop, the screen flow and touch input. */
class GameView(context: Context) : View(context), Choreographer.FrameCallback {
    private val renderer = Renderer()
    init { Sprites.load(resources); League.reroll() }
    /** Team select: an index into the league, or -1 for a random club. */
    private var homePick = -1
    private var awayPick = -1
    private var ratingCache = HashMap<String, io.github.pixelgridiron.engine.TeamRatings>()
    private var playedSeconds = 0f
    private var hardCounts = 0
    private var countQuarter = 0
    private var bigPlay = false
    /** Field and players. */
    private var world: Bitmap = Bitmap.createBitmap(360, 200, Bitmap.Config.ARGB_8888)
    private var worldCanvas = Canvas(world)
    /** Everything above the jersey numbers. */
    private var buffer: Bitmap = Bitmap.createBitmap(360, 200, Bitmap.Config.ARGB_8888)
    private var bufferCanvas = Canvas(buffer)
    private var worldUsed = false
    private val scalePaint = Paint().apply { isFilterBitmap = false }
    private val target = Rect()
    private var scale = 1f

    private var screen = Screen.MENU
    private val season = SeasonScreens(renderer,
        { c, cx, y, w, label, h, action -> button(c, cx, y, w, label, h, action) },
        { INJURY_RATES[injuryLevel] }, java.io.File(context.filesDir, "career.sjod"),
        { day -> startSeasonGame(day) }) { screen = Screen.MENU }
    /** Set while you play a season game yourself. */
    private var matchDay: MatchDay? = null
    private var lastDragX = 0f
    private var pausedFrom = Screen.PLAY
    private var quarterMinutes = 2
    private var difficulty = Difficulty.NORMAL
    private var match = Match()
    private var sim: PlaySim? = null
    private var bullet = false
    /** Seconds left showing the new arc after a lob / bullet switch before the snap. */
    private var arcPreview = 0f
    private var rosters = Rosters(League.seed)
    private val prefs = context.getSharedPreferences("sjod", Context.MODE_PRIVATE)
    /** 0 low, 1 realistic, 2 high. */
    private var flagLevel = prefs.getInt("flags", 1).coerceIn(0, 2)
    /** 0 cupcake up to 4 dangerous. */
    private var injuryLevel = prefs.getInt("injuries", 4).coerceIn(0, 4)
    /** Which main menu slider the finger is on: 0 none, 1 flags, 2 injuries. */
    private var sliding = 0
    /** Where everyone stood when the last play was blown dead, for no huddle. */
    private var lastSpots: List<Pair<Float, Float>>? = null
    private var playClock = PLAY_CLOCK
    private var lineUpTime = 0f
    private var notice = ""
    private var noticeTime = 0f
    private var rosterDefense = false
    /** The finger that is aiming; a second one can still press buttons. */
    private var activePointer = 0
    /** The finger on the skill stick, or -1. */
    private var joyPointer = -1
    private var joyDx = 0f
    private var joyDy = 0f
    private var joyHeld = 0f
    /** How far the finger is from the middle of the stick. */
    private var joyRaw = 0f
    /** Time since the thumb left the center, and the furthest it got. */
    private var joyAway = 0f
    private var joyPeakX = 0f
    private var joyPeakY = 0f
    private var hintTime = 0f
    /** Held long enough: the stick now steers our man. */
    private var joyRunning = false
    /** The current touch began while our man had the ball. */
    private var downInCarry = false
    private var kick: Kick? = null
    private val booth = Announcer()
    private var boothOn = prefs.getBoolean("booth", true)
    private var captionsTop = prefs.getBoolean("captionsTop", true)
    /** 0..4, small to large. */
    private var captionSize = prefs.getInt("captionSize", 1).coerceIn(0, 4)
    private var settingsFrom = Screen.MENU
    private var kickCalled = false
    private var drive: List<DriveEvent> = emptyList()
    private var driveShown = 0
    private var timer = 0f
    private var clock = 0f
    private var camera = 0f
    private val buttons = mutableListOf<Button>()

    private var running = false
    private var lastNanos = 0L
    private var accumulator = 0f

    private var downX = 0f
    private var downY = 0f
    private var dragX = 0f
    private var dragY = 0f
    private var touching = false
    private var gestureUsed = false
    private var aiming = false
    /** The finger went down on the quarterback before the snap. */
    private var grabbedQb = false

    fun resume() {
        if (running) return
        running = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun pause() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        if (screen == Screen.PLAY || screen == Screen.KICK || screen == Screen.CPU) openPause()
    }

    /** Handles the back button. Returns false when the app should close. */
    fun back(): Boolean {
        when (screen) {
            Screen.MENU -> return false
            Screen.SEASON -> if (!season.back()) screen = Screen.MENU
            Screen.HELP, Screen.TEAMS -> screen = Screen.MENU
            Screen.FINAL -> if (matchDay != null) leaveSeasonGame() else screen = Screen.MENU
            Screen.PAUSED -> screen = pausedFrom
            Screen.SETTINGS -> screen = settingsFrom
            Screen.COACH -> screen = Screen.PLAY
            Screen.ROSTER, Screen.STARS -> screen = Screen.COACH
            else -> openPause()
        }
        invalidate()
        return true
    }

    private fun openPause() {
        if (screen == Screen.PAUSED) return
        pausedFrom = screen
        screen = Screen.PAUSED
        touching = false
        aiming = false
        joyPointer = -1
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        val width = (200f * w / h).toInt().coerceIn(300, 480)
        renderer.width = width
        buffer = Bitmap.createBitmap(width, 200, Bitmap.Config.ARGB_8888)
        bufferCanvas = Canvas(buffer)
        world = Bitmap.createBitmap(width, 200, Bitmap.Config.ARGB_8888)
        worldCanvas = Canvas(world)
        scale = minOf(w / width.toFloat(), h / 200f)
        val tw = (width * scale).toInt()
        val th = (200 * scale).toInt()
        target.set((w - tw) / 2, (h - th) / 2, (w + tw) / 2, (h + th) / 2)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastNanos == 0L) 0f else ((frameTimeNanos - lastNanos) / 1e9f).coerceAtMost(0.1f)
        lastNanos = frameTimeNanos
        accumulator += dt
        while (accumulator >= STEP) {
            update(STEP)
            accumulator -= STEP
        }
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    // ---- game flow ----

    private fun pickName(pick: Int) = if (pick < 0) "RANDOM" else League.teams[pick].abbr

    private fun newGame() {
        fun choose(pick: Int, not: String?) = if (pick >= 0) League.teams[pick].abbr
            else League.teams.map { it.abbr }.filter { it != not }.random()
        val home = choose(homePick, if (awayPick >= 0) League.teams[awayPick].abbr else null)
        val away = choose(awayPick, home)
        startMatch(home, away)
    }

    private fun startSeasonGame(day: MatchDay) {
        val team = season.team ?: return
        startMatch(team, day.opponent, day)
    }

    private fun leaveSeasonGame() {
        matchDay = null
        season.open()
        screen = Screen.SEASON
    }

    private fun startMatch(home: String, away: String, day: MatchDay? = null) {
        matchDay = day
        HOME = uniform(home)
        AWAY = uniform(away, clash(home, away))
        match = Match(quarterMinutes * 60, season.difficulty.takeIf { day != null } ?: difficulty)
        match.flagRate = FLAG_RATES[flagLevel]
        rosters = day?.rosters ?: Rosters(League.seed, home, away)
        rosters.quarterSeconds = match.quarterSeconds
        match.cpuEdge = day?.cpuEdge ?: (1f + (League.ratings(away).offense - League.ratings(home).defense) * 0.008f)
        lastSpots = null
        booth.reset(home, away)
        playedSeconds = 0f
        hardCounts = 0
        countQuarter = 1
        bigPlay = false
        nextSnap()
    }

    /** Every exhibition reshuffles the league's ratings for the next one. */
    private fun finishMatch() {
        screen = Screen.FINAL
        booth.over(match)
        val day = matchDay
        if (day != null) season.record(day, match.playerScore, match.cpuScore)
        else {
            League.reroll()
            ratingCache.clear()
        }
    }

    /** Decides which screen comes next from the state of the match. */
    private fun advance() {
        when {
            match.gameOver -> finishMatch()
            match.halftimePending -> { screen = Screen.HALFTIME; booth.halftime(match) }
            match.awaitingConversion && match.possession == Side.PLAYER -> screen = Screen.PAT_CHOICE
            match.possession == Side.CPU -> startCpuDrive()
            else -> nextSnap()
        }
    }

    private fun startCpuDrive() {
        drive = CpuDrive.play(match, HOME.name, AWAY.name)
        driveShown = 1
        timer = 0f
        screen = Screen.CPU
        drive.firstOrNull()?.let { booth.drive(it.text) }
    }

    private fun nextSnap() {
        // Time on the game clock heals. Overtime has no clock, so each play counts for a little.
        val played = if (match.isOvertime) playedSeconds + 15f
            else (match.quarter - 1) * match.quarterSeconds + (match.quarterSeconds - match.clock)
        val back = rosters.recover((played - playedSeconds).coerceAtLeast(0f))
        playedSeconds = played
        if (back.isNotEmpty()) announce(back.joinToString("  "))
        if (match.quarter != countQuarter) { countQuarter = match.quarter; hardCounts = 0 }
        val play = PlaySim(match.los, match.firstDownAt, match.difficulty.cpuSkill, match.rng, rosters, match.foulOdds(), match.down, tension(), stadiumPulse())
        play.bullet = bullet
        play.momentum = bigPlay
        if (match.tempo != Tempo.NO_HUDDLE) play.huddle()
        else if (!match.awaitingConversion) lastSpots?.let { play.hustleFrom(it) }
        lastSpots = null
        playClock = PLAY_CLOCK
        lineUpTime = 0f
        hintTime = 0f
        // Tired legs late in the game.
        play.injuryRisk = (if (match.quarter >= 4) 1.25f else 1f) * INJURY_RATES[injuryLevel]
        sim = play
        arcPreview = 0f
        camera = cameraFor(play)
        timer = 0f
        screen = Screen.PLAY
    }

    /** Fourth down, or the last plays of a close game. */
    private fun tension(): Float {
        val late = match.isOvertime || match.quarter == 4 && match.clock < match.quarterSeconds * 0.35f &&
            abs(match.playerScore - match.cpuScore) <= 8
        return if (match.down == 4 || late) 1f else 0f
    }

    /** How loud it is: late, close, big downs, the red zone and momentum swings. */
    private fun stadiumPulse(): Float {
        val close = abs(match.playerScore - match.cpuScore) <= 8
        var p = 0.1f + match.heat * 0.25f
        if (match.quarter >= 4) p += 0.2f
        if (close && match.quarter >= 3) p += 0.15f
        if (match.down == 3) p += 0.15f
        if (match.down == 4) p += 0.3f
        if (match.los >= 80f) p += 0.1f
        if (close && (match.isOvertime || match.quarter == 4 && match.clock < match.quarterSeconds * 0.35f)) p = 1f
        return p.coerceIn(0f, 1f)
    }

    private fun endPlay(play: PlaySim) {
        val conversion = match.awaitingConversion
        play.result?.let { match.apply(it, clockRan = true, flag = play.flag) }
        val sameDrive = !conversion && match.possession == Side.PLAYER && !match.awaitingConversion &&
            !match.halftimePending
        lastSpots = if (sameDrive) play.actors.map { it.x to it.y } else null
        play.result?.let { if (it.end != PlayEnd.DEAD) bigPlay = sameDrive && it.spot - play.los / YARD >= 20f }
        advance()
    }

    private fun announce(text: String) {
        notice = text
        noticeTime = 2.5f
    }

    private fun startKick() {
        kick = Kick(if (match.awaitingConversion) 20 else match.fieldGoalDistance())
        screen = Screen.KICK
        timer = 0f
        kickCalled = false
        booth.kickSetup(kick!!.distance, match.awaitingConversion)
    }

    private fun cameraFor(play: PlaySim): Float {
        val view = renderer.width / Renderer.SCALE_X
        val carrier = play.carrier
        val focus = when {
            play.ball.inAir -> play.ball.x - view * 0.5f
            // A returner heads the other way, so give him room in front.
            carrier != null && !carrier.offense -> carrier.x - view * 0.7f
            else -> (carrier ?: play.qb).x - view * 0.28f
        }
        return focus.coerceIn(-10f * YARD, GOAL + 10f * YARD - view)
    }

    private fun update(dt: Float) {
        clock += dt
        if (screen != Screen.PAUSED && screen != Screen.SETTINGS) booth.tick(dt)
        when (screen) {
            Screen.PLAY -> {
                val play = sim ?: return
                play.update(dt)
                booth.watch(play, match, dt)
                updateStick(play, dt)
                if (arcPreview > 0f) arcPreview -= dt
                if (noticeTime > 0f) noticeTime -= dt
                updateClocks(play, dt)
                if (sim !== play) return
                camera += (cameraFor(play) - camera) * (dt * 6f).coerceAtMost(1f)
                // Let the play wind down; a tap skips ahead.
                val wait = if (match.tempo == Tempo.NO_HUDDLE) 2f else 3.2f
                // Give the referee time to explain.
                val total = if (play.flag != null) PlaySim.ANNOUNCE_AT + 4f
                    else if (play.injury != null) 4.5f else wait
                if (play.phase == Phase.OVER && play.overTime > total) endPlay(play)
            }
            Screen.KICK -> {
                val k = kick ?: return
                k.update(dt)
                if (k.stage == Kick.Stage.DONE) {
                    if (!kickCalled) { kickCalled = true; booth.kickResult(k.good) }
                    timer += dt
                    if (timer > 1.5f) {
                        if (match.awaitingConversion) match.finishConversion(if (k.good) 1 else 0)
                        else match.fieldGoal(k.good)
                        advance()
                    }
                }
            }
            Screen.CPU -> {
                timer += dt
                if (timer > 0.9f && driveShown < drive.size) {
                    driveShown++
                    timer = 0f
                    booth.drive(drive[driveShown - 1].text)
                }
                if (driveShown >= drive.size) booth.idle(match)
            }
            else -> {}
        }
    }

    private fun updateClocks(play: PlaySim, dt: Float) {
        when (play.phase) {
            Phase.PRE_SNAP -> {
                lineUpTime += dt
                if (play.isSet) hintTime += dt
                // A beat before the clock starts to drain, to think about a timeout.
                if (lineUpTime > 1f) match.preSnapTick(dt, !play.isSet)
                if (match.awaitingConversion || play.motioning) return
                playClock -= dt
                if (playClock <= 0f) {
                    val late = Flag(Foul.DELAY, true, play.qb.player.number, match.los, 26f)
                    match.apply(PlayResult(PlayEnd.DEAD, match.los, 0f), clockRan = true, flag = late)
                    advance()
                    announce("DELAY OF GAME - 5 YARDS")
                }
            }
            Phase.DROPBACK, Phase.PASS, Phase.CARRY -> if (!match.awaitingConversion) match.liveTick(dt)
            Phase.OVER -> {}
        }
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        buttons.clear()
        buffer.eraseColor(0)
        renderer.pulse = 0f
        worldUsed = false
        drawScreen(bufferCanvas, screen)
        canvas.drawColor(OUTLINE)
        if (worldUsed) {
            canvas.drawBitmap(world, null, target, scalePaint)
            renderer.drawTags(canvas, target.left.toFloat(), target.top.toFloat(), scale, clock)
        }
        canvas.drawBitmap(buffer, null, target, scalePaint)
        if (boothOn) drawCaption(canvas)
    }

    /**
     * Captions are drawn at screen resolution so they can be smaller than the game's own text.
     * Each screen has its own spots so they don't cover what matters.
     */
    private fun drawCaption(canvas: Canvas) {
        val preview = screen == Screen.SETTINGS
        val (voice, text, loud) = if (preview) Triple(Voice.MAC, "THIS IS HOW THE BOOTH WILL LOOK!", false)
            else booth.current?.let { Triple(it.voice, it.text, it.excited) } ?: return
        // Where the box hangs from, or sits on, in game pixels.
        val (top, bottom) = when (screen) {
            Screen.PLAY -> 29 to 153
            Screen.KICK -> 16 to 178
            Screen.CPU -> 53 to 169
            Screen.HALFTIME -> 16 to 190
            Screen.FINAL -> 102 to 120
            Screen.SETTINGS -> 24 to 172
            else -> return
        }
        val size = CAPTION_SIZES[captionSize] * if (loud) 1.35f else 1f
        val px = Math.round(size * scale).coerceAtLeast(2)
        val limit = (renderer.width * scale * 0.72f / px).toInt()
        val lines = ArrayList<String>()
        var line = "${voice.name}:"
        for (word in text.split(' ')) {
            if (PixelFont.width("$line $word") > limit) { lines.add(line); line = word } else line = "$line $word"
        }
        lines.add(line)
        val w = lines.maxOf { PixelFont.width(it, px) } + 4 * px
        val h = lines.size * 7 * px + px
        val x = target.centerX() - w / 2
        val y = target.top + if (captionsTop) (top * scale).toInt() else (bottom * scale).toInt() - h
        renderer.fill(canvas, x, y, w, h, 0xB01D1922.toInt())
        val color = if (voice == Voice.MAC) GOLD else DOC_BLUE
        lines.forEachIndexed { i, s ->
            PixelFont.draw(canvas, renderer.paint, s, target.centerX() - PixelFont.width(s, px) / 2,
                y + px + i * 7 * px, color, px)
        }
    }

    private fun openSettings() {
        settingsFrom = screen
        screen = Screen.SETTINGS
    }

    private fun button(c: Canvas, cx: Int, y: Int, w: Int, label: String, h: Int = 18, action: () -> Unit) {
        val b = Button(cx - w / 2, y, w, h, label, action)
        buttons.add(b)
        renderer.panel(c, b.x, b.y, b.w, b.h)
        PixelFont.centered(c, renderer.paint, label, cx, y + (h - 5) / 2, CREAM, 1)
    }

    private fun title(c: Canvas, text: String, y: Int, scale: Int = 3, color: Int = GOLD) =
        PixelFont.centered(c, renderer.paint, text, renderer.width / 2, y, color, scale)

    private fun dim(c: Canvas) = renderer.fill(c, 0, 0, renderer.width, 200, 0xB01D1922.toInt())

    private fun drawScreen(c: Canvas, which: Screen) {
        val mid = renderer.width / 2
        when (which) {
            Screen.MENU -> {
                renderer.field(c, GOAL / 2 - renderer.width / Renderer.SCALE_X / 2, null, null)
                dim(c)
                title(c, "SOMEBODY JUMP", 14, 3)
                title(c, "OFFSIDES, DAMN!", 34, 3)
                button(c, mid, 62, 130, "EXHIBITION MATCH", 22) { screen = Screen.TEAMS }
                button(c, mid, 86, 130, "PLAY SEASON MODE", 16) { season.open(); screen = Screen.SEASON }
                button(c, mid, 104, 130, "QUARTER: $quarterMinutes MIN", 15) { quarterMinutes = quarterMinutes % 3 + 1 }
                button(c, mid, 121, 130, "CPU: ${difficulty.name}", 14) {
                    difficulty = Difficulty.values()[(difficulty.ordinal + 1) % Difficulty.values().size]
                }
                drawSlider(c, mid - 72, SLIDER_Y, "FLAGS: ${FLAG_NAMES[flagLevel]}", flagLevel, 3)
                drawSlider(c, mid + 72, SLIDER_Y, "INJURIES: ${INJURY_NAMES[injuryLevel]}", injuryLevel, 5)
                button(c, mid - 72, 167, 140, "HOW TO PLAY") { screen = Screen.HELP }
                button(c, mid + 72, 167, 140, "SETTINGS") { openSettings() }
            }
            Screen.HELP -> {
                renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
                title(c, "HOW TO PLAY", 8, 2)
                listOf("TAP YOUR RUNNING BACK TO CALL A RUN.",
                    "DRAG THE QB TO SNAP, PULL BACK, LET GO TO THROW.",
                    "THROW BACKWARDS TO SCRAMBLE.",
                    "AUDIBLE CHANGES THE ROUTES.",
                    "RUNNING: SWIPE UP OR DOWN TO JUKE.",
                    "SWIPE FORWARD TO DIVE, BACK TO STIFF ARM.",
                    "STICK: FLICK UP OR DOWN TO SPIN, AHEAD TO TRUCK,",
                    "BACK: HURDLE. TAP: STIFF ARM. DRAG + HOLD: RUN.",
                    "STICK: PUSH TO WALK, PAST THE RING TO SPRINT.",
                    "TAP A TEAMMATE BEHIND YOU TO LATERAL.",
                    "PASS IN AIR: SWIPE UP ATTACK, AHEAD RUN, DOWN SECURE.",
                    "KICKS: TAP FOR AIM, TAP FOR POWER.",
                    "TAP GRASS FOR LOB OR BULLET. PA FAKES A RUN.",
                    "TAP THE CENTER FOR A HARD COUNT.",
                    "COACH: TIMEOUTS, TEMPO AND ROSTER.").forEachIndexed { i, line ->
                    title(c, line, 22 + i * 10, 1, CREAM)
                }
                button(c, mid, 172, 80, "BACK") { screen = Screen.MENU }
            }
            Screen.TEAMS -> drawTeams(c)
            Screen.SETTINGS -> {
                renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
                title(c, "SETTINGS", 6, 2)
                button(c, mid, 66, 150, "ANNOUNCERS: ${if (boothOn) "ON" else "OFF"}", 20) {
                    boothOn = !boothOn
                    prefs.edit().putBoolean("booth", boothOn).apply()
                }
                button(c, mid, 90, 150, "CAPTIONS: ${if (captionsTop) "TOP" else "BOTTOM"}", 20) {
                    captionsTop = !captionsTop
                    prefs.edit().putBoolean("captionsTop", captionsTop).apply()
                }
                drawSlider(c, mid, CAPTION_SLIDER_Y, "CAPTION SIZE: ${captionSize + 1}", captionSize, 5)
                button(c, mid, 176, 80, "BACK", 20) { screen = settingsFrom }
            }
            Screen.SEASON -> season.draw(c)
            Screen.PLAY -> drawPlay(c)
            Screen.PAT_CHOICE -> {
                renderer.field(c, GOAL + 10f * YARD - renderer.width / Renderer.SCALE_X, null, null)
                dim(c)
                renderer.scoreboard(c, match)
                title(c, "TOUCHDOWN!", 46, 4)
                button(c, mid, 100, 130, "KICK EXTRA POINT", 24) { startKick() }
                button(c, mid, 132, 130, "GO FOR 2", 24) { nextSnap() }
            }
            Screen.KICK -> {
                val k = kick ?: return
                renderer.kick(c, k, if (match.awaitingConversion) "EXTRA POINT" else "${k.distance} YARD FIELD GOAL")
            }
            Screen.CPU -> drawCpu(c)
            Screen.HALFTIME -> {
                renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
                title(c, "HALFTIME", 40, 4)
                title(c, "${HOME.name} ${match.playerScore} - ${match.cpuScore} ${AWAY.name}", 90, 2, CREAM)
                button(c, mid, 130, 110, "SECOND HALF", 24) {
                    match.halftimePending = false
                    // The break is worth half a quarter of rest.
                    rosters.recover(match.quarterSeconds * 0.5f).let { if (it.isNotEmpty()) announce(it.joinToString("  ")) }
                    advance()
                }
            }
            Screen.FINAL -> {
                renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
                val word = if (match.playerScore > match.cpuScore) "YOU WIN!" else "YOU LOSE"
                title(c, word, 36, 5)
                title(c, "FINAL  ${match.playerScore} - ${match.cpuScore}", 84, 2, CREAM)
                if (matchDay != null) button(c, mid, 140, 110, "CONTINUE", 24) { leaveSeasonGame() }
                else {
                    button(c, mid, 122, 110, "PLAY AGAIN", 24) { startMatch(HOME.name, AWAY.name) }
                    button(c, mid, 154, 110, "MAIN MENU", 24) { screen = Screen.MENU }
                }
            }
            Screen.COACH -> drawCoach(c)
            Screen.ROSTER -> drawRoster(c)
            Screen.STARS -> drawStars(c)
            Screen.PAUSED -> {
                drawScreen(c, pausedFrom)
                buttons.clear()
                dim(c)
                title(c, "PAUSED", 50, 4)
                button(c, mid, 96, 110, "RESUME", 24) { screen = pausedFrom }
                button(c, mid, 126, 110, "SETTINGS", 24) { openSettings() }
                button(c, mid, 156, 110, "QUIT GAME", 24) {
                    if (matchDay != null) leaveSeasonGame() else screen = Screen.MENU
                }
            }
        }
    }

    private fun drawTeams(c: Canvas) {
        val w = renderer.width
        renderer.fill(c, 0, 0, w, 200, NAVY)
        title(c, "EXHIBITION", 6, 3)
        fun column(cx: Int, heading: String, pick: Int, set: (Int) -> Unit) {
            val n = League.teams.size
            title2(c, heading, cx, 30, CREAM)
            if (pick >= 0) {
                val team = uniform(League.teams[pick].abbr)
                renderer.fill(c, cx - 31, 45, 62, 34, OUTLINE)
                renderer.fill(c, cx - 29, 47, 58, 20, team.jersey)
                renderer.fill(c, cx - 29, 67, 58, 5, team.helmet)
                renderer.fill(c, cx - 29, 72, 58, 5, team.pants)
                PixelFont.centered(c, renderer.paint, team.name, cx, 52, CREAM, 2)
            } else {
                renderer.panel(c, cx - 31, 45, 62, 34, OUTLINE)
                PixelFont.centered(c, renderer.paint, "?", cx, 55, GOLD, 3)
            }
            button(c, cx - 46, 52, 22, "<") { set(if (pick <= -1) n - 1 else pick - 1) }
            button(c, cx + 46, 52, 22, ">") { set(if (pick >= n - 1) -1 else pick + 1) }
            val r = if (pick < 0) null else League.teams[pick].abbr.let { a -> ratingCache.getOrPut(a) { League.ratings(a) } }
            listOf("OFF" to r?.offense, "DEF" to r?.defense, "OVR" to r?.overall).forEachIndexed { i, (label, value) ->
                PixelFont.draw(c, renderer.paint, "$label  ${value ?: "??"}", cx - 22, 87 + i * 14,
                    if (i == 2) GOLD else CREAM, 2)
            }
            button(c, cx, 132, 70, "RANDOM") { set(-1) }
        }
        column(w / 4 + 6, "YOU", homePick) { homePick = it }
        column(w * 3 / 4 - 6, "CPU", awayPick) { awayPick = it }
        title(c, "VS", 58, 2, GOLD)
        button(c, w / 2, 158, 110, "KICK OFF", 22) { newGame() }
        button(c, w / 2, 182, 60, "BACK", 14) { screen = Screen.MENU }
    }

    private fun pauseButton(c: Canvas) {
        buttons.add(Button(renderer.width - 28, 0, 28, 22, "||") { openPause() })
        renderer.fill(c, renderer.width - 14, 3, 3, 8, CREAM)
        renderer.fill(c, renderer.width - 8, 3, 3, 8, CREAM)
    }

    private fun drawPlay(c: Canvas) {
        val play = sim ?: return
        val aim = if (aiming && play.phase == Phase.DROPBACK) aimPoint(play) else null
        val conversion = match.awaitingConversion
        worldUsed = true
        val pulse = stadiumPulse()
        renderer.pulse = pulse
        renderer.beat = clock
        renderer.field(worldCanvas, camera, match.los, if (conversion) null else match.firstDownAt)
        val preview = if (arcPreview > 0f && play.phase == Phase.PRE_SNAP) (play.qb.x + 16f) to play.qb.y else null
        renderer.play(worldCanvas, c, play, HOME, AWAY, camera, aim, clock, preview, lineUpTime < TRACKER_SECONDS)
        renderer.scoreboard(c, match, right = if (conversion) "2 PT TRY" else match.downText())
        pauseButton(c)
        val meter = renderer.width - 68
        renderer.panel(c, meter, 16, 65, 9, OUTLINE)
        PixelFont.draw(c, renderer.paint, "PULSE", meter + 3, 18, CREAM, 1)
        val throb = if (pulse > 0.6f && (clock * (2f + pulse * 4f)).toInt() % 2 == 0) CREAM else RED
        renderer.fill(c, meter + 26, 19, (36 * pulse).toInt(), 3, if (pulse > 0.6f) throb else GOLD)
        val right = renderer.width - 38
        if (play.phase == Phase.PRE_SNAP) {
            val hint = when {
                play.motioning -> "JET MOTION!"
                play.call == PlayCall.JET && play.isSet -> "JET: TAP THE WR, OR THE RB TO FAKE IT"
                !play.isSet -> if (play.huddled) "HUDDLE - TAP TO BREAK" else "NO HUDDLE - GET SET!"
                match.down == 1 && !conversion && hintTime < HINT_SECONDS -> "TAP RB TO RUN - DRAG QB TO PASS"
                else -> null
            }
            if (hint != null) {
                renderer.panel(c, renderer.width / 2 - 92, 16, 185, 11, OUTLINE)
                title(c, hint, 19, 1, GOLD)
            }
            if (!conversion) {
                val seconds = kotlin.math.ceil(playClock).toInt()
                renderer.panel(c, 3, 17, 30, 14, OUTLINE)
                title2(c, seconds.toString(), 18, 19, if (seconds <= 5) RED else CREAM)
            }
            if (play.isSet && !play.motioning) {
                button(c, 38, 176, 66, "AUDIBLE") { play.newRoutes() }
                button(c, 108, 176, 66, if (play.playAction) "PA: ON" else "PA: OFF") { play.playAction = !play.playAction }
                title(c, play.formation, 165, 1, CREAM)
                if (match.down == 4 && !conversion) {
                    button(c, right, 176, 66, "PUNT") { booth.punt(); match.punt(); advance() }
                }
                if (!conversion && match.fieldGoalDistance() <= 60) {
                    button(c, right - 72, 176, 66, "FIELD GOAL") { startKick() }
                }
            }
            button(c, right, 155, 66, "COACH") { screen = Screen.COACH }
        }
        if (play.phase == Phase.OVER) {
            title(c, play.message, 52, 3)
            if (play.flag == null) title(c, "VS ${play.scheme.label}", 70, 1, GREY)
            if (play.overTime > 0.3f) button(c, right, 155, 66, "COACH") { screen = Screen.COACH }
        } else if (play.flashTime > 0f) title(c, play.flash, 47, 1, CREAM)
        if (noticeTime > 0f) title(c, notice, 84, 2, CREAM)
        if (stickShown(play)) renderer.joystick(c, JOY_X, JOY_Y, joyDx.toInt(), joyDy.toInt(), play.canMove,
            if (joyPointer >= 0 && !joyRunning) joyHeld / HOLD_SECONDS else 0f, joyRunning, clock,
            sprint = joyRunning && joyRaw > Renderer.JOY_RADIUS)
        drawFlag(c, play)
        play.injury?.let { hurt ->
            if (play.phase == Phase.OVER && play.overTime > 0.8f) {
                renderer.panel(c, renderer.width / 2 - 125, 139, 250, 13, OUTLINE)
                renderer.cross(c, renderer.width / 2 - 116, 145, Health.OUT)
                title(c, "INJURY: #${hurt.number} ${hurt.role.name} - EST. RETURN: ${hurt.estimate}", 143, 1, CREAM)
            }
        }
    }

    private fun drawFlag(c: Canvas, play: PlaySim) {
        val flag = play.flag ?: return
        val over = play.phase == Phase.OVER
        val jumped = flag.foul == Foul.OFFSIDE || flag.foul == Foul.NEUTRAL_ZONE
        if (over && jumped && !flag.byOffense && play.overTime > 0.4f) {
            renderer.confetti(c, play.overTime)
            val color = if ((play.overTime * 6).toInt() % 2 == 0) GOLD else CREAM
            title(c, "SOMEBODY JUMPED OFFSIDES!!", 124, 2, color)
        }
        val result = play.result
        if (!play.announced || result == null) {
            renderer.panel(c, 36, 17, 34, 14, FLAG_YELLOW)
            PixelFont.draw(c, renderer.paint, "FLAG", 39, 19, OUTLINE, 2)
            return
        }
        val ruling = match.rule(result, flag)
        val team = if (flag.byOffense) HOME.name else AWAY.name
        renderer.referee(c, flag.foul.label, "$team  #${flag.number}", ruling.summary)
    }

    private fun drawSlider(c: Canvas, cx: Int, y: Int, label: String, level: Int, count: Int) {
        val step = 92 / (count - 1)
        val left = cx - 46
        renderer.panel(c, cx - 70, y, 140, 27)
        PixelFont.centered(c, renderer.paint, label, cx, y + 4, CREAM, 1)
        renderer.fill(c, left, y + 17, 92, 3, OUTLINE)
        for (i in 0 until count) renderer.fill(c, left + i * step - 1, y + 14, 3, 9, GREY)
        renderer.fill(c, left + level * step - 4, y + 13, 9, 11, OUTLINE)
        renderer.fill(c, left + level * step - 3, y + 14, 7, 9, FLAG_YELLOW)
    }

    private fun slide(x: Float) {
        if (sliding == 3) {
            captionSize = Math.round((x - (renderer.width / 2 - 46)) / 23f).coerceIn(0, 4)
            prefs.edit().putInt("captionSize", captionSize).apply()
            return
        }
        val left = renderer.width / 2 + (if (sliding == 1) -72 else 72) - 46
        if (sliding == 1) {
            flagLevel = Math.round((x - left) / 46f).coerceIn(0, 2)
            prefs.edit().putInt("flags", flagLevel).apply()
        } else {
            injuryLevel = Math.round((x - left) / 23f).coerceIn(0, 4)
            prefs.edit().putInt("injuries", injuryLevel).apply()
        }
    }

    private fun title2(c: Canvas, text: String, cx: Int, y: Int, color: Int) =
        PixelFont.centered(c, renderer.paint, text, cx, y, color, 2)

    private fun drawCoach(c: Canvas) {
        val play = sim ?: return
        val mid = renderer.width / 2
        renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
        renderer.scoreboard(c, match, right = if (match.awaitingConversion) "2 PT TRY" else match.downText())
        title(c, "COACH", 22, 3)
        val pending = if (play.phase == Phase.OVER) play.result else null
        val canCall = play.flag == null && match.canTimeout(pending)
        val timeout = if (canCall) "TIMEOUT (${match.timeouts} LEFT)"
            else if (match.timeouts == 0) "NO TIMEOUTS LEFT" else "TIMEOUTS: ${match.timeouts} - CLOCK STOPPED"
        button(c, mid, 44, 170, timeout, 20) {
            if (canCall && match.callTimeout(pending)) {
                announce("TIMEOUT!")
                playClock = PLAY_CLOCK
                screen = Screen.PLAY
            }
        }
        button(c, mid, 67, 170, "TEMPO: ${match.tempo.label}", 20) {
            match.tempo = Tempo.values()[(match.tempo.ordinal + 1) % Tempo.values().size]
        }
        title(c, when (match.tempo) {
            Tempo.STANDARD -> "A LITTLE CLOCK COMES OFF BETWEEN PLAYS"
            Tempo.CHEW -> "A LOT OF CLOCK COMES OFF BETWEEN PLAYS"
            Tempo.NO_HUDDLE -> "SPRINT TO THE LINE AND SNAP WHEN SET"
        }, 90, 1, GREY)
        button(c, mid, 98, 170, "PLAYBOOK - COMING SOON", 20) {}
        button(c, mid, 121, 170, "STARS & X FACTORS", 20) { screen = Screen.STARS }
        button(c, mid, 144, 170, "VIEW ROSTER", 20) { screen = Screen.ROSTER }
        button(c, mid, 172, 110, "BACK TO FIELD", 20) { screen = Screen.PLAY }
    }

    /** Who is special, what he does, and how close each X factor is to The Zone. */
    private fun drawStars(c: Canvas) {
        val w = renderer.width
        renderer.fill(c, 0, 0, w, 200, NAVY)
        title(c, if (rosterDefense) "${AWAY.name} DEFENSE" else "${HOME.name} OFFENSE", 4, 2)
        val left = (w - 284) / 2
        val elite = (if (rosterDefense) 11..21 else 0..10)
            .filter { rosters.inSlot(it).tier != Tier.NORMAL }
            .sortedByDescending { rosters.inSlot(it).overall }
        var y = 20
        fun text(s: String, x: Int, color: Int) = PixelFont.draw(c, renderer.paint, s, left + x, y, color, 1)
        for (slot in elite) {
            val p = rosters.inSlot(slot)
            renderer.number(c, p.number.toString(), left + 2, y, p.tier, clock)
            text(p.role.name, 16, CREAM)
            p.ability?.let { text("${it.label}: ${it.blurb}", 32, CREAM) }
            y += 8
            p.zone?.let { zone ->
                val state = rosters.zoneState(slot)
                text(if (state.active) "IN THE ZONE!" else "${state.progress}/${zone.goal}", 32, GOLD)
                text(zone.objective, 84, if (state.active) GREY else CREAM)
                y += 7
                text("${zone.buff}: ${zone.buffBlurb}", 32, GOLD)
                y += 7
                text("LOST IF: ${zone.knockout}", 32, GREY)
                y += 7
            }
            y += 4
        }
        button(c, w / 2 - 66, 180, 120, if (rosterDefense) "OUR OFFENSE" else "THEIR DEFENSE", 16) {
            rosterDefense = !rosterDefense
        }
        button(c, w / 2 + 66, 180, 120, "BACK", 16) { screen = Screen.COACH }
    }

    private fun drawRoster(c: Canvas) {
        val w = renderer.width
        renderer.fill(c, 0, 0, w, 200, NAVY)
        title(c, if (rosterDefense) "${AWAY.name} DEFENSE" else "${HOME.name} OFFENSE", 4, 2)
        val left = (w - 290) / 2
        val slots = if (rosterDefense) 11..21 else 0..10
        if (!rosterDefense) rosters.inSlot(0).let {
            title(c, "QB COMPOSURE ${it.cmp}  THROW ON RUN ${it.tor}", 15, 1, GREY)
        }
        // Starters, with the man filling in under anyone who is out.
        val lines = slots.flatMap { slot ->
            val health = rosters.health(slot)
            val starter = if (health == Health.OUT) rosters.starter(slot) else rosters.inSlot(slot)
            val first = Triple(starter, health, false)
            if (health == Health.OUT) listOf(first, Triple(rosters.inSlot(slot), Health.FINE, true)) else listOf(first)
        }
        val step = minOf(13, 152 / lines.size)
        lines.forEachIndexed { i, (p, health, sub) ->
            val y = 21 + i * step
            val color = if (health == Health.OUT) GREY else if (sub) GOLD else CREAM
            fun text(s: String, x: Int) = PixelFont.draw(c, renderer.paint, s, left + x, y, color, 1)
                        text(p.role.name, 30)
            text("OVR ${p.overall}", 46)
            text("ST${p.sta}", 76)
            renderer.number(c, p.number.toString(), left + (if (sub) 6 else 0) + 4, y, p.tier, clock)
            if (health == Health.OUT) text("INJURED - OUT", 98)
            else p.keyStats().forEachIndexed { n, (name, value) -> text("$name $value", 98 + n * 48) }
            renderer.cross(c, left - 8, y + 2, health)
        }
        button(c, w / 2 - 66, 176, 120, if (rosterDefense) "OUR OFFENSE" else "THEIR DEFENSE") {
            rosterDefense = !rosterDefense
        }
        button(c, w / 2 + 66, 176, 120, "BACK") { screen = Screen.COACH }
    }

    private fun drawCpu(c: Canvas) {
        val shown = drive.take(driveShown)
        val now = shown.lastOrNull() ?: return
        renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
        val s = Math.ceil(now.clock.toDouble()).toInt()
        val time = if (now.quarter > 4) "OT" else "Q${now.quarter} ${s / 60}:${(s % 60).toString().padStart(2, '0')}"
        renderer.scoreboard(c, match, now.playerScore, now.cpuScore, time)
        pauseButton(c)
        // Mini field: the CPU attacks left to right.
        val left = 30
        val w = renderer.width - 60
        renderer.fill(c, left - 12, 22, w + 24, 30, 0xFF4F8A4B.toInt())
        renderer.fill(c, left - 12, 22, 12, 30, AWAY.jerseyShade)
        renderer.fill(c, left + w, 22, 12, 30, HOME.jerseyShade)
        for (i in 0..10) renderer.fill(c, left + w * i / 10, 22, 1, 30, 0x90F4F1E8.toInt())
        val bx = left + (w * now.los / 100f).toInt()
        c.drawBitmap(Sprites.ball, (bx - 4).toFloat(), 33f, renderer.paint)
        shown.takeLast(7).forEachIndexed { i, e ->
            title(c, e.text, 62 + i * 14, 1, if (e === now) GOLD else CREAM)
        }
        val done = driveShown >= drive.size
        button(c, renderer.width / 2, 170, 100, if (done) "CONTINUE" else "SKIP", 22) {
            if (done) advance() else { driveShown = drive.size; booth.drive(drive.last().text) }
        }
    }

    // ---- input ----

    private fun stickShown(play: PlaySim) =
        play.phase == Phase.CARRY && play.carrier?.offense == true ||
            play.phase == Phase.DROPBACK && !play.isRunPlay

    private fun stickPress(id: Int, x: Float, y: Float): Boolean {
        val play = sim ?: return false
        if (screen != Screen.PLAY || !stickShown(play) || hypot(x - JOY_X, y - JOY_Y) > Renderer.JOY_RADIUS + 12) return false
        if (joyPointer >= 0) return true
        joyPointer = id
        joyDx = 0f; joyDy = 0f
        joyRaw = 0f
        joyPeakX = 0f; joyPeakY = 0f
        joyHeld = 0f
        joyAway = 0f
        joyRunning = false
        return true
    }

    private fun stickMove(x: Float, y: Float) {
        val dx = x - JOY_X
        val dy = y - JOY_Y
        val d = hypot(dx, dy)
        joyRaw = d
        val k = if (d > KNOB_REACH) KNOB_REACH / d else 1f
        joyDx = dx * k; joyDy = dy * k
        if (d >= FLICK_REACH && d > hypot(joyPeakX, joyPeakY)) { joyPeakX = dx; joyPeakY = dy }
    }

    /** A quick flick is a move; anything held turns into steering. The passer steers at once. */
    private fun updateStick(play: PlaySim, dt: Float) {
        if (joyPointer >= 0 && !stickShown(play)) joyPointer = -1
        if (joyPointer < 0) { joyRunning = false; play.steer = null; return }
        joyHeld += dt
        val d = hypot(joyDx, joyDy)
        if (!joyRunning) {
            val flicked = joyPeakX != 0f || joyPeakY != 0f
            if (flicked) joyAway += dt
            joyRunning = if (play.phase == Phase.DROPBACK) d > 4f
                else joyAway >= DRAG_SECONDS || !flicked && joyHeld >= HOLD_SECONDS
            if (!joyRunning) return
        }
        // Screen left is downfield.
        // Inside the ring he walks; dragged past it he sprints.
        val push = if (d < 5f) 0f else if (joyRaw > Renderer.JOY_RADIUS) 1f else WALK
        play.steer = if (push == 0f) 0f to 0f else (-joyDx / d * push) to (joyDy / d * push)
    }

    private fun stickRelease() {
        val play = sim
        if (play != null && play.phase != Phase.DROPBACK && !joyRunning) {
            when {
                joyPeakX == 0f && joyPeakY == 0f -> play.skillMove(Move.STIFF_ARM)
                abs(joyPeakY) > abs(joyPeakX) -> play.skillMove(Move.SPIN, if (joyPeakY > 0) 1f else -1f)
                // The offense runs right to left.
                joyPeakX < 0 -> play.skillMove(Move.TRUCK)
                else -> play.skillMove(Move.HURDLE)
            }
        }
        play?.steer = null
        joyRunning = false
        joyPointer = -1
        joyDx = 0f; joyDy = 0f
    }

    /** A tap on a teammate while running pitches him the ball. */
    private fun tapLateral(play: PlaySim) {
        val c = play.carrier ?: return
        if (!c.offense) return
        play.actors.filter { it.offense && it !== c && distanceTo(it, downX, downY) < 18f }
            .minByOrNull { distanceTo(it, downX, downY) }?.let { play.lateralTo(it) }
    }

    private fun aimPoint(play: PlaySim): Pair<Float, Float> =
        play.aimTarget((dragX - downX) * AIM_GAIN_X, -(dragY - downY) * AIM_GAIN_Y)

    private fun distanceTo(a: Actor, x: Float, y: Float) =
        hypot(x - renderer.screenX(a.x, camera), y - (renderer.screenY(a.y) - 8f))

    private fun onPress() {
        val play = sim ?: return
        val skipAfter = if (play.flag != null) PlaySim.ANNOUNCE_AT + 1f
            else if (play.injury != null) 1.6f else 0.9f
        if (play.phase == Phase.OVER && play.overTime > skipAfter) {
            endPlay(play)
            touching = false
            return
        }
        downInCarry = play.phase == Phase.CARRY
        if (play.phase != Phase.PRE_SNAP) return
        if (play.huddled) { play.skipHuddle(); touching = false; return }
        val qb = distanceTo(play.qb, downX, downY)
        grabbedQb = qb < 30f && qb <= distanceTo(play.runningBack, downX, downY)
    }

    private fun switchThrow(play: PlaySim) {
        bullet = !bullet
        play.bullet = bullet
        if (play.phase == Phase.PRE_SNAP) arcPreview = 0.9f
    }

    private fun snapBall(play: PlaySim, run: Boolean) {
        if (!play.isSet || play.motioning) return
        match.snap()
        if (run) play.runPlay() else play.snap()
    }

    /** A tap on open grass switches between lob and bullet. The arc shows which. */
    private fun toggleThrow(play: PlaySim, y: Float = downY) {
        if (y < Renderer.FIELD_TOP || play.isRunPlay) return
        switchThrow(play)
    }

    /** A second finger: a button if there is one there, otherwise a tap on the grass, even mid aim. */
    private fun secondFinger(x: Float, y: Float) {
        if (press(x, y) || screen != Screen.PLAY) return
        val play = sim ?: return
        if (play.phase == Phase.PRE_SNAP || play.phase == Phase.DROPBACK) toggleThrow(play, y)
    }

    private fun press(x: Float, y: Float): Boolean {
        val hit = buttons.lastOrNull { it.contains(x, y) } ?: return false
        buttons.clear()
        hit.action()
        invalidate()
        return true
    }

    private fun bufferX(event: MotionEvent, i: Int) = (event.getX(i) - target.left) / scale
    private fun bufferY(event: MotionEvent, i: Int) = (event.getY(i) - target.top) / scale

    private fun lift(x: Float, y: Float) {
        dragX = x; dragY = y
        if (screen == Screen.PLAY) onRelease()
        touching = false
        aiming = false
    }

    private fun beginTouch(id: Int, x: Float, y: Float) {
        if (press(x, y)) return
        activePointer = id
        touching = true
        gestureUsed = false
        aiming = false
        grabbedQb = false
        downX = x; downY = y; dragX = x; dragY = y
        lastDragX = x
        sliding = if (screen == Screen.MENU && y >= SLIDER_Y && y < SLIDER_Y + 28 && abs(x - renderer.width / 2) < 143) {
            if (x < renderer.width / 2) 1 else 2
        } else if (screen == Screen.SETTINGS && y >= CAPTION_SLIDER_Y && y < CAPTION_SLIDER_Y + 28 &&
            abs(x - renderer.width / 2) < 70) 3 else 0
        if (sliding != 0) slide(x)
        if (screen == Screen.KICK) kick?.tap()
        if (screen == Screen.PLAY) onPress()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = bufferX(event, 0)
                val y = bufferY(event, 0)
                joyPointer = -1
                touching = false
                if (!stickPress(event.getPointerId(0), x, y)) beginTouch(event.getPointerId(0), x, y)
            }
            // A second finger works the buttons while the first one is aiming.
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                val id = event.getPointerId(i)
                val x = bufferX(event, i)
                val y = bufferY(event, i)
                // With a thumb on the stick, the other hand still aims and swipes.
                if (!stickPress(id, x, y)) if (touching) secondFinger(x, y) else beginTouch(id, x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                val j = if (joyPointer >= 0) event.findPointerIndex(joyPointer) else -1
                if (j >= 0) stickMove(bufferX(event, j), bufferY(event, j))
                if (!touching) return true
                if (sliding != 0) slide(bufferX(event, 0))
                val i = event.findPointerIndex(activePointer)
                if (i >= 0) {
                    dragX = bufferX(event, i); dragY = bufferY(event, i)
                    if (screen == Screen.PLAY) onDrag()
                    if (screen == Screen.SEASON) { season.drag(dragX - lastDragX); lastDragX = dragX }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                if (joyPointer >= 0 && event.getPointerId(event.actionIndex) == joyPointer) stickRelease()
                else if (touching && event.getPointerId(event.actionIndex) == activePointer)
                    lift(bufferX(event, event.actionIndex), bufferY(event, event.actionIndex))
            MotionEvent.ACTION_CANCEL -> { touching = false; aiming = false; joyPointer = -1; joyRunning = false; sim?.steer = null }
        }
        return true
    }

    private fun onDrag() {
        val play = sim ?: return
        val dx = dragX - downX
        val dy = dragY - downY
        when (play.phase) {
            // Pulling the quarterback snaps the ball and starts aiming in one motion.
            Phase.PRE_SNAP -> if (grabbedQb && play.isSet && hypot(dx, dy) > 8) {
                snapBall(play, run = false)
                aiming = true
            }
            Phase.DROPBACK -> if (!gestureUsed && !play.isRunPlay && hypot(dx, dy) > 8 && !play.pastLine()) aiming = true
            Phase.CARRY -> if (!gestureUsed && !aiming && hypot(dx, dy) > 14) {
                gestureUsed = true
                when {
                    abs(dy) > abs(dx) -> play.juke(if (dy > 0) 1f else -1f)
                    dx < 0 -> play.dive()
                    else -> play.stiffArm()
                }
            }
            // Swipe while the ball is up to coach the receiver.
            Phase.PASS -> if (!gestureUsed && !aiming && hypot(dx, dy) > 12) {
                gestureUsed = true
                when {
                    abs(dy) > abs(dx) -> play.adjustCatch(if (dy < 0) Adjust.AGGRESSIVE else Adjust.POSSESSION)
                    dx < 0 -> play.adjustCatch(Adjust.RUN_AFTER)
                }
            }
            else -> {}
        }
    }

    private fun onRelease() {
        val play = sim ?: return
        val tap = hypot(dragX - downX, dragY - downY) < 8
        when (play.phase) {
            // Tapping the center is a hard count. Under center he stands right by the passer.
            Phase.PRE_SNAP -> if (tap && distanceTo(play.center, downX, downY) < 12 &&
                distanceTo(play.center, downX, downY) <= distanceTo(play.qb, downX, downY)) {
                if (!match.awaitingConversion && play.hardCount(hardCounts)) hardCounts++
            } else if (tap && play.call == PlayCall.JET && !grabbedQb && distanceTo(play.jetMan, downX, downY) < 18) {
                if (play.isSet && !play.motioning) { match.snap(); play.startJet(true) }
            } else if (tap && distanceTo(play.runningBack, downX, downY) < 22 && !grabbedQb) {
                snapBall(play, run = true)
            } else if (tap && !grabbedQb) toggleThrow(play)
            Phase.DROPBACK -> when {
                tap -> if (distanceTo(play.runningBack, downX, downY) < 22) play.handOff() else toggleThrow(play)
                aiming -> {
                    val (tx, ty) = aimPoint(play)
                    if (play.isBackward(tx)) play.scramble() else play.throwBall(tx, ty)
                }
            }
            Phase.CARRY -> if (tap && downInCarry && !gestureUsed) tapLateral(play)
            else -> {}
        }
    }

    private companion object {
        const val STEP = 1f / 60f
        const val PLAY_CLOCK = 30f
        const val JOY_X = 36
        const val KNOB_REACH = 32f
        const val WALK = 0.55f
        const val JOY_Y = 164
        const val HOLD_SECONDS = 0.3f
        /** A stick dragged and kept down this long steers instead of flicking. */
        const val DRAG_SECONDS = 0.17f
        const val FLICK_REACH = 9f
        const val HINT_SECONDS = 3f
        /** How long the X factor counters show before the snap. */
        const val TRACKER_SECONDS = 4.5f
        /** Multipliers on the NFL rate: high is lively but doesn't decide games. */
        val FLAG_RATES = floatArrayOf(0.4f, 1f, 2.5f)
        val FLAG_NAMES = arrayOf("LOW", "REALISTIC", "HIGH")
        val INJURY_RATES = floatArrayOf(0.1f, 0.3f, 0.5f, 0.75f, 1f)
        val INJURY_NAMES = arrayOf("CUPCAKE", "SOFT", "FAIR", "ROUGH", "DANGEROUS")
        const val SLIDER_Y = 137
        const val CAPTION_SLIDER_Y = 114
        /** Caption pixel size relative to a game pixel. */
        val CAPTION_SIZES = floatArrayOf(0.5f, 0.65f, 0.8f, 1f, 1.2f)
        val DOC_BLUE = 0xFF7FD6FF.toInt()
        /** Yards of throw per buffer pixel of drag. */
        const val AIM_GAIN_X = 0.5f
        const val AIM_GAIN_Y = 0.4f
    }
}
