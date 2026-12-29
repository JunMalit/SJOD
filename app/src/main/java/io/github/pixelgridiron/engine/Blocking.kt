package io.github.pixelgridiron.engine

import kotlin.math.hypot
import kotlin.math.sin

/** Pass protection and run blocking for a lineman: take the most dangerous unblocked rusher. */
internal fun PlaySim.protect(o: Actor) {
    val rushers = actors.filter { !it.offense && it.upright && (it.role == Role.DL || it.blitz) }
    if (isRunPlay && climb(o)) return
    var t = o.blockTarget
    if (t == null || !t.upright || t.foe != null || o.thinkIn <= 0f) {
        o.thinkIn = 0.3f
        val taken = actors.filter { it.offense && it !== o && it.foe == null }.mapNotNull { it.blockTarget }
        t = rushers.filter { it.foe == null && it !in taken && it.x > qb.x - 1f }
            .minByOrNull { it.distanceTo(o) + it.distanceTo(qb) * 0.3f }
        o.blockTarget = t
    }
    if (t != null) { goBlock(o, t, qb.x, qb.y); return }
    // Nobody left over: help a teammate.
    val pair = rushers.filter { it.foe != null }.minByOrNull { it.distanceTo(o) }
    if (pair != null && pair.distanceTo(o) < 5f) {
        o.runTo(pair.x - 0.5f, pair.y + if (o.y > pair.y) 0.6f else -0.6f, 0.7f)
        if (o.distanceTo(pair) < 1.3f) pair.foe?.let { it.leverage += 0.02f }
    } else {
        o.runTo(los - 2.5f, o.y, 0.5f)
    }
    o.face = 1
}

/** On a run, a lineman with no one in front of him goes up to get a linebacker. */
private fun PlaySim.climb(o: Actor): Boolean {
    val inFront = actors.any { !it.offense && it.role == Role.DL && it.foe == null && it.upright && it.distanceTo(o) < 2.5f }
    if (inFront) return false
    val taken = actors.filter { it.offense && it !== o }.mapNotNull { it.blockTarget }
    val t = actors.filter { !it.offense && (it.role == Role.LB || it.role == Role.S) && it.upright && it.foe == null && it !in taken }
        .minByOrNull { it.distanceTo(o) }?.takeIf { it.distanceTo(o) < 9f } ?: return false
    o.blockTarget = t
    goBlock(o, t, runningBack.x, runningBack.y)
    return true
}

/** Stalk block whoever is closest. */
internal fun PlaySim.blockNearest(a: Actor) {
    val t = actors.filter { it.offense != a.offense && it.upright && it.foe == null }
        .minByOrNull { it.distanceTo(a) } ?: return
    goBlock(a, t, runningBack.x, runningBack.y)
}

/** Everyone else turns into a blocker for the ball carrier. */
internal fun PlaySim.leadBlock(a: Actor, c: Actor, dt: Float) {
    var t = a.blockTarget
    if (t == null || !t.upright || t.foe != null || a.thinkIn <= 0f) {
        a.thinkIn = 0.25f
        val taken = actors.filter { it.offense == a.offense && it !== a && it !== c }.mapNotNull { it.blockTarget }
        val dir = if (c.offense) 1f else -1f
        t = actors.filter {
            it.offense != c.offense && it.upright && it.foe == null && it !in taken &&
                (it.x - c.x) * dir > -3f && it.distanceTo(a) < 16f
        }.minByOrNull { it.distanceTo(a) + it.distanceTo(c) * 0.7f }
        a.blockTarget = t
    }
    if (t == null) {
        // Escort out in front.
        val dir = if (c.offense) 1f else -1f
        val lane = (actors.indexOf(a) % 5 - 2) * 3f
        a.runTo(c.x + 6f * dir, c.y + lane, 0.85f)
        return
    }
    goBlock(a, t, c.x, c.y)
    // Now and then, throw the body at his legs.
    if (a.free && a.distanceTo(t) in 1.3f..2.2f && a.role != Role.OL && rng.nextFloat() < dt * 0.8f * a.aggression)
        a.diveAt(t.x + t.vx * 0.2f, t.y + t.vy * 0.2f, 1.3f)
}

/** Get between the defender and the man being protected, then latch on. */
internal fun PlaySim.goBlock(a: Actor, t: Actor, gx: Float, gy: Float) {
    val d = hypot(gx - t.x, gy - t.y).coerceAtLeast(0.1f)
    val near = a.distanceTo(t) < 2f
    val off = if (near) 0.3f else 1f
    a.runTo(t.x + t.vx * 0.2f + (gx - t.x) / d * off, t.y + t.vy * 0.2f + (gy - t.y) / d * off, 1f, ease = false)
}

private fun Actor.strength() = power * (if (has(Ability.BULL_RUSH)) 1.15f else 1f) * when (role) {
    Role.OL -> 1.15f
    Role.DL -> 1.1f
    Role.TE, Role.LB -> 0.95f
    Role.RB -> 0.85f
    else -> 0.7f
}

