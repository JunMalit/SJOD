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
import io.github.pixelgridiron.engine.CpuDrive
import io.github.pixelgridiron.engine.Difficulty
import io.github.pixelgridiron.engine.DriveEvent
import io.github.pixelgridiron.engine.Kick
import io.github.pixelgridiron.engine.Match
import io.github.pixelgridiron.engine.Phase
import io.github.pixelgridiron.engine.PlaySim
import io.github.pixelgridiron.engine.Side
import kotlin.math.abs
import kotlin.math.hypot

private enum class Screen { MENU, HELP, PLAY, PAT_CHOICE, KICK, CPU, HALFTIME, FINAL, PAUSED }

private class Button(val x: Int, val y: Int, val w: Int, val h: Int, val label: String, val action: () -> Unit) {
    fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
}

/** Owns the game loop, the screen flow and touch input. */
class GameView(context: Context) : View(context), Choreographer.FrameCallback {
    private val renderer = Renderer()
    init { Sprites.load(resources) }
    private var buffer: Bitmap = Bitmap.createBitmap(360, 200, Bitmap.Config.ARGB_8888)
    private var bufferCanvas = Canvas(buffer)
    private val scalePaint = Paint().apply { isFilterBitmap = false }
    private val target = Rect()
    private var scale = 1f

    private var screen = Screen.MENU
    private var pausedFrom = Screen.PLAY
    private var quarterMinutes = 2
    private var difficulty = Difficulty.NORMAL
    private var match = Match()
    private var sim: PlaySim? = null
    private var kick: Kick? = null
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
            Screen.HELP, Screen.FINAL -> screen = Screen.MENU
            Screen.PAUSED -> screen = pausedFrom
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
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        val width = (200f * w / h).toInt().coerceIn(300, 480)
        renderer.width = width
        buffer = Bitmap.createBitmap(width, 200, Bitmap.Config.ARGB_8888)
        bufferCanvas = Canvas(buffer)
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

    private fun newGame() {
        match = Match(quarterMinutes * 60, difficulty)
        nextSnap()
    }

    /** Decides which screen comes next from the state of the match. */
    private fun advance() {
        when {
            match.gameOver -> screen = Screen.FINAL
            match.halftimePending -> screen = Screen.HALFTIME
            match.awaitingConversion && match.possession == Side.PLAYER -> screen = Screen.PAT_CHOICE
            match.possession == Side.CPU -> startCpuDrive()
            else -> nextSnap()
        }
    }

    private fun startCpuDrive() {
        drive = CpuDrive.play(match)
        driveShown = 1
        timer = 0f
        screen = Screen.CPU
    }

    private fun nextSnap() {
        val play = PlaySim(match.los, match.firstDownAt, match.difficulty.cpuSkill, match.rng)
        sim = play
        camera = cameraFor(play)
        timer = 0f
        screen = Screen.PLAY
    }

    private fun startKick() {
        kick = Kick(if (match.awaitingConversion) 20 else match.fieldGoalDistance())
        screen = Screen.KICK
        timer = 0f
    }

    private fun cameraFor(play: PlaySim): Float {
        val view = renderer.width / Renderer.SCALE_X
        val focus = when {
            play.ball.inAir -> play.ball.x - view * 0.5f
            else -> (play.carrier ?: play.qb).x - view * 0.28f
        }
        return focus.coerceIn(-10f, 110f - view)
    }

