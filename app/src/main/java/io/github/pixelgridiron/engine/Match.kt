package io.github.pixelgridiron.engine

import kotlin.random.Random

enum class Side { PLAYER, CPU;
    val other: Side get() = if (this == PLAYER) CPU else PLAYER
}

enum class Difficulty(val cpuSkill: Float) { EASY(0.85f), NORMAL(1.0f), HARD(1.13f) }

/** How fast your offense gets the next play off. */
enum class Tempo(val label: String) { STANDARD("STANDARD"), CHEW("CHEW CLOCK"), NO_HUDDLE("NO HUDDLE") }

/** How a scrimmage play finished. Spots are yards from the offense's own goal line (0..100). */
enum class PlayEnd { TACKLED, OUT_OF_BOUNDS, INCOMPLETE, TOUCHDOWN, SACK, INTERCEPTION, FUMBLE, SAFETY,
    /** Blown dead before it started. */
    DEAD }

data class PlayResult(val end: PlayEnd, val spot: Float, val seconds: Float)

/**
 * Rules and score keeping for one game. Pure Kotlin with no Android imports,
 * so it can be unit tested on any computer.
 *
 * [los], [firstDownAt] and [down] always describe the team in [possession].
 */
class Match(
    val quarterSeconds: Int = 120,
    val difficulty: Difficulty = Difficulty.NORMAL,
    val rng: Random = Random.Default,
) {
    var quarter = 1
        private set
    var clock = quarterSeconds.toFloat()
        private set
    var playerScore = 0
        private set
    var cpuScore = 0
        private set
    var possession = Side.PLAYER
        private set
    var los = 25f
        private set
    var firstDownAt = 35f
        private set
    var down = 1
        private set
    var gameOver = false
        private set
    /** Set after a touchdown until the extra point or two point try is resolved. */
    var awaitingConversion = false
        private set
    /** Set when halftime starts; the UI clears it after showing the break. */
    var halftimePending = false

    /** True between an in bounds play and the next snap. */
    var clockRunning = false
        private set
    /** Share of the between plays runoff still to come off the clock. */
    private var runoffShare = 0f
    private var overtimeDrives = 0
    var tempo = Tempo.STANDARD
    var timeouts = TIMEOUTS_PER_HALF
        private set
    /** How often flags fly: 0 is never, 1 is the NFL rate. */
    var flagRate = 0f
    /** Above 1 when the CPU's offense outclasses your defense. */
    var cpuEdge = 1f
    /** 0..1, how worked up the players are after a momentum swing. */
    var heat = 0f
        private set
    /** Grows with each flag and fades with clean snaps. */
    var recentFlags = 0f
        private set
    /** A timeout called after the whistle, before the play was recorded. */
    private var timeoutPending = false

    val isOvertime: Boolean get() = quarter > 4
    val yardsToGo: Float get() = firstDownAt - los
    val isGoalToGo: Boolean get() = firstDownAt >= 100f

    fun score(side: Side) = if (side == Side.PLAYER) playerScore else cpuScore

    private fun addPoints(side: Side, points: Int) {
        if (side == Side.PLAYER) playerScore += points else cpuScore += points
    }

    fun downText(): String {
        val d = when (down) { 1 -> "1ST"; 2 -> "2ND"; 3 -> "3RD"; else -> "4TH" }
        val togo = if (isGoalToGo) "GOAL" else kotlin.math.max(1, Math.round(yardsToGo)).toString()
        return "$d & $togo"
    }

    fun spotText(): String = when {
        los < 49.5f -> "OWN ${Math.round(los).coerceAtLeast(1)}"
        los > 50.5f -> "OPP ${Math.round(100 - los).coerceAtLeast(1)}"
        else -> "MIDFIELD"
    }

    /** Call at the snap. Takes off the time that ran while the teams lined up. */
    fun snap() {
        if (clockRunning) runOff(runoffSeconds() * runoffShare)
        clockRunning = false
        runoffShare = 0f
    }

    /** Game seconds that come off between an in bounds play and the next snap. */
    private fun runoffSeconds(): Float = when {
        possession == Side.CPU -> quarterSeconds / 12f
        tempo == Tempo.CHEW -> quarterSeconds / 7f
        tempo == Tempo.STANDARD -> quarterSeconds / 20f
        // No huddle pays only for the time it takes to line up.
        else -> 0f
    }

    /** The between plays clock never runs out: the snap always gets at least one second. */
    private fun runOff(seconds: Float) {
        if (!isOvertime) clock = (clock - seconds).coerceAtLeast(1f.coerceAtMost(clock))
    }

    /** The ball is live: the clock runs in real time. */
    fun liveTick(dt: Float) = burn(dt)

    /** Teams are lining up with the clock running. Call every frame. */
    fun preSnapTick(dt: Float, hustling: Boolean) {
        if (!clockRunning) return
        if (tempo == Tempo.NO_HUDDLE && possession == Side.PLAYER) {
            if (hustling) runOff(dt)
            return
        }
        val step = (dt / RUNOFF_SHOWN_OVER).coerceAtMost(runoffShare)
        runOff(runoffSeconds() * step)
        runoffShare -= step
    }

    /** [pending] is the result of a play that has ended but is not yet recorded. */
    fun canTimeout(pending: PlayResult? = null): Boolean {
        if (gameOver || awaitingConversion || isOvertime || possession != Side.PLAYER || timeouts <= 0) return false
        if (pending == null) return clockRunning && (runoffShare > 0f || tempo == Tempo.NO_HUDDLE)
        val turnedOver = down >= 4 && pending.spot < firstDownAt - 0.05f
        return !timeoutPending && !turnedOver && (pending.end == PlayEnd.TACKLED || pending.end == PlayEnd.SACK)
    }

    fun callTimeout(pending: PlayResult? = null): Boolean {
        if (!canTimeout(pending)) return false
        timeouts--
        timeoutPending = pending != null
        clockRunning = false
        runoffShare = 0f
        return true
    }

    private fun burn(seconds: Float) {
        if (!isOvertime) clock = (clock - seconds).coerceAtLeast(0f)
    }

    /** Applies the outcome of a scrimmage play for the team with the ball. */
    fun apply(result: PlayResult, clockRan: Boolean = false, flag: Flag? = null) {
        if (gameOver) return
        val gain = result.spot - los
        heat *= 0.75f
        recentFlags *= 0.8f
        if (result.end == PlayEnd.TOUCHDOWN || result.end == PlayEnd.INTERCEPTION || result.end == PlayEnd.FUMBLE ||
            result.end == PlayEnd.SACK && gain < -6f || result.end != PlayEnd.INCOMPLETE && gain >= 25f) heat = 1f
        if (flag != null) {
            recentFlags += 1f
            val ruling = rule(result, flag)
            if (ruling.accepted) {
                enforce(result, ruling, flag, clockRan)
                return
            }
        }
        if (result.end == PlayEnd.DEAD) return
        if (awaitingConversion) {
            finishConversion(if (result.end == PlayEnd.TOUCHDOWN) 2 else 0)
            return
        }
        if (!clockRan) burn(result.seconds)
        val spot = result.spot.coerceIn(0f, 100f)
        when (result.end) {
            PlayEnd.TOUCHDOWN -> touchdown()
            PlayEnd.SAFETY -> safety()
            PlayEnd.INTERCEPTION, PlayEnd.FUMBLE -> if (result.end == PlayEnd.INTERCEPTION && result.spot <= 0f) {
                pickSix()
            } else {
                // The defense takes over where the play ended. An end zone pick is a touchback.
                val newSpot = if (spot >= 100f) 20f else (100f - spot).coerceIn(1f, 99f)
                changePossession(newSpot)
            }
            PlayEnd.DEAD -> {}
            PlayEnd.INCOMPLETE -> nextDown(los, stopsClock = true)
            PlayEnd.OUT_OF_BOUNDS -> nextDown(spot, stopsClock = true)
            PlayEnd.TACKLED, PlayEnd.SACK -> nextDown(spot, stopsClock = false)
        }
        if (timeoutPending) {
            timeoutPending = false
            clockRunning = false
        }
        checkPeriodEnd()
    }

    /**
     * The officials' decision on a flagged play. The team that was fouled gets the
     * better of the penalty and the play, so bad penalties are declined.
     */
    fun rule(result: PlayResult, flag: Flag): Ruling {
        val foul = flag.foul
        val spot = result.spot.coerceIn(0f, 100f)
        val gain = spot - los
        val turnover = result.end == PlayEnd.INTERCEPTION || result.end == PlayEnd.FUMBLE
        val moved = result.end == PlayEnd.TACKLED || result.end == PlayEnd.OUT_OF_BOUNDS
        val touchdown = result.end == PlayEnd.TOUCHDOWN
        val gotFirst = touchdown || moved && spot >= firstDownAt - 0.05f
        val turnedOverOnDowns = down >= 4 && !gotFirst && result.end != PlayEnd.DEAD

        fun declined() = Ruling(false, los, down, firstDownAt, 0, "PENALTY DECLINED")
        fun ruled(newLos: Float, newDown: Int, newFirst: Float, from: Float, what: String): Ruling {
            val yards = Math.round(kotlin.math.abs(newLos - from))
            return Ruling(true, newLos, newDown, newFirst, yards, "$yards YARDS, $what")
        }
        fun firstAt(at: Float, from: Float, what: String = "FIRST DOWN") =
            ruled(at, 1, kotlin.math.min(100f, at + 10f), from, what)
        val replay = "REPLAY ${ordinal(down)} DOWN"

        if (awaitingConversion) {
            val helps = result.end == PlayEnd.DEAD || if (flag.byOffense) touchdown else !touchdown
            return if (helps) Ruling(true, los, down, firstDownAt, foul.yards, "REPLAY THE TRY") else declined()
        }

        if (flag.byOffense) {
            // Flags after the whistle: the play counts, then the yards come off.
            if (foul == Foul.TAUNTING || foul == Foul.ROUGHNESS) {
                if (touchdown) return Ruling(false, los, down, firstDownAt, 0, "TOUCHDOWN STANDS")
                if (turnover || turnedOverOnDowns) return declined()
                val end = if (moved || result.end == PlayEnd.SACK) spot else los
                val at = end - kotlin.math.min(foul.yards.toFloat(), end / 2)
                return if (gotFirst) firstAt(at, end) else ruled(at, down + 1, firstDownAt, end, "${ordinal(down + 1)} DOWN")
            }
            val dead = result.end == PlayEnd.DEAD
            if (!dead && (turnover || result.end == PlayEnd.SAFETY || turnedOverOnDowns ||
                    result.end == PlayEnd.SACK && -gain >= 7f ||
                    result.end == PlayEnd.INCOMPLETE && down == 3)) return declined()
            val at = los - kotlin.math.min(foul.yards.toFloat(), los / 2)
            return ruled(at, down, firstDownAt, los, replay)
        }

        if (touchdown) return Ruling(false, los, down, firstDownAt, 0, "TOUCHDOWN STANDS")
        fun forward(from: Float, yards: Float) = from + kotlin.math.min(yards, (100f - from) / 2)
        return when {
            foul == Foul.DEF_INTERFERENCE -> {
                val at = kotlin.math.max(flag.x, los + 1f).coerceAtMost(99f)
                if (gotFirst && spot >= at) declined() else firstAt(at, los)
            }
            foul.personal -> {
                val end = if (moved && spot > los) spot else los
                firstAt(forward(end, foul.yards.toFloat()), end)
            }
            foul == Foul.DEF_HOLDING -> {
                val at = forward(los, 5f)
                if (gotFirst && spot >= at) declined() else firstAt(at, los)
            }
            else -> {
                // Offside and friends: five yards, same down unless that reaches the marker.
                if (gotFirst || moved && gain >= 7f) return declined()
                val at = forward(los, foul.yards.toFloat())
                if (at >= firstDownAt - 0.05f) firstAt(at, los) else ruled(at, down, firstDownAt, los, replay)
            }
        }
    }

    private fun ordinal(d: Int) = when (d) { 1 -> "1ST"; 2 -> "2ND"; 3 -> "3RD"; else -> "4TH" }

    private fun enforce(result: PlayResult, ruling: Ruling, flag: Flag, clockRan: Boolean) {
        if (!clockRan) burn(result.seconds)
        clockRunning = false
        runoffShare = 0f
        timeoutPending = false
        // A conversion is simply tried again.
        if (awaitingConversion) return
        los = ruling.los
        firstDownAt = ruling.firstDownAt
        down = ruling.down
        if (down > 4) changePossession(100f - los)
        // A half can't end on a defensive foul: the offense gets one more snap.
        if (flag.byOffense) checkPeriodEnd()
    }

    private fun nextDown(spot: Float, stopsClock: Boolean) {
        if (spot <= 0f) { safety(); return }
        los = spot
        clockRunning = !stopsClock
        runoffShare = if (stopsClock) 0f else 1f
        if (los >= firstDownAt - 0.05f) {
            down = 1
            firstDownAt = kotlin.math.min(100f, los + 10f)
        } else if (down >= 4) {
            changePossession(100f - los)
        } else {
            down++
        }
    }

    private fun touchdown() {
        addPoints(possession, 6)
        awaitingConversion = true
        clockRunning = false
        los = 98f
        firstDownAt = 100f
        down = 1
        // Overtime can be decided by the touchdown itself.
        if (isOvertime && overtimeDrives % 2 == 1 && playerScore != cpuScore) {
            val leader = if (playerScore > cpuScore) Side.PLAYER else Side.CPU
            if (leader == possession) { awaitingConversion = false; gameOver = true }
        }
    }

    /** An interception run all the way back. */
    private fun pickSix() {
        possession = possession.other
        if (isOvertime) {
            // The defense was level or ahead already, so this wins it.
            addPoints(possession, 6)
            gameOver = true
        } else {
            touchdown()
        }
    }

    /** points: 0 (missed), 1 (kick) or 2 (scrimmage play). */
    fun finishConversion(points: Int) {
        if (!awaitingConversion) return
        addPoints(possession, points)
        awaitingConversion = false
        changePossession(25f)
        checkPeriodEnd()
    }

    private fun safety() {
        addPoints(possession.other, 2)
        changePossession(35f)
    }

    fun fieldGoalDistance(): Int = Math.round(100f - los) + 17

    fun fieldGoal(good: Boolean, seconds: Float = 5f) {
        if (gameOver) return
        burn(seconds)
        if (good) {
            addPoints(possession, 3)
            changePossession(25f)
        } else {
            changePossession((100f - los + 7f).coerceIn(20f, 99f))
        }
        checkPeriodEnd()
    }

    /** Punts the ball and returns the yard line where the other team starts. */
    fun punt(): Float {
        burn(8f)
        var landing = los + 38 + rng.nextInt(13)
        if (landing >= 100f) landing = 80f
        val start = (100f - landing).coerceIn(1f, 99f)
        changePossession(start)
        checkPeriodEnd()
        return start
    }

    private fun changePossession(newLos: Float) {
        clockRunning = false
        if (isOvertime) {
            overtimeDrives++
            // Each pair of overtime drives: whoever leads afterwards wins.
            if (overtimeDrives % 2 == 0 && playerScore != cpuScore) gameOver = true
            setDrive(possession.other, 75f)
        } else {
            setDrive(possession.other, newLos)
        }
    }

    private fun setDrive(side: Side, start: Float) {
        possession = side
        los = start
        down = 1
        firstDownAt = kotlin.math.min(100f, start + 10f)
    }

    private fun checkPeriodEnd() {
        // A conversion is always played, even with no time left.
        if (gameOver || awaitingConversion || isOvertime || clock > 0f) return
        when (quarter) {
            1, 3 -> { quarter++; clock = quarterSeconds.toFloat() }
            2 -> {
                quarter = 3
                clock = quarterSeconds.toFloat()
                clockRunning = false
                halftimePending = true
                timeouts = TIMEOUTS_PER_HALF
                setDrive(Side.CPU, 25f)
            }
            4 -> if (playerScore != cpuScore) {
                gameOver = true
            } else {
                quarter = 5
                clock = 0f
                clockRunning = false
                overtimeDrives = 0
                setDrive(Side.PLAYER, 75f)
            }
        }
    }

    private companion object {
        const val TIMEOUTS_PER_HALF = 3
        /** Real seconds the runoff takes to tick away on screen. */
        const val RUNOFF_SHOWN_OVER = 4f
    }
}