/** Starts new blocks and plays out the shoving matches. */
internal fun PlaySim.updateBlocks(dt: Float) {
    if (phase == Phase.OVER) return
    val c = carrier
    val blockingSide = c?.offense ?: true

    // Latch on, or get swum past.
    for (a in actors) {
        if (a.offense != blockingSide || a === c || a === qb && c == null || !a.free || a.foe != null || a.noBlock > 0f) continue
        for (t in actors) {
            if (t.offense == a.offense || !t.free || t.foe != null || t.noBlock > 0f || t === c) continue
            if (a.distanceTo(t) > 1.15f) continue
            // Receivers running routes don't stop to block.
            if (c == null && !isRunPlay && a.role != Role.OL && !(a === runningBack && t.blitz) &&
                !(a.blocksAfterRoute && a.routeIndex >= a.route.size)) continue
            val stick = if (a.role == Role.OL) 0.93f else if (isRunPlay) 0.85f else 0.55f
            if (rng.nextFloat() < stick) {
                a.foe = t
                t.foe = a
                a.leverage = 0f
                a.rollIn = 0.6f
            } else {
                a.stun = 0.5f
                t.noBlock = 0.6f
            }
            break
        }
    }

    for (a in actors) {
        val d = a.foe ?: continue
        if (a.offense != blockingSide) {
            // The ball changed hands: the old block is over.
            if (d.offense != blockingSide) a.release()
            continue
        }
        if (!a.upright || !d.upright || d === c || a === c) { a.release(); continue }

        // Positive leverage favours the blocker.
        a.leverage += (rng.nextFloat() - 0.5f) * dt * 5f
        a.leverage *= 1f - dt * 0.6f
        val edge = a.strength() - d.strength() + a.leverage + if (isRunPlay) 0.18f else 0f

        // Push toward where the defender wants to go, or away from it.
        val gx = c?.x ?: qb.x
        val gy = c?.y ?: qb.y
        val len = hypot(gx - d.x, gy - d.y).coerceAtLeast(0.1f)
        var ux = (gx - d.x) / len
        var uy = (gy - d.y) / len
        if (isRunPlay && c === runningBack && d.x > los - 1f) {
            // Run blockers drive their man downfield and out of the hole.
            ux = -0.8f
            uy = if (d.y > runningBack.y) -0.6f else 0.6f
        }
        val push = (0.45f - edge * 1.3f).coerceIn(-1.3f, 1.9f)
        val jostle = sin(elapsed * 9f + a.y * 3f) * 0.6f
        val vx = ux * push - uy * jostle
        val vy = uy * push + ux * jostle
        d.wantX = vx
        d.wantY = vy
        // The blocker stays chest to chest, between the defender and the ball.
        val cx = d.x + ux * 0.85f
        val cy = d.y + uy * 0.85f
        a.wantX = vx + (cx - a.x) * 8f
        a.wantY = vy + (cy - a.y) * 8f
        a.face = if (d.x >= a.x) 1 else -1
        d.face = -a.face

        // A won hole: drive him out of it, and he can't shed yet.
        if (a.seal > 0f) {
            a.seal -= dt
            val hy = mid + runSide * run.gap
            d.wantX = 0.5f
            d.wantY = a.sealSide * if (kotlin.math.abs(d.y - hy) < 3f) 3.2f else 0.2f
            a.wantX = d.wantX + (d.x - 0.8f - a.x) * 8f
            a.wantY = d.wantY + (d.y - a.sealSide * 0.3f - a.y) * 8f
            continue
        }

        a.rollIn -= dt
        if (a.rollIn > 0f) continue
        a.rollIn = 0.4f
        // A man being held isn't going anywhere.
        if (a === holder) continue
        val roll = rng.nextFloat()
        val ballNear = c != null && d.distanceTo(c) < 3f
        val shed = ((if (a.role == Role.OL) 0.085f else if (isRunPlay) 0.14f else 0.32f) - edge * 0.08f).coerceIn(0.03f, 0.35f) *
            skill * (if (d.has(Ability.EDGE_THREAT)) 1.6f else 1f) + (if (ballNear) (if (isRunPlay) 0.07f else 0.2f) else 0f) +
            (if (d.inZone(Zone.UNSTOPPABLE)) 0.3f else 0f)
        when {
            roll < (0.014f + edge * 0.03f) && !d.inZone(Zone.UNSTOPPABLE) -> {
                facts.pancaked.add(d)
                facts.pancakers.add(a)
                d.knockDown(1.7f, pancake = true)
                hurt(d, 0.025f)
                call("PANCAKE!")
            }
            roll < 0.02f + (0.008f - edge * 0.025f).coerceAtLeast(0f) -> {
                a.knockDown(1.5f, pancake = true)
                facts.floored.add(a)
                facts.pancakers.add(d)
                hurt(a, 0.025f)
                d.noBlock = 1f
            }
            roll < 0.03f + shed -> {
                a.release()
                a.stun = 0.6f
                d.noBlock = 0.9f
            }
        }
    }
}