    private fun update(dt: Float) {
        clock += dt
        when (screen) {
            Screen.PLAY -> {
                val play = sim ?: return
                play.update(dt)
                camera += (cameraFor(play) - camera) * (dt * 8f).coerceAtMost(1f)
                if (play.phase == Phase.OVER) {
                    timer += dt
                    if (timer > 1.7f) {
                        play.result?.let { match.apply(it) }
                        advance()
                    }
                }
            }
            Screen.KICK -> {
                val k = kick ?: return
                k.update(dt)
                if (k.stage == Kick.Stage.DONE) {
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
                }
            }
            else -> {}
        }
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        buttons.clear()
        drawScreen(bufferCanvas, screen)
        canvas.drawColor(OUTLINE)
        canvas.drawBitmap(buffer, null, target, scalePaint)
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
                renderer.field(c, 50f - renderer.width / Renderer.SCALE_X / 2, null, null)
                dim(c)
                title(c, "PIXEL GRIDIRON", 24, 4)
                title(c, "${HOME.name} VS ${AWAY.name}", 54, 1, CREAM)
                button(c, mid, 74, 130, "PLAY GAME", 24) { newGame() }
                button(c, mid, 104, 130, "QUARTER: $quarterMinutes MIN") { quarterMinutes = quarterMinutes % 3 + 1 }
                button(c, mid, 126, 130, "CPU: ${difficulty.name}") {
                    difficulty = Difficulty.values()[(difficulty.ordinal + 1) % Difficulty.values().size]
                }
                button(c, mid, 148, 130, "HOW TO PLAY") { screen = Screen.HELP }
            }
            Screen.HELP -> {
                renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
                title(c, "HOW TO PLAY", 8, 2)
                listOf("TAP TO SNAP. AUDIBLE CHANGES THE ROUTES.",
                    "DRAG BACK FROM ANYWHERE TO AIM, LET GO TO THROW.",
                    "TAP YOUR RUNNING BACK EARLY TO HAND OFF.",
                    "SWIPE FORWARD AS QB TO RUN.",
                    "RUNNING: SWIPE UP OR DOWN TO JUKE.",
                    "SWIPE FORWARD TO DIVE, BACK TO STIFF ARM.",
                    "KICKS: TAP FOR AIM, TAP FOR POWER.",
                    "THE CPU'S DRIVES ARE SIMULATED.").forEachIndexed { i, line ->
                    title(c, line, 34 + i * 16, 1, CREAM)
                }
                button(c, mid, 172, 80, "BACK") { screen = Screen.MENU }
            }
            Screen.PLAY -> drawPlay(c)
            Screen.PAT_CHOICE -> {
                renderer.field(c, 110f - renderer.width / Renderer.SCALE_X, null, null)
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
                    advance()
                }
            }
            Screen.FINAL -> {
                renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
                val word = if (match.playerScore > match.cpuScore) "YOU WIN!" else "YOU LOSE"
                title(c, word, 36, 5)
                title(c, "FINAL  ${match.playerScore} - ${match.cpuScore}", 84, 2, CREAM)
                button(c, mid, 122, 110, "PLAY AGAIN", 24) { newGame() }
                button(c, mid, 154, 110, "MAIN MENU", 24) { screen = Screen.MENU }
            }
            Screen.PAUSED -> {
                drawScreen(c, pausedFrom)
                buttons.clear()
                dim(c)
                title(c, "PAUSED", 50, 4)
                button(c, mid, 100, 110, "RESUME", 24) { screen = pausedFrom }
                button(c, mid, 132, 110, "QUIT GAME", 24) { screen = Screen.MENU }
            }
        }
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
        renderer.field(c, camera, match.los, if (conversion) null else match.firstDownAt)
        renderer.play(c, play, HOME, AWAY, camera, aim, clock)
        renderer.scoreboard(c, match, right = if (conversion) "2 PT TRY" else match.downText())
        pauseButton(c)
        if (play.phase == Phase.PRE_SNAP) {
            renderer.panel(c, renderer.width / 2 - 28, 32, 57, 11, OUTLINE)
            title(c, "TAP TO SNAP", 35, 1, GOLD)
            button(c, 38, 176, 66, "AUDIBLE") { play.newRoutes() }
            if (match.down == 4 && !conversion) {
                button(c, renderer.width - 38, 176, 66, "PUNT") { match.punt(); advance() }
            }
            if (!conversion && match.fieldGoalDistance() <= 60) {
                button(c, renderer.width - 110, 176, 66, "FIELD GOAL") { startKick() }
            }
        }
        if (play.phase == Phase.OVER) title(c, play.message, 80, 3)
    }

    private fun drawCpu(c: Canvas) {
        val shown = drive.take(driveShown)
        val now = shown.lastOrNull() ?: return
        renderer.fill(c, 0, 0, renderer.width, 200, NAVY)
        val s = Math.ceil(now.clock.toDouble()).toInt()
        val time = if (now.quarter > 4) "OT" else "Q${now.quarter} ${s / 60}:${(s % 60).toString().padStart(2, '0')}"
        renderer.scoreboard(c, match, now.playerScore, now.cpuScore, time)
        pauseButton(c)
        // Mini field: the CPU attacks right to left.
        val left = 30
        val w = renderer.width - 60
        renderer.fill(c, left - 12, 22, w + 24, 30, 0xFF4F8A4B.toInt())
        renderer.fill(c, left - 12, 22, 12, 30, HOME.jerseyShade)
        renderer.fill(c, left + w, 22, 12, 30, AWAY.jerseyShade)
        for (i in 0..10) renderer.fill(c, left + w * i / 10, 22, 1, 30, 0x90F4F1E8.toInt())
        val bx = left + (w * (100f - now.los) / 100f).toInt()
        c.drawBitmap(Sprites.ball, (bx - 4).toFloat(), 33f, renderer.paint)
        shown.takeLast(7).forEachIndexed { i, e ->
            title(c, e.text, 62 + i * 14, 1, if (e === now) GOLD else CREAM)
        }
        val done = driveShown >= drive.size
        button(c, renderer.width / 2, 170, 100, if (done) "CONTINUE" else "SKIP", 22) {
            if (done) advance() else driveShown = drive.size
        }
    }

    // ---- input ----

    private fun aimPoint(play: PlaySim): Pair<Float, Float> =
        play.aimTarget((dragX - downX) / Renderer.SCALE_X, (dragY - downY) / Renderer.SCALE_Y)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = (event.x - target.left) / scale
        val y = (event.y - target.top) / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = buttons.lastOrNull { it.contains(x, y) }
                if (hit != null) {
                    hit.action()
                    buttons.clear()
                    touching = false
                    invalidate()
                    return true
                }
                touching = true
                gestureUsed = false
                aiming = false
                downX = x; downY = y; dragX = x; dragY = y
                if (screen == Screen.KICK) kick?.tap()
            }
            MotionEvent.ACTION_MOVE -> if (touching) {
                dragX = x; dragY = y
                if (screen == Screen.PLAY) onDrag()
            }
            MotionEvent.ACTION_UP -> if (touching) {
                dragX = x; dragY = y
                if (screen == Screen.PLAY) onRelease()
                touching = false
                aiming = false
            }
            MotionEvent.ACTION_CANCEL -> { touching = false; aiming = false }
        }
        return true
    }

    private fun onDrag() {
        val play = sim ?: return
        val dx = dragX - downX
        val dy = dragY - downY
        when (play.phase) {
            // Pulling backwards aims a pass.
            Phase.DROPBACK -> if (!gestureUsed && dx < -6 && !play.pastLine()) aiming = true
            Phase.CARRY -> if (!gestureUsed && hypot(dx, dy) > 14) {
                gestureUsed = true
                when {
                    abs(dy) > abs(dx) -> play.juke(if (dy > 0) 1f else -1f)
                    dx > 0 -> play.dive()
                    else -> play.stiffArm()
                }
            }
            else -> {}
        }
    }

    private fun onRelease() {
        val play = sim ?: return
        val dx = dragX - downX
        val dy = dragY - downY
        val tap = hypot(dx, dy) < 8
        when (play.phase) {
            Phase.PRE_SNAP -> if (tap) {
                match.snap()
                play.snap()
            }
            Phase.DROPBACK -> when {
                gestureUsed -> {}
                tap -> {
                    // A tap on the running back hands the ball off.
                    val rx = (play.runningBack.x - camera) * Renderer.SCALE_X
                    val ry = renderer.screenY(play.runningBack.y) - 8f
                    if (hypot(downX - rx, downY - ry) < 22) play.handOff()
                }
                aiming && dx < -6 -> {
                    val (tx, ty) = aimPoint(play)
                    play.throwBall(tx, ty)
                }
                !aiming && dx > 20 && dx > abs(dy) -> play.scramble()
            }
            else -> {}
        }
    }

    private companion object {
        const val STEP = 1f / 60f
    }
}
