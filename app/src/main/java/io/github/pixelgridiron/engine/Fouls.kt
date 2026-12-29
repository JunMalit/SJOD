package io.github.pixelgridiron.engine

import kotlin.math.hypot

/*
 * How players commit fouls. Each snap has at most one planned foul; these functions
 * wait for the right moment and make it happen where you can see it.
 */

internal fun PlaySim.throwFlag(foul: Foul, by: Actor, x: Float = by.x, y: Float = by.y) {
    if (flag != null) return
    flag = Flag(foul, by.offense, by.player.number, (x / YARD).coerceIn(0f, 100f), y.coerceIn(1f, FIELD_WIDTH - 1f))
    flagAge = 0f
    plan = null
}

/** Sloppy players draw more flags. */
internal fun PlaySim.culprit(pool: List<Actor>): Actor {
    val weights = pool.map { 1.2f - Player.unit(it.player.awr) }
    var roll = rng.nextFloat() * weights.sum()
    pool.forEachIndexed { i, a ->
        roll -= weights[i]
        if (roll < 0f) return a
    }
    return pool.last()
}

/** A lineman flinches or a defender jumps while the offense waits. */
internal fun PlaySim.preSnapFouls(dt: Float) {
    val foul = plan ?: return
    if (!foul.preSnap) return
    setTime += dt
    var man = jumper
    if (man == null) {
        if (setTime < jumpAt) return
        man = pickJumper(foul)
        jumper = man
    }
    jumpTime += dt
    when (foul) {
        Foul.FALSE_START -> {
            man.x += dt * 4f
            if (jumpTime > 0.25f) deadBall(foul, man, "FALSE START!")
        }
        Foul.NEUTRAL_ZONE -> {
            man.x -= dt * 6f
            if (man.x < los - 0.4f) deadBall(foul, man, "NEUTRAL ZONE!")
        }
        else -> if (unabated) {
            man.runTo(qb.x, qb.y, 1f, ease = false)
            man.step(dt)
            if (man.distanceTo(qb) < 1.6f) deadBall(Foul.OFFSIDE, man, "OFFSIDE!")
        } else if (jumpTime < 1.1f) {
            // Across the line: snap now for a free play.
            if (man.x > los - 0.9f) man.x -= dt * 5f
        } else {
            man.x += dt * 3f
            // He got back in time.
            if (man.x > los + 0.9f) { man.x = los + 0.9f; plan = null; jumper = null }
        }
    }
}

private fun PlaySim.pickJumper(foul: Foul): Actor =
    if (foul == Foul.FALSE_START) culprit(actors.filter { it.role == Role.OL || it.role == Role.TE })
    else culprit(actors.filter { it.role == Role.DL })

private fun PlaySim.deadBall(foul: Foul, by: Actor, text: String) {
    throwFlag(foul, by, los, by.y)
    finish(PlayEnd.DEAD, los, text)
}

/** Called as the ball is snapped. Returns false if the snap never happens. */
internal fun PlaySim.foulsAtSnap(): Boolean {
    val foul = plan ?: return true
    if (!foul.preSnap) return true
    val man = jumper ?: pickJumper(foul).also { jumper = it }
    when {
        foul == Foul.FALSE_START -> {
            man.x += 0.8f
            deadBall(foul, man, "FALSE START!")
            return false
        }
        foul == Foul.NEUTRAL_ZONE -> {
            man.x = los - 0.4f
            deadBall(foul, man, "NEUTRAL ZONE!")
            return false
        }
        // The whistle beats the snap when he has a free shot.
        unabated && jumpTime > 0f -> {
            deadBall(foul, man, "OFFSIDE!")
            return false
        }
        else -> {
            if (man.x > los - 0.4f) man.x = los - 0.4f
            throwFlag(Foul.OFFSIDE, man, los, man.y)
            call("FREE PLAY!")
        }
    }
    return true
}

internal fun PlaySim.liveFouls(dt: Float) {
    grabTime -= dt
    holder?.let { h -> if (grabTime > 0f) held?.let { it.vx *= 0.88f; it.vy *= 0.88f; h.runTo(it.x, it.y, 1.1f) } }
    val foul = plan ?: return
    if (elapsed < foulAt) return
    when (foul) {
        Foul.OFF_HOLDING -> {
            val pool = actors.filter { it.offense && it.foe != null && it.upright }
            if (pool.isEmpty()) return
            val man = culprit(pool)
            holder = man
            held = man.foe
            throwFlag(foul, man)
        }
        Foul.DEF_HOLDING -> {
            if (ball.inAir || carrier != null) return
            val pairs = actors.filter { !it.offense && (it.role == Role.CB || it.role == Role.S || it.role == Role.LB) && it.free }
                .mapNotNull { d -> receivers.firstOrNull { it.upright && it.distanceTo(d) < 1.9f }?.let { d to it } }
            if (pairs.isEmpty()) return
            val (d, r) = pairs[rng.nextInt(pairs.size)]
            holder = d
            held = r
            grabTime = 0.7f
            r.vx *= 0.3f
            r.vy *= 0.3f
            throwFlag(foul, d, r.x, r.y)
        }
        Foul.DEF_INTERFERENCE, Foul.OFF_INTERFERENCE -> interference(foul)
        Foul.ROUGHING_PASSER -> roughThePasser()
        Foul.BLOCK_IN_BACK -> {
            val c = carrier ?: return
            if (phase != Phase.CARRY || !c.offense || c.x < los + 3f) return
            for (a in actors) {
                if (!a.offense || a === c || !a.free) continue
                val d = actors.firstOrNull { !it.offense && it.upright && it.distanceTo(a) < 2.2f && it.distanceTo(c) < 14f } ?: continue
                a.diveAt(d.x, d.y, 1.3f)
                d.knockDown(1.3f)
                d.vx += 5f
                throwFlag(foul, a, d.x, d.y)
                return
            }
        }
        else -> {}
    }
}

