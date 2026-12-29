package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.random.Random

/*
 * Playbooks for both sides. A formation says where the offense lines up and what run goes with it;
 * a defensive scheme says who rushes, who mans up and who drops where. Add new ones here.
 */

/** Where the hole is, measured from the middle of the line. */
enum class RunConcept(val label: String, val gap: Float, val pitch: Boolean = false) {
    DIVE("DIVE", 1.5f),
    INSIDE_ZONE("INSIDE ZONE", 4.5f),
    POWER("POWER", 7.5f),
    OUTSIDE_ZONE("OUTSIDE ZONE", 10.5f),
    SWEEP("SWEEP", 15f),
    COUNTER("COUNTER", 5f),
    DRAW("DRAW", 1.5f),
    STRETCH("STRETCH", 12f),
    PITCH("PITCH", 14f, true),
    TOSS("TOSS SWEEP", 17f, true),
}

/** [qb] and [rb] are (yards from the line, yards from the middle). Receivers are (x from line, field y). */
class Formation(
    val label: String,
    val run: RunConcept,
    val qb: Pair<Float, Float>,
    val rb: Pair<Float, Float>,
    val wr1: Pair<Float, Float>,
    val wr2: Pair<Float, Float>,
    val slot: Pair<Float, Float>,
    val te: Pair<Float, Float>,
    /** The third receiver comes off for a second tight end. */
    val twoTightEnds: Boolean = false,
) {
    val underCenter get() = qb.first > -3f

    companion object {
        private const val M = FIELD_WIDTH / 2
        private const val W = FIELD_WIDTH
        private val SPLIT_L = -0.6f to 5f
        private val SPLIT_R = -0.6f to W - 5f
        private val SLOT_L = -1.2f to 13f
        private val TE_R = -1f to M + 8.6f
        private val TE_L = -1f to M - 8.6f
        private val UNDER = -1.6f to 0f
        private val GUN = -5f to 0f
        private val PISTOL_QB = -4f to 0f
        private val DEEP = -7.5f to 0f

        val ALL = listOf(
            Formation("SHOTGUN RIGHT", RunConcept.INSIDE_ZONE, GUN, -5f to 2.6f, SPLIT_L, SPLIT_R, SLOT_L, TE_R),
            Formation("SHOTGUN LEFT", RunConcept.DRAW, GUN, -5f to -2.6f, SPLIT_L, SPLIT_R, SLOT_L, TE_R),
            Formation("TRIPS RIGHT", RunConcept.OUTSIDE_ZONE, GUN, -5f to -2.6f,
                SPLIT_L, -0.6f to W - 4f, -1.4f to W - 11f, TE_R),
            Formation("TRIPS LEFT", RunConcept.COUNTER, GUN, -5f to 2.6f,
                -0.6f to 4f, SPLIT_R, -1.4f to 11f, TE_L),
            Formation("BUNCH", RunConcept.SWEEP, GUN, -5f to -2.6f,
                SPLIT_L, -0.7f to M + 13.5f, -2.4f to M + 15f, -1.8f to M + 11.2f),
            Formation("PISTOL", RunConcept.INSIDE_ZONE, PISTOL_QB, -7f to 0f, SPLIT_L, SPLIT_R, SLOT_L, TE_R),
            Formation("PISTOL 2TE", RunConcept.POWER, PISTOL_QB, -7f to 0f,
                SPLIT_L, SPLIT_R, TE_L, TE_R, twoTightEnds = true),
            Formation("SINGLEBACK", RunConcept.OUTSIDE_ZONE, UNDER, DEEP, SPLIT_L, SPLIT_R, SLOT_L, TE_R),
            Formation("UNDER CENTER", RunConcept.INSIDE_ZONE, UNDER, DEEP, SPLIT_L, SPLIT_R, SLOT_L, TE_R),
            Formation("ACE 2TE", RunConcept.POWER, UNDER, DEEP, SPLIT_L, SPLIT_R, TE_L, TE_R, twoTightEnds = true),
            Formation("HEAVY 2TE", RunConcept.DIVE, UNDER, -6.5f to 0f,
                -0.6f to 12f, -0.6f to W - 12f, TE_L, TE_R, twoTightEnds = true),
        )
    }
}

