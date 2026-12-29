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
    val out = ball.y < 0f || ball.y > FIELD_WIDTH || ball.x > GOAL + 10f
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
            diving -> if (!it.offense && it.has(Ability.ACROBAT) || it.offense && it.has(Ability.CIRCUS_CATCH)) 2.1f else 1.5f
            it in receivers -> if (adjust == Adjust.AGGRESSIVE) 2f else 1.35f
            it.offense || it.role == Role.DL -> 0.8f
            else -> 1.05f
        }
        h < (if (diving) 2f else if (adjust == Adjust.AGGRESSIVE && it in receivers) 3.7f else 2.9f) && hypot(it.x - ball.x, it.y - ball.y) < reach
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
    var contested = false
    // Linemen and receivers who haven't turned around let it sail by.
    val looking = ball.tipped || ball.age > a.reaction * 0.5f
    if (a !in receivers || !looking) return
    if (!ball.tipped) {
        contested = actors.any { !it.offense && it.upright && it.distanceTo(a) < CONTEST }
        if (contest(a)) return
    }
    val covered = actors.any { !it.offense && it.upright && it.distanceTo(a) < 1.5f }
    var chance = (if (covered) 0.83f / skill else 0.93f) + (a.hands - 0.5f) * 0.14f + a.player.stars * 0.03f +
        (if (a.has(Ability.SURE_HANDS)) 0.08f else 0f)
    if (bullet) chance -= 0.05f
    if (a.act == Act.DIVE && !a.has(Ability.CIRCUS_CATCH)) chance -= 0.2f
    chance += when (adjust) {
        Adjust.AGGRESSIVE -> -0.14f
        Adjust.RUN_AFTER -> -0.14f
        Adjust.POSSESSION -> 0.07f
        null -> 0f
    }
    if (ball.tipped) chance -= 0.55f
    if (rng.nextFloat() < chance) catchBall(a, contested)
    else if (rng.nextFloat() < if (adjust == Adjust.AGGRESSIVE) 0.55f else 0.12f) {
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
private const val CONTEST = 2.6f

/** 0..1: how hard he is closing on the ball as it arrives. */
private fun PlaySim.momentum(d: Actor): Float {
    val dx = ball.x - d.x
    val dy = ball.y - d.y
    val len = hypot(dx, dy).coerceAtLeast(0.3f)
    return ((d.vx * dx + d.vy * dy) / len / d.speed).coerceIn(0f, 1f)
}

/** A perfect ball: on the receiver's numbers with every defender on the wrong side of him. */
private fun PlaySim.threaded(r: Actor, crowd: List<Actor>): Boolean {
    val (lx, ly, _) = ball.landing()
    val miss = r.distanceTo(lx, ly)
    return miss < 0.85f && crowd.all { it.distanceTo(lx, ly) > miss + 1f }
}

/** One defender's own chance of getting to the ball. */
private fun PlaySim.playChance(r: Actor, d: Actor): Float {
    val close = (1f - d.distanceTo(r) / CONTEST).coerceIn(0f, 1f)
    val reach = d.player.height - r.player.height
    var c = 0.16f + close * 0.45f + (Player.unit(d.player.tec) - r.hands) * 0.2f + reach * 0.015f +
        momentum(d) * 0.12f + d.player.stars * 0.05f
    // A tight end with a height edge goes up and takes it.
    if (r.role == Role.TE && reach < 0) c += reach * 0.025f - Player.unit(r.player.agi) * 0.08f
    if (r.has(Ability.SKY_HOOK) || r.has(Ability.HIGH_POINT)) c *= 0.75f
    if (d.inZone(Zone.NO_FLY)) c *= 1.7f
    if (d.blind) c *= 0.45f
    return (c * skill).coerceIn(0.03f, 0.75f)
}

/**
 * Every defender around the catch gets a say before the receiver does, and each extra body makes
 * it much harder: throwing into two or three men is asking for it. Returns true if one got there.
 */
private fun PlaySim.contest(r: Actor): Boolean {
    val crowd = actors.filter {
        !it.offense && it.act != Act.DOWN && it.stun <= 0f && it.ballCool <= 0f &&
            it.distanceTo(r) < CONTEST && ball.age >= it.reaction * 0.6f
    }
    if (crowd.isEmpty()) return false
    val needle = threaded(r, crowd)
    val chances = crowd.map { playChance(r, it) }
    var miss = 1f
    for (c in chances) miss *= 1f - c
    var p = 1f - miss + when (crowd.size) { 1 -> 0f; 2 -> 0.26f; else -> 0.46f }
    if (needle) p *= if (crowd.size == 1) 0.3f else 0.45f
    p *= when (r.player.tier) { Tier.NORMAL -> 1f; Tier.STAR -> 0.85f; Tier.XFACTOR -> 0.75f }
    // Double Me wins one on one, but even he can't beat a whole secondary.
    if (r.inZone(Zone.DOUBLE_ME) || r.inZone(Zone.MISMATCH))
        p *= when (crowd.size) { 1 -> 0.2f; 2 -> 0.45f; else -> 0.7f }
    if (bullet) p *= 0.85f
    p *= when (adjust) {
        Adjust.AGGRESSIVE -> 0.5f
        Adjust.RUN_AFTER -> 1.15f
        Adjust.POSSESSION -> 0.75f
        null -> 1f
    }
    p = p.coerceAtMost(0.92f)
    crowd.forEach { it.ballCool = 10f }
    if (rng.nextFloat() >= p) return false

    // Who got there: the better placed, the likelier.
    var roll = rng.nextFloat() * chances.sum()
    var d = crowd.last()
    for (i in crowd.indices) {
        roll -= chances[i]
        if (roll < 0f) { d = crowd[i]; break }
    }
    val heavy = d.role == Role.S || Player.unit(d.player.str) > 0.6f || d.player.stars > 0
    var pick = when (crowd.size) { 1 -> 0.15f; 2 -> 0.32f; else -> 0.45f } +
        d.player.stars * 0.04f + (d.awareness - 0.5f) * 0.1f + if (d.has(Ability.BALL_HAWK)) 0.15f else 0f
    // Going up for it leaves it hanging for the defender; cradling it gives him little to take.
    if (adjust == Adjust.AGGRESSIVE) pick += 0.22f
    if (adjust == Adjust.POSSESSION) pick *= 0.5f
    if (d.blind) pick = 0f
    val hitter = d.has(Ability.HIT_STICK)
    // A man stretched out in mid air is there to be hit.
    val exposed = adjust == Adjust.AGGRESSIVE
    facts.loser = r
    when {
        // Arriving at full speed with some weight behind him: he goes through the man.
        momentum(d) > (if (hitter || exposed) 0.4f else 0.7f) && (heavy || hitter || exposed) && rng.nextFloat() < (if (hitter) 0.75f else 0.55f) -> {
            facts.breaker = d
            ball.deflect(rng, swat = true)
            r.knockDown(1.1f)
            d.knockDown(0.6f)
            hurt(r, 0.02f)
            call("BIG HIT - BROKEN UP!")
        }
        rng.nextFloat() < pick -> intercept(d)
        else -> {
            facts.breaker = d
            ball.deflect(rng, swat = !exposed || rng.nextBoolean())
            call("SWATTED!")
        }
    }
    return true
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
        ball.tipped -> 0.22f
        covering -> 0.12f
        else -> 0.34f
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

private fun PlaySim.catchBall(a: Actor, contested: Boolean = false) {
    // Some men can get their feet down where others can't.
    val grace = when {
        a.has(Ability.TOE_DRAG) -> 1.2f
        adjust == Adjust.POSSESSION -> 0.6f
        else -> 0f
    }
    if (a.y < -grace || a.y > FIELD_WIDTH + grace || a.x > GOAL + 10f) {
        ball.deflect(rng)
        ball.live = false
        finish(PlayEnd.INCOMPLETE, los, "OUT OF BOUNDS")
        return
    }
    val toes = a.y < 0f || a.y > FIELD_WIDTH
    val diving = a.act == Act.DIVE
    facts.catcher = a
    facts.beaten = actors.filter { !it.offense }.minByOrNull { it.distanceTo(a) }
    facts.catchX = a.x
    giveBall(a)
    if (adjust == Adjust.AGGRESSIVE) call("SPECTACULAR CATCH!")
    when {
        adjust == Adjust.RUN_AFTER -> {
            immune = 0.15f
            a.slow(0.15f, 0.5f)
            if (contested) a.stun = 0.15f
        }
        contested || adjust == Adjust.AGGRESSIVE -> {
            // Winning a fight for the ball takes all his speed; he has to gather before he can run.
            immune = 0f
            a.vx *= 0.3f
            a.vy *= 0.3f
            a.stun = if (adjust == Adjust.AGGRESSIVE) 0.6f else 0.45f
        }
        else -> {
            // Securing it breaks stride.
            immune = 0.05f
            a.vx *= 0.75f
            a.vy *= 0.75f
            a.slow(0.25f, 0.7f)
        }
    }
    when {
        a.x >= GOAL -> finish(PlayEnd.TOUCHDOWN, GOAL, "TOUCHDOWN!")
        toes -> downAt(a, a.x, PlayEnd.OUT_OF_BOUNDS, "TOE TAP!")
        adjust == Adjust.POSSESSION -> {
            a.knockDown(1f)
            downAt(a, a.x, PlayEnd.TACKLED, "SECURE CATCH")
        }
        diving -> downAt(a, a.x, PlayEnd.TACKLED, "DIVING CATCH")
    }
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
