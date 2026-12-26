package io.github.pixelgridiron.engine

import kotlin.math.hypot

/** Moves a free ball and resolves everyone who can get a hand on it. */
internal fun PlaySim.updateBall(dt: Float) {
    if (!ball.inAir) {
        ball.hold(carrier ?: qb)
        return
    }
    val landed = ball.fly(dt, rng)
    if (!ball.live) return
    if (ball.height <= 0f || landed) {
        dropIncomplete()
        return
    }
    touches()
}

private fun PlaySim.dropIncomplete() {
    ball.live = false
    val out = ball.y < 0f || ball.y > FIELD_WIDTH || ball.x > 110f
    finish(PlayEnd.INCOMPLETE, los, if (out) "OUT OF BOUNDS" else if (ball.tipped) "BROKEN UP" else "INCOMPLETE")
}

/** The nearest player in reach of the ball, if any, gets a say. */
private fun PlaySim.touches() {
    if (ball.age < 0.08f) return
    val h = ball.height
    val a = actors.filter {
        if (it.ballCool > 0f || it.stun > 0f || it.act == Act.DOWN || it === qb && !ball.tipped) return@filter false
        val diving = it.act == Act.DIVE
        val reach = when {
            diving -> 1.5f
            it in receivers -> 1.35f
            it.offense || it.role == Role.DL -> 0.8f
            else -> 1.05f
        }
        h < (if (diving) 2f else 2.9f) && hypot(it.x - ball.x, it.y - ball.y) < reach
    }.minByOrNull { hypot(it.x - ball.x, it.y - ball.y) } ?: return
    // Everyone gets one crack at each throw.
    a.ballCool = 10f
    if (a.offense) receive(a) else defend(a)
}

private fun PlaySim.receive(a: Actor) {
    // Linemen and receivers who haven't turned around let it sail by.
    val looking = ball.tipped || ball.age > a.reaction * 0.5f
    if (a !in receivers || !looking) return
    val covered = actors.any { !it.offense && it.upright && it.distanceTo(a) < 1.5f }
    var chance = (if (covered) 0.66f / skill else 0.93f) + (a.hands - 0.5f) * 0.14f
    if (bullet) chance -= 0.05f
    if (a.act == Act.DIVE) chance -= 0.2f
    if (ball.tipped) chance -= 0.55f
    if (rng.nextFloat() < chance) catchBall(a)
    else if (rng.nextFloat() < 0.12f) {
        ball.deflect(rng)
        call("OFF HIS HANDS")
    } else {
        // Most drops just fall dead.
        ball.deflect(rng, swat = true)
        ball.live = false
        finish(PlayEnd.INCOMPLETE, los, "DROPPED")
    }
}

private fun PlaySim.defend(d: Actor) {
    // A lineman at the line can only swat, and doesn't often get a hand up.
    if (d.role == Role.DL && !ball.tipped) {
        if (rng.nextFloat() < (if (bullet) 0.07f else 0.03f) * skill) { ball.deflect(rng); call("BATTED!") }
        return
    }
    if (!ball.tipped && (ball.age < d.reaction || !sees(d))) return
    val covering = receivers.any { it.upright && it.distanceTo(d) < 2f }
    val pick = skill * when {
        ball.tipped -> 0.16f
        covering -> 0.07f
        else -> 0.28f
    }
    val roll = rng.nextFloat()
    when {
        roll < pick -> intercept(d)
        roll < pick + 0.14f * skill -> { ball.deflect(rng, swat = rng.nextFloat() < 0.6f); call("TIPPED!") }
    }
}

private fun PlaySim.catchBall(a: Actor) {
    if (a.y < 0f || a.y > FIELD_WIDTH || a.x > 110f) {
        ball.deflect(rng)
        ball.live = false
        finish(PlayEnd.INCOMPLETE, los, "OUT OF BOUNDS")
        return
    }
    val diving = a.act == Act.DIVE
    giveBall(a)
    immune = 0.15f
    if (a.x >= 100f) finish(PlayEnd.TOUCHDOWN, 100f, "TOUCHDOWN!")
    else if (diving) downAt(a, a.x, PlayEnd.TACKLED, "DIVING CATCH")
}

private fun PlaySim.intercept(d: Actor) {
    val diving = d.act == Act.DIVE
    giveBall(d)
    runReadAt = elapsed
    actors.forEach { it.blockTarget = null }
    call("INTERCEPTED!")
    if (diving || d.y < 0f || d.y > FIELD_WIDTH) finish(PlayEnd.INTERCEPTION, d.x, "INTERCEPTED!")
}

/** After the whistle, a fumble or tipped ball can still be fallen on. */
internal fun PlaySim.recoverLooseBall() {
    if (result?.end != PlayEnd.FUMBLE) return
    val near = actors.filter { !it.offense && it.act != Act.DOWN && it.ballCool <= 0f }
        .minByOrNull { hypot(it.x - ball.x, it.y - ball.y) } ?: return
    val dist = hypot(near.x - ball.x, near.y - ball.y)
    if (dist < 1.2f && ball.height < 1.5f) {
        carrier = near
        ball.hold(near)
        near.knockDown(1.2f)
    } else if (dist < 3f && near.free) {
        near.diveAt(ball.x, ball.y)
    } else if (near.free) {
        near.runTo(ball.x, ball.y)
        near.vx += (near.wantX - near.vx) * 0.2f
        near.vy += (near.wantY - near.vy) * 0.2f
    }
}