enum class DefScheme(val label: String, val zone: Boolean) {
    COVER_0("COVER 0", false),
    COVER_1("COVER 1", false),
    COVER_1_BLITZ("COVER 1 BLITZ", false),
    COVER_2("COVER 2", true),
    COVER_2_MAN("2 MAN UNDER", false),
    TAMPA_2("TAMPA 2", true),
    COVER_3("COVER 3", true),
    QUARTERS("COVER 4", true),
    FIRE_ZONE("FIRE ZONE", true),
    ENGAGE_8("ENGAGE 8", false),
}

/** Calls a defense for the down and distance, the way a coordinator would. */
internal fun pickScheme(down: Int, toGo: Float, los: Float, skill: Float, rng: Random): DefScheme {
    val weights: List<Pair<DefScheme, Float>> = when {
        toGo <= 2f || los >= 96f -> listOf(DefScheme.COVER_0 to 2f, DefScheme.COVER_1 to 3f,
            DefScheme.ENGAGE_8 to 1.6f, DefScheme.COVER_1_BLITZ to 2f, DefScheme.COVER_2_MAN to 1f,
            DefScheme.COVER_3 to 1f)
        down >= 3 && toGo >= 8f -> listOf(DefScheme.COVER_2 to 3f, DefScheme.QUARTERS to 3f,
            DefScheme.TAMPA_2 to 2f, DefScheme.COVER_3 to 2f, DefScheme.COVER_2_MAN to 2f,
            DefScheme.FIRE_ZONE to 1f, DefScheme.ENGAGE_8 to 0.4f)
        else -> listOf(DefScheme.COVER_1 to 2.5f, DefScheme.COVER_2 to 2.2f, DefScheme.COVER_3 to 3f,
            DefScheme.QUARTERS to 1.6f, DefScheme.COVER_2_MAN to 1.5f, DefScheme.TAMPA_2 to 1f,
            DefScheme.FIRE_ZONE to 1f, DefScheme.COVER_1_BLITZ to 0.8f * skill,
            DefScheme.COVER_0 to 0.35f * skill, DefScheme.ENGAGE_8 to 0.25f * skill)
    }
    var roll = rng.nextFloat() * weights.map { it.second }.sum()
    for ((scheme, w) in weights) {
        roll -= w
        if (roll < 0f) return scheme
    }
    return DefScheme.COVER_3
}