/** A defender gets too much in the way, or a receiver pushes off, just as the ball arrives. */
private fun PlaySim.interference(foul: Foul) {
    if (phase != Phase.PASS || !ball.live || ball.tipped) return
    val (lx, ly, t) = ball.landing()
    if (t > 0.4f || lx < los + 1f) return
    val r = receivers.filter { it.upright && it.distanceTo(lx, ly) < 5f }.minByOrNull { it.distanceTo(lx, ly) } ?: return
    val d = actors.filter { !it.offense && it.free && it.role != Role.DL && it.distanceTo(r) < 3.8f }
        .minByOrNull { it.distanceTo(r) } ?: return
    if (foul == Foul.DEF_INTERFERENCE) {
        d.diveAt(r.x, r.y, 1.6f)
        r.vx *= 0.4f
        r.vy *= 0.4f
        // Usually enough to stop the catch.
        if (rng.nextFloat() < 0.75f) r.stun = 0.7f
        throwFlag(foul, d, r.x, r.y)
    } else {
        d.knockDown(1.1f)
        d.vx -= (r.x - d.x) * 4f
        d.vy -= (r.y - d.y) * 4f
        throwFlag(foul, r, r.x, r.y)
    }
}

/** A rusher who is a step late keeps coming after the ball is gone. */
private fun PlaySim.roughThePasser() {
    if (phase != Phase.PASS || !qb.upright) return
    var man = lateHitter
    if (man == null) {
        man = actors.filter { !it.offense && it.upright && (it.role == Role.DL || it.blitz || it.role == Role.LB) }
            .minByOrNull { it.distanceTo(qb) }?.takeIf { it.distanceTo(qb) < 9f && ball.age < 0.3f } ?: return
        man.release()
        lateHitter = man
    }
    man.runTo(qb.x, qb.y, 1.25f, ease = false)
    if (man.distanceTo(qb) < 3f) man.diveAt(qb.x, qb.y, 1.8f)
    if (man.distanceTo(qb) < 1.4f) {
        qb.knockDown(2f)
        qb.vx = man.vx * 0.8f
        qb.vy = man.vy * 0.8f
        throwFlag(Foul.ROUGHING_PASSER, man, qb.x, qb.y)
        call("LATE HIT!")
        hurt(qb, 0.12f)
    }
}

/** Fouls that come with a tackle: a grabbed face mask or a hit on the passer that is far too hard. */
internal fun PlaySim.tackleFouls(c: Actor, d: Actor) {
    if (!c.offense) return
    when {
        plan == Foul.FACE_MASK -> throwFlag(Foul.FACE_MASK, d, c.x, c.y)
        plan == Foul.ROUGHING_PASSER && c === qb && phase == Phase.DROPBACK -> {
            c.vx = d.vx * 1.6f
            c.vy = d.vy * 1.6f
            c.knockDown(2.4f)
            throwFlag(Foul.ROUGHING_PASSER, d, c.x, c.y)
            call("WAY TOO HARD!")
            hurt(c, 0.15f)
        }
    }
}

/** Late hits and taunting happen after the whistle. */
internal fun PlaySim.deadBallFouls() {
    val foul = plan ?: return
    val end = result?.end ?: return
    val gain = (result?.spot?.times(YARD) ?: los) - los
    if (foul == Foul.ROUGHNESS) {
        if (end != PlayEnd.TACKLED && end != PlayEnd.OUT_OF_BOUNDS && end != PlayEnd.SACK) return
        val c = carrier ?: qb
        val man = lateHitter ?: actors.filter { !it.offense && it.upright && it.distanceTo(c) < 8f }
            .minByOrNull { it.distanceTo(c) }?.also { lateHitter = it } ?: return
        if (overTime < 0.35f) return
        man.diveAt(c.x, c.y, 1.5f)
        if (man.distanceTo(c) < 1.6f) {
            c.knockDown(1.2f)
            throwFlag(foul, man, c.x, c.y)
            hurt(c, 0.1f)
        } else if (man.upright) man.runTo(c.x, c.y)
    } else if (foul == Foul.TAUNTING && overTime > 1f) {
        val offenseWon = end == PlayEnd.TOUCHDOWN || (end == PlayEnd.TACKLED || end == PlayEnd.OUT_OF_BOUNDS) && gain >= 8f
        val defenseWon = end == PlayEnd.SACK || end == PlayEnd.INCOMPLETE || end == PlayEnd.TACKLED && gain <= 0f
        if (!offenseWon && !defenseWon) return
        val star = carrier ?: qb
        val man = if (offenseWon) star else actors.filter { !it.offense && it.upright }
            .minByOrNull { hypot(it.x - ball.x, it.y - ball.y) } ?: return
        taunter = man
        throwFlag(foul, man)
    }
}
