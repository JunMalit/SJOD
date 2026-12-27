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
            diving -> if (!it.offense && it.has(Ability.ACROBAT)) 2.1f else 1.5f
            it in receivers -> 1.35f
            it.offense || it.role == Role.DL -> 0.8f
            else -> 1.05f
        }
        h < (if (diving) 2f else 2.9f) && hypot(it.x - ball.x, it.y - ball.y) < reach
    }.minByOrNull { hypot(it.x - ball.x, it.y - ball.y) } ?: return
    // A defender next to a receiver doesn't get a free first touch: it's a jump ball.
    if (!a.offense && !ball.tipped && a.role != Role.DL) {
        val target = receivers.filter { it.free && it.ballCool <= 0f && it.distanceTo(a) < CONTEST }
            .minByOrNull { hypot(it.x - ball.x, it.y - ball.y) }
        if (target != null) {
            if (hypot(target.x - ball.x, target.y - ball.y) < 1.35f) {
                target.ballCool = 10f
                receive(target)
                return
            }
            // Still on its way to him.
            if (h > 1.4f) return
        }
    }
    // Everyone gets one crack at each throw.
    a.ballCool = 10f
    if (a.offense) receive(a) else defend(a)
}

private fun PlaySim.receive(a: Actor) {
    // Linemen and receivers who haven't turned around let it sail by.
    val looking = ball.tipped || ball.age > a.reaction * 0.5f
    if (a !in receivers || !looking) return
    if (!ball.tipped && contest(a)) return
    val covered = actors.any { !it.offense && it.upright && it.distanceTo(a) < 1.5f }
    var chance = (if (covered) 0.83f / skill else 0.93f) + (a.hands - 0.5f) * 0.14f + a.player.stars * 0.03f +
        (if (a.has(Ability.SURE_HANDS)) 0.08f else 0f)
    if (bullet) chance -= 0.05f
    if (a.act == Act.DIVE) chance -= 0.2f
    if (ball.tipped) chance -= 0.55f
    if (rng.nextFloat() < chance) catchBall(a)
    else if (rng.nextFloat() < 0.12f) {
        facts.dropper = a
        ball.deflect(rng)
        call("OFF HIS HANDS")
    } else {
        // Most drops just fall dead.
        facts.dropper = a
        ball.deflect(rng, swat = true)
        ball.live = false
        finish(PlayEnd.INCOMPLETE, los, "DROPPED")
    }
}

/** How close a defender has to be to fight for a catch. */
private const val CONTEST = 2.1f

/**
 * Every defender around the catch gets a swipe at the ball before the receiver does, and each
 * extra body makes it harder. Returns true if one of them got there.
 */
private fun PlaySim.contest(r: Actor): Boolean {
    val crowd = actors.filter {
        !it.offense && it.role != Role.DL && it.act != Act.DOWN && it.stun <= 0f && it.ballCool <= 0f &&
            it.distanceTo(r) < CONTEST && ball.age >= it.reaction && sees(it)
    }.sortedBy { it.distanceTo(r) }
    // Double Me: the coverage barely matters.
    if (crowd.isNotEmpty() && (r.inZone(Zone.DOUBLE_ME) || r.inZone(Zone.MISMATCH))) {
        crowd.forEach { it.ballCool = 10f }
        if (rng.nextFloat() < 0.9f) catchBall(r)
        else {
            facts.breaker = crowd[0]
            ball.deflect(rng, swat = true)
            call("SWATTED!")
        }
        return true
    }
    crowd.forEachIndexed { i, d ->
        d.ballCool = 10f
        if (rng.nextFloat() >= swatChance(r, d, i)) return@forEachIndexed
        val hawk = if (d.has(Ability.BALL_HAWK)) 0.12f else 0f
        if (!d.blind && rng.nextFloat() < 0.2f + d.player.stars * 0.05f + hawk) intercept(d)
        else {
            facts.breaker = d
            ball.deflect(rng, swat = true)
            call("SWATTED!")
        }
        return true
    }
    return false
}

private fun PlaySim.swatChance(r: Actor, d: Actor, extra: Int): Float {
    val close = (1f - d.distanceTo(r) / CONTEST).coerceIn(0f, 1f)
    val reach = d.player.height - r.player.height
    var c = 0.16f + close * 0.2f + (Player.unit(d.player.tec) - r.hands) * 0.2f + reach * 0.015f
    // A tight end with a height edge goes up and takes it.
    if (r.role == Role.TE && reach < 0) c += reach * 0.025f - Player.unit(r.player.agi) * 0.08f
    c *= when (r.player.tier) { Tier.NORMAL -> 1f; Tier.STAR -> 0.72f; Tier.XFACTOR -> 0.55f }
    c *= 1f + d.player.stars * 0.15f
    if (r.has(Ability.SKY_HOOK)) c *= 0.75f
    if (d.inZone(Zone.NO_FLY)) c *= 1.8f
    if (bullet) c *= 0.75f
    if (d.blind) c *= 0.5f
    return (c * skill + extra * 0.09f).coerceIn(0.04f, 0.75f)
}

private fun PlaySim.defend(d: Actor) {
    // A lineman at the line can only swat, and doesn't often get a hand up.
    if (d.role == Role.DL && !ball.tipped) {
        val hands = if (d.has(Ability.SWAT_KING)) 3f else 1f
        if (rng.nextFloat() < (if (bullet) 0.07f else 0.03f) * skill * hands) {
            facts.breaker = d
            ball.deflect(rng); call("BATTED!")
        }
        return
    }
    if (!ball.tipped && (ball.age < d.reaction || !sees(d))) return
    val covering = receivers.any { it.upright && it.distanceTo(d) < 2f }
    val pick = skill * (1f + d.player.stars * 0.25f) * (if (d.has(Ability.BALL_HAWK)) 1.5f else 1f) *
        (if (d.inZone(Zone.NO_FLY)) 2f else 1f) * when {
        ball.tipped -> 0.16f
        covering -> 0.07f
        else -> 0.28f
    }
    val roll = rng.nextFloat()
    when {
        roll < pick -> intercept(d)
        roll < pick + 0.14f * skill -> {
            facts.breaker = d
            ball.deflect(rng, swat = rng.nextFloat() < 0.6f); call("TIPPED!")
        }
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
    facts.catcher = a
    facts.beaten = actors.filter { !it.offense }.minByOrNull { it.distanceTo(a) }
    giveBall(a)
    immune = 0.15f
    if (a.x >= 100f) finish(PlayEnd.TOUCHDOWN, 100f, "TOUCHDOWN!")
    else if (diving) downAt(a, a.x, PlayEnd.TACKLED, "DIVING CATCH")
}

private fun PlaySim.intercept(d: Actor) {
    val diving = d.act == Act.DIVE
    facts.interceptor = d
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