/** Lines the eleven defenders up against whatever the offense is showing. */
internal fun PlaySim.alignDefense() {
    val defense = actors.drop(11)
    val dl = defense.take(4)
    val (lb1, lb2, cb1, cb2, nickel) = defense.drop(4)
    val ss = defense[9]
    val fs = defense[10]
    val wr1 = receivers[0]
    val wr2 = receivers[1]
    val slot = receivers[2]
    val te = receivers[3]
    val rb = runningBack

    for (d in defense) { d.mark = null; d.zone = null; d.deepZone = false; d.blitz = false }
    dl.forEachIndexed { i, d -> d.x = los + 0.9f; d.y = mid + listOf(-7f, -2.3f, 2.3f, 7f)[i] }

    fun put(d: Actor, depth: Float, y: Float) {
        d.x = (los + depth).coerceAtMost(GOAL + 8.5f)
        d.y = y.coerceIn(1.5f, FIELD_WIDTH - 1.5f)
    }
    fun man(d: Actor, m: Actor, depth: Float = 5f, shade: Float = 0.5f) {
        put(d, depth, m.y + if (m.y < mid) shade else -shade)
        d.mark = m
    }
    fun zone(d: Actor, depth: Float, y: Float, startDepth: Float = depth, startY: Float = y) {
        d.zone = (los + depth).coerceAtMost(GOAL + 7f) to y
        put(d, startDepth, startY)
    }
    fun deep(d: Actor, depth: Float, y: Float, width: Float, startDepth: Float, startY: Float = y) {
        zone(d, depth, y, startDepth, startY)
        d.deepZone = true
        d.deepWidth = width
    }
    fun blitz(d: Actor, depth: Float, y: Float) { put(d, depth, y); d.blitz = true }
    /** Corners in man coverage sometimes walk up and press. */
    fun cushion() = if (press) 1.6f else 5f

    val w = FIELD_WIDTH
    when (scheme) {
        DefScheme.COVER_0 -> {
            man(cb1, wr1, cushion()); man(cb2, wr2, cushion()); man(nickel, slot, 3f)
            man(ss, te, 4f); man(lb1, rb, 5f)
            blitz(lb2, 3f, mid - 3f); blitz(fs, 6f, mid + 1f)
        }
        DefScheme.COVER_1, DefScheme.COVER_1_BLITZ -> {
            man(cb1, wr1, cushion()); man(cb2, wr2, cushion()); man(nickel, slot, 4f)
            man(ss, te, 6f); man(lb1, rb, 5f)
            deep(fs, 16f, mid, 30f, 14f)
            if (scheme == DefScheme.COVER_1) zone(lb2, 7f, mid - 2f, 5f) else blitz(lb2, 2.5f, mid - 4f)
        }
        DefScheme.COVER_2, DefScheme.TAMPA_2 -> {
            zone(cb1, 5f, 7f, 4f, wr1.y + 0.5f); zone(cb2, 5f, w - 7f, 4f, wr2.y - 0.5f)
            deep(fs, 17f, mid - 12f, 13.5f, 13f); deep(ss, 17f, mid + 12f, 13.5f, 13f)
            zone(nickel, 7f, 15f, 5f, slot.y); zone(lb1, 7f, mid + 7f, 5f)
            if (scheme == DefScheme.TAMPA_2) deep(lb2, 13f, mid, 7f, 5f, mid - 3f)
            else zone(lb2, 7f, mid - 4f, 5f)
        }
        DefScheme.COVER_2_MAN -> {
            man(cb1, wr1, cushion(), 1.2f); man(cb2, wr2, cushion(), 1.2f); man(nickel, slot, 4f, 1.2f)
            man(lb1, te, 5f); man(lb2, rb, 5f)
            deep(fs, 18f, mid - 12f, 13.5f, 13f); deep(ss, 18f, mid + 12f, 13.5f, 13f)
        }
        DefScheme.COVER_3 -> {
            deep(cb1, 17f, 8f, 9.5f, 7f, wr1.y + 0.5f); deep(fs, 19f, mid, 9.5f, 13f)
            deep(cb2, 17f, w - 8f, 9.5f, 7f, wr2.y - 0.5f)
            zone(nickel, 6f, 12f, 5f, slot.y); zone(lb2, 7f, mid - 5f, 5f)
            zone(lb1, 7f, mid + 5f, 5f); zone(ss, 6f, w - 13f, 8f)
        }
        DefScheme.QUARTERS -> {
            deep(cb1, 16f, 7f, 7.5f, 8f, wr1.y + 0.5f); deep(cb2, 16f, w - 7f, 7.5f, 8f, wr2.y - 0.5f)
            deep(fs, 15f, mid - 8f, 7.5f, 11f); deep(ss, 15f, mid + 8f, 7.5f, 11f)
            zone(nickel, 6f, 13f, 5f, slot.y); zone(lb2, 6f, mid - 5f, 5f); zone(lb1, 6f, mid + 6f, 5f)
        }
        DefScheme.FIRE_ZONE -> {
            deep(cb1, 17f, 8f, 9.5f, 7f, wr1.y + 0.5f); deep(fs, 19f, mid, 9.5f, 13f)
            deep(cb2, 17f, w - 8f, 9.5f, 7f, wr2.y - 0.5f)
            blitz(nickel, 2.5f, (slot.y + mid) / 2f); blitz(lb1, 3f, mid + 5f)
            zone(ss, 7f, mid + 9f, 8f); zone(lb2, 7f, mid - 7f, 5f)
        }
        DefScheme.ENGAGE_8 -> {
            man(cb1, wr1, cushion()); man(cb2, wr2, cushion()); man(fs, slot, 6f)
            blitz(lb1, 2.2f, mid + 4.5f); blitz(lb2, 2.2f, mid - 4.5f)
            blitz(nickel, 2f, mid - 10f); blitz(ss, 2.5f, mid + 10f)
        }
    }
    // A tight end split wide would be silly: nobody lines up on top of a teammate.
    for (i in 4 until defense.size) for (j in i + 1 until defense.size) {
        val a = defense[i]; val b = defense[j]
        if (abs(a.x - b.x) < 1f && abs(a.y - b.y) < 1f) b.y += 1.4f
    }
}
