package io.github.pixelgridiron.engine

/** One line of the play-by-play shown while the CPU has the ball. */
data class DriveEvent(val text: String, val los: Float, val quarter: Int, val clock: Float,
                      val playerScore: Int, val cpuScore: Int)

/**
 * The CPU's possessions are simulated, the player only takes the field on offense.
 * Runs snaps through the same [Match] rules until the drive ends.
 */
object CpuDrive {
    fun play(match: Match, us: String = "HOME", them: String = "AWAY"): List<DriveEvent> {
        val events = mutableListOf<DriveEvent>()
        fun log(text: String) = events.add(
            DriveEvent(text, match.los, match.quarter, match.clock, match.playerScore, match.cpuScore))

        val skill = match.difficulty.cpuSkill * match.cpuEdge
        val rng = match.rng
        log("CPU BALL AT ${match.spotText()}")

        var guard = 0
        while (match.possession == Side.CPU && !match.gameOver && !match.halftimePending && guard++ < 60) {
            if (match.awaitingConversion) {
                val good = rng.nextFloat() < 0.93f
                match.finishConversion(if (good) 1 else 0)
                log(if (good) "EXTRA POINT GOOD" else "EXTRA POINT MISSED")
                continue
            }
            val lateHalf = (match.quarter == 2 || match.quarter == 4) && match.clock <= 8f
            val trailingLate = match.quarter == 4 && match.cpuScore < match.playerScore &&
                match.clock < match.quarterSeconds * 0.5f
            val kickRange = match.fieldGoalDistance() <= 52

            if (kickRange && (lateHalf && match.playerScore - match.cpuScore <= 3 || match.down == 4 && !(trailingLate && match.playerScore - match.cpuScore > 3))) {
                val dist = match.fieldGoalDistance()
                val good = rng.nextFloat() < (1.25f - dist / 80f) * skill
                match.fieldGoal(good)
                log("$dist YD FIELD GOAL ${if (good) "IS GOOD" else "NO GOOD"}")
                continue
            }
            if (match.down == 4 && !(match.yardsToGo <= 1.5f && match.los > 50f) && !trailingLate) {
                match.punt()
                log("CPU PUNTS")
                continue
            }

            match.snap()
            val foul = pickFoul(match.foulOdds(), rng)
            val byOffense = when (foul) {
                Foul.FALSE_START, Foul.OFF_HOLDING, Foul.OFF_INTERFERENCE, Foul.BLOCK_IN_BACK -> true
                Foul.TAUNTING -> rng.nextBoolean()
                else -> false
            }
            fun flagAt(x: Float) = foul?.let {
                Flag(it, byOffense, if (byOffense) 60 + rng.nextInt(30) else 20 + rng.nextInt(80), x, FIELD_WIDTH / 2)
            }
            fun announce(result: PlayResult, flag: Flag) {
                val ruling = match.rule(result, flag)
                log("FLAG: ${flag.foul.label}, ${if (flag.byOffense) them else us} #${flag.number}. " +
                    if (ruling.accepted) "${ruling.yards} YDS" else "DECLINED")
            }
            if (foul != null && foul.preSnap) {
                val dead = PlayResult(PlayEnd.DEAD, match.los, 0f)
                val flag = flagAt(match.los)!!
                announce(dead, flag)
                match.apply(dead, flag = flag)
                continue
            }
            val pass = rng.nextFloat() < if (match.yardsToGo > 6f || trailingLate) 0.75f else 0.45f
            val roll = rng.nextFloat()
            var end = PlayEnd.TACKLED
            var gain = 0f
            val text: String
            if (pass) {
                when {
                    roll < 0.03f / skill -> { end = PlayEnd.INTERCEPTION; gain = 8f + rng.nextInt(15); text = "INTERCEPTED!" }
                    roll < 0.10f / skill -> { end = PlayEnd.SACK; gain = -(3f + rng.nextInt(6)); text = "SACK" }
                    roll < 0.10f / skill + 0.34f / skill -> { end = PlayEnd.INCOMPLETE; text = "PASS INCOMPLETE" }
                    else -> {
                        gain = ((4 + rng.nextInt(12)) * skill).toInt().toFloat()
                        if (rng.nextFloat() < 0.10f * skill) gain += 15 + rng.nextInt(30)
                        if (rng.nextFloat() < 0.25f) end = PlayEnd.OUT_OF_BOUNDS
                        text = "PASS"
                    }
                }
            } else {
                gain = ((rng.nextInt(10) - 2) * skill).toInt().toFloat()
                if (rng.nextFloat() < 0.06f * skill) gain += 10 + rng.nextInt(30)
                if (roll < 0.012f) end = PlayEnd.FUMBLE
                text = if (end == PlayEnd.FUMBLE) "FUMBLE LOST!" else "RUN"
            }

            var spot = match.los + gain
            if (end != PlayEnd.INTERCEPTION && end != PlayEnd.INCOMPLETE) {
                if (spot >= 100f) { end = PlayEnd.TOUCHDOWN; spot = 100f }
                else if (spot <= 0f) { end = PlayEnd.SAFETY; spot = 0f }
            }
            val yards = Math.round(spot - match.los)
            val line = when (end) {
                PlayEnd.TOUCHDOWN -> "$text FOR A TOUCHDOWN!"
                PlayEnd.SAFETY -> "SAFETY!"
                PlayEnd.TACKLED, PlayEnd.OUT_OF_BOUNDS, PlayEnd.SACK -> "$text FOR $yards YDS"
                else -> text
            }
            // Hurry-up offense uses less clock.
            val seconds = match.quarterSeconds / if (trailingLate) 24f else 18f
            val result = PlayResult(end, spot.coerceIn(0f, 100f), seconds)
            val flag = flagAt((match.los + 8 + rng.nextInt(18)).coerceAtMost(99f))
            log(line)
            flag?.let { announce(result, it) }
            match.apply(result, flag = flag)
        }
        if (match.halftimePending) log("END OF THE HALF")
        return events
    }
}
