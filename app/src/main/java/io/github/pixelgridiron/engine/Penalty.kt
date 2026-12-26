package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.random.Random

/**
 * Every foul in the game. [odds] is the chance per snap at the Realistic setting,
 * tuned so a whole game draws flags about as often as the NFL does.
 */
enum class Foul(val label: String, val yards: Int, val odds: Float) {
    FALSE_START("FALSE START", 5, 0.017f),
    OFFSIDE("OFFSIDE", 5, 0.009f),
    NEUTRAL_ZONE("NEUTRAL ZONE INFRACTION", 5, 0.007f),
    OFF_HOLDING("HOLDING", 10, 0.022f),
    DEF_HOLDING("DEFENSIVE HOLDING", 5, 0.012f),
    DEF_INTERFERENCE("PASS INTERFERENCE", 0, 0.017f),
    OFF_INTERFERENCE("PASS INTERFERENCE", 10, 0.005f),
    ROUGHING_PASSER("ROUGHING THE PASSER", 15, 0.012f),
    BLOCK_IN_BACK("BLOCK IN THE BACK", 10, 0.006f),
    FACE_MASK("FACE MASK", 15, 0.004f),
    ROUGHNESS("UNNECESSARY ROUGHNESS", 15, 0.004f),
    TAUNTING("TAUNTING", 15, 0.004f),
    DELAY("DELAY OF GAME", 5, 0f);

    val preSnap get() = this == FALSE_START || this == OFFSIDE || this == NEUTRAL_ZONE
    val personal get() = this == ROUGHING_PASSER || this == FACE_MASK || this == ROUGHNESS || this == TAUNTING
}

/** A yellow flag on the field. [x], [y] is where it lands. */
class Flag(val foul: Foul, val byOffense: Boolean, val number: Int, val x: Float, val y: Float)

/** What the officials decided. [los], [down] and [firstDownAt] apply when [accepted]. */
class Ruling(val accepted: Boolean, val los: Float, val down: Int, val firstDownAt: Float,
             val yards: Int, val summary: String)

/**
 * The chance of each foul on the next snap. The situation matters:
 * down and distance, field position, score, momentum, noise, tempo and fatigue.
 */
fun Match.foulOdds(): Map<Foul, Float> {
    val margin = abs(playerScore - cpuScore)
    val closeLate = quarter >= 4 && margin <= 8
    val blowout = margin >= 17
    val redZone = los >= 80f
    val hurry = possession == Side.PLAYER && tempo == Tempo.NO_HUDDLE
    return Foul.values().associateWith { foul ->
        var p = foul.odds * flagRate
        if (foul.preSnap) {
            // Big downs mean hard counts and jumpy linemen.
            if (down == 4) p *= 1.6f else if (down == 3) p *= 1.2f
            if (closeLate) p *= 1.25f
            if (hurry) p *= 1.35f
        } else {
            // Officials swallow the whistle a little when it is tight at the end.
            if (closeLate && !foul.personal) p *= 0.8f
            if (down == 3 && yardsToGo > 6f && foul != Foul.OFF_HOLDING) p *= 1.2f
            if (redZone && !foul.personal) p *= 1.2f
            if (quarter >= 4) p *= 1.08f
        }
        // The CPU is the visiting team: it has to deal with the home crowd.
        if (foul == Foul.FALSE_START && possession == Side.CPU) p *= 1.35f
        if (foul.personal) {
            // Tempers follow momentum swings and lopsided scores.
            p *= 1f + heat * 1.2f
            if (blowout) p *= 1.7f
        } else {
            p *= 1f + heat * 0.25f
        }
        // Coaches get on a team that keeps getting flagged.
        if (recentFlags >= 1.5f) p *= 0.75f
        p
    }
}

/** At most one planned foul per snap. */
fun pickFoul(odds: Map<Foul, Float>, rng: Random): Foul? {
    var roll = rng.nextFloat()
    for ((foul, p) in odds) {
        roll -= p
        if (roll < 0f) return foul
    }
    return null
}
