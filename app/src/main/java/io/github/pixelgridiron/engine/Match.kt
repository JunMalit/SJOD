package io.github.pixelgridiron.engine

import kotlin.random.Random

enum class Side { PLAYER, CPU;
    val other: Side get() = if (this == PLAYER) CPU else PLAYER
}

enum class Difficulty(val cpuSkill: Float) { EASY(0.85f), NORMAL(1.0f), HARD(1.13f) }

/** How a scrimmage play finished. Spots are yards from the offense's own goal line (0..100). */
enum class PlayEnd { TACKLED, OUT_OF_BOUNDS, INCOMPLETE, TOUCHDOWN, SACK, INTERCEPTION, FUMBLE, SAFETY }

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

    private var clockRunning = false
    private var overtimeDrives = 0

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
        if (clockRunning && !isOvertime) {
            val runoff = quarterSeconds / 12f
            // The snap always happens with at least one second left.
            clock = (clock - runoff).coerceAtLeast(1f.coerceAtMost(clock))
        }
        clockRunning = false
    }

    private fun burn(seconds: Float) {
        if (!isOvertime) clock = (clock - seconds).coerceAtLeast(0f)
    }

    /** Applies the outcome of a scrimmage play for the team with the ball. */
    fun apply(result: PlayResult) {
        if (gameOver) return
        if (awaitingConversion) {
            finishConversion(if (result.end == PlayEnd.TOUCHDOWN) 2 else 0)
            return
        }
        burn(result.seconds)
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
            PlayEnd.INCOMPLETE -> nextDown(los, stopsClock = true)
            PlayEnd.OUT_OF_BOUNDS -> nextDown(spot, stopsClock = true)
            PlayEnd.TACKLED, PlayEnd.SACK -> nextDown(spot, stopsClock = false)
        }
        checkPeriodEnd()
    }

    private fun nextDown(spot: Float, stopsClock: Boolean) {
        if (spot <= 0f) { safety(); return }
        los = spot
        clockRunning = !stopsClock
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
}
