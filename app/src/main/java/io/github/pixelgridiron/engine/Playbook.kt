package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot

/*
 * Designed plays laid over a formation: outside runs, pitches, the jet touch pass, screens and
 * block-after-route calls. Also decides whether a run play opens its hole.
 */

/** A call on top of the formation. [run] replaces the formation's own run. */
enum class PlayCall(val label: String, val run: RunConcept? = null) {
    BASE(""),
    PITCH("HB PITCH", RunConcept.PITCH),
    TOSS("TOSS SWEEP", RunConcept.TOSS),
    STRETCH("STRETCH", RunConcept.STRETCH),
    JET("JET TOUCH PASS"),
    BUBBLE("BUBBLE SCREEN"),
    TUNNEL("TUNNEL SCREEN"),
    RB_SCREEN("HB SCREEN"),
    TE_SCREEN("TE SCREEN"),
    CHIP("CHIP AND BLOCK"),
}

private fun clampY(y: Float) = y.coerceIn(2f, FIELD_WIDTH - 2f)

/** Picks the call and draws it up. Runs after the formation and base routes are set. */
internal fun PlaySim.dressPlay(forced: PlayCall? = null) {
    for (a in actors) { a.blocksAfterRoute = false; a.slip = null; a.slipped = false; a.seal = 0f }
    val call = forced ?: if (rng.nextFloat() < 0.45f) PlayCall.BASE
        else PlayCall.values()[1 + rng.nextInt(PlayCall.values().size - 1)]
    this.call = call
    val wr1 = receivers[0]
    val wr2 = receivers[1]
    val slot = receivers[2]
    val te = receivers[3]
    val rb = runningBack
    fun sideOf(a: Actor) = if (a.y >= mid) 1f else -1f
    fun route(a: Actor, sits: Boolean, vararg points: Pair<Float, Float>) {
        a.route = points.map { (x, y) -> x to clampY(y) }
        a.routeIndex = 0
        a.checkdown = sits
    }
    fun stalk(a: Actor, x: Float, y: Float) { route(a, false, x to y); a.blocksAfterRoute = true }
    /** The two linemen on side [s] release downfield after a beat. */
    fun release(s: Float, after: Float) {
        val line = if (s < 0) listOf(actors[6], actors[7]) else listOf(actors[10], actors[9])
        line.forEachIndexed { i, o ->
            o.slip = (los + 3f + i) to clampY(mid + s * (13f - i * 4f))
            o.slipAfter = after + i * 0.1f
        }
    }

    when (call) {
        PlayCall.BUBBLE -> {
            val s = sideOf(slot)
            route(slot, true, (slot.x - 1.5f) to (slot.y + s * 4.5f))
            val lead = if (abs(wr1.y - slot.y) < abs(wr2.y - slot.y)) wr1 else wr2
            stalk(lead, los + 3.5f, lead.y)
        }
        PlayCall.TUNNEL -> {
            val s = sideOf(wr1)
            route(wr1, true, (los - 2f) to (wr1.y - s * 3f), (los - 2f) to (wr1.y - s * 7f))
            stalk(slot, los + 3f, slot.y + s * 3f)
            release(s, 0.7f)
        }
        PlayCall.RB_SCREEN -> {
            val s = if (rng.nextBoolean()) 1f else -1f
            route(rb, true, (los - 4.5f) to (mid + s * 7f), (los - 2.5f) to (mid + s * 11f))
            for (w in listOf(wr1, wr2, slot)) route(w, false, (los + 45f).coerceAtMost(GOAL + 8f) to w.y)
            release(s, 0.8f)
        }
        PlayCall.TE_SCREEN -> {
            val s = sideOf(te)
            route(te, true, (los - 2.5f) to (te.y - s * 1f), (los - 3f) to (te.y + s * 7f))
            release(s, 0.8f)
        }
        PlayCall.CHIP -> {
            stalk(rb, los - 2f, mid + (if (rb.y >= mid) 1f else -1f) * 5f)
            stalk(te, los + 4f, te.y)
        }
        else -> {}
    }

    jetMan = if (slot.role == Role.WR) slot else wr1
    if (call == PlayCall.JET) {
        val s = sideOf(jetMan)
        jetMan.x = los - 1.8f
        jetMan.y = mid + s * 12f
        jetDir = -s
        route(jetMan, false, (los + 25f).coerceAtMost(GOAL + 8f) to mid + s * 14f)
        jetPath = listOf((los - 2.5f) to (mid + jetDir * 6f), (los - 1f) to clampY(mid + jetDir * 15f),
            (los + 9f) to clampY(mid + jetDir * 18f))
        alignDefense()
    } else jetPath = emptyList()

    primary = when (call) {
        PlayCall.BUBBLE -> slot
        PlayCall.TUNNEL -> wr1
        PlayCall.RB_SCREEN -> rb
        PlayCall.TE_SCREEN -> te
        PlayCall.JET -> jetMan
        else -> {
            // Better hands get the call more often.
            val open = listOf(wr1, wr2, slot, te).filter { !it.blocksAfterRoute }
            var roll = rng.nextFloat() * open.map { it.hands + 0.3f }.sum()
            open.firstOrNull { roll -= it.hands + 0.3f; roll < 0f } ?: open.last()
        }
    }

    // The run is settled now, so the line on screen is the path he will take.
    val run = run
    val hole = run.gap
    fun room(y: Float) = actors.filter { !it.offense }.minOf { it.distanceTo(los + 2f, y) } + rng.nextFloat() * 2f
    runSide = when {
        run == RunConcept.POWER -> if (te.y > mid) 1f else -1f
        room(mid + hole) >= room(mid - hole) -> 1f
        else -> -1f
    }
    val y = clampY(mid + runSide * hole)
    val far = los + 9f
    runPath = when {
        run.pitch -> listOf((rb.x + 1.5f) to clampY(mid + runSide * 8f), (los + 0.5f) to y, far to clampY(y + runSide))
        run == RunConcept.COUNTER -> listOf((los - 2.5f) to (mid - runSide * 4f), (los - 0.5f) to y, far to y)
        hole >= 10f -> listOf((los - 2.5f) to (mid + runSide * hole * 0.65f), los to y, far to y)
        else -> listOf((los - 1f) to y, far to y)
    }
    formation = "${set.label} - ${if (call == PlayCall.BASE) run.label else call.label}"
}

