package io.github.pixelgridiron

import io.github.pixelgridiron.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MatchTest {
    @Test fun tenYardsGivesAFirstDown() {
        val m = Match()
        m.apply(PlayResult(PlayEnd.TACKLED, 36f, 4f))
        assertEquals(1, m.down)
        assertEquals(46f, m.firstDownAt, 0.01f)
    }

    @Test fun failedFourthDownTurnsTheBallOver() {
        val m = Match()
        repeat(4) { m.apply(PlayResult(PlayEnd.INCOMPLETE, 25f, 2f)) }
        assertEquals(Side.CPU, m.possession)
        assertEquals(75f, m.los, 0.01f)
    }

    @Test fun touchdownThenKickScoresSeven() {
        val m = Match()
        m.apply(PlayResult(PlayEnd.TOUCHDOWN, 100f, 6f))
        m.finishConversion(1)
        assertEquals(7, m.playerScore)
        assertEquals(Side.CPU, m.possession)
    }

    /** Plays many whole games with random results to catch rules that never end. */
    @Test fun everyGameFinishesWithAWinner() {
        repeat(200) { seed ->
            val rng = Random(seed)
            val m = Match(60, Difficulty.NORMAL, rng)
            var steps = 0
            while (!m.gameOver && steps++ < 3000) {
                when {
                    m.halftimePending -> m.halftimePending = false
                    m.possession == Side.CPU -> CpuDrive.play(m)
                    m.awaitingConversion -> m.finishConversion(1)
                    else -> {
                        val sim = PlaySim(m.los, m.firstDownAt, 1f, rng)
                        m.snap()
                        sim.snap()
                        var frames = 0
                        while (sim.result == null && frames++ < 3600) {
                            sim.update(1f / 60f)
                            if (frames == 60) {
                                if (seed % 3 == 0) sim.scramble()
                                else sim.receivers[seed % 4].let { sim.throwBall(it.x + 6f, it.y) }
                            }
                        }
                        assertNotNull("play never ended, seed $seed", sim.result)
                        m.apply(sim.result!!)
                    }
                }
            }
            assertTrue("game never ended, seed $seed", m.gameOver)
            assertNotEquals(m.playerScore, m.cpuScore)
        }
    }

    /** Run and pass plays must always reach a whistle and survive the wind down. */
    @Test fun livePlaysAlwaysEnd() {
        repeat(300) { seed ->
            val rng = Random(seed)
            val sim = PlaySim(if (seed % 5 == 0) 97f else 25f, 35f, 1f, rng)
            if (seed % 2 == 0) sim.runPlay() else sim.snap()
            var frames = 0
            while (sim.result == null && frames++ < 3600) {
                sim.update(1f / 60f)
                if (frames == 90 && seed % 2 == 1) sim.receivers[seed % 5].let { sim.throwBall(it.x + 4f, it.y) }
            }
            assertNotNull("play never ended, seed $seed", sim.result)
            repeat(200) { sim.update(1f / 60f) }
        }
    }

    @Test fun interceptionReturnedToTheGoalScores() {
        val m = Match()
        m.apply(PlayResult(PlayEnd.INTERCEPTION, 0f, 5f))
        assertEquals(6, m.cpuScore)
        assertTrue(m.awaitingConversion)
    }
}