/** Linemen releasing on a screen. Returns true while this decides where he goes. */
internal fun PlaySim.slipOut(a: Actor): Boolean {
    val to = a.slip ?: return false
    if (isRunPlay || elapsed < a.slipAfter || carrier != null) return false
    if (!a.slipped) {
        a.release()
        a.noBlock = 0.5f
        a.slipped = true
    }
    if (a.foe != null) return true
    if (a.x < los + 2f) a.runTo(to.first, to.second, 1f, ease = false) else blockNearest(a)
    return true
}

/**
 * Line against front at the point of attack. A win walls the defenders off to either side of the
 * hole for a second or so. The odds move with the blockers, the men across and the runner's eyes.
 */
internal fun PlaySim.openHole() {
    val hy = mid + runSide * run.gap
    val blockers = actors.filter { it.offense && (it.role == Role.OL || it.role == Role.TE) }
        .sortedBy { abs(it.y - hy) }
    val front = actors.filter { !it.offense && it.role == Role.DL && abs(it.y - hy) < 5f }
    val line = blockers.take(3).map { (it.player.str + it.player.tec) / 2.0 }.average()
    val across = if (front.isEmpty()) line - 8 else front.map { (it.player.str + it.player.tak) / 2.0 }.average()
    val runner = (runningBack.player.agi + runningBack.player.awr) / 2.0
    val odds = (0.55 + (line - across) * 0.012 + (runner - 77) * 0.004).coerceIn(0.2, 0.82)
    gapOpen = rng.nextFloat() < odds
    fun latch(o: Actor, d: Actor) {
        o.release()
        d.release()
        o.foe = d
        d.foe = o
        o.leverage = 0.2f
        o.rollIn = 0.7f
    }
    val spare = blockers.toMutableList()
    for (d in actors.filter { !it.offense && it.role == Role.DL && !(gapOpen && it in front) }) {
        val o = spare.filter { !(gapOpen && it in blockers.take(front.size)) }.minByOrNull { it.distanceTo(d) }
            ?.takeIf { it.distanceTo(d) < 4f } ?: continue
        spare.remove(o)
        latch(o, d)
    }
    if (!gapOpen) return
    val free = spare
    for (d in front) {
        val o = free.minByOrNull { it.distanceTo(d) } ?: break
        free.remove(o)
        latch(o, d)
        o.seal = 1.3f
        o.sealSide = if (d.y >= hy) 1f else -1f
    }
    // Linebackers are caught a step flat, and a spare man climbs to the nearest one.
    for (lb in actors.filter { !it.offense && it.role == Role.LB && hypot(it.x - los - 4f, it.y - hy) < 8f }) {
        lb.stun = if (run.gap >= 10f) 0.3f else 0.2f
        free.filter { it.role == Role.OL }.minByOrNull { it.distanceTo(lb) }?.let {
            free.remove(it)
            it.blockTarget = lb
            it.thinkIn = 1f
        }
    }
}
