package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Decides where every player without the ball wants to go. */
internal fun PlaySim.think(dt: Float) {
    val c = carrier
    for (a in actors) {
        if (a === c || !a.upright) continue
        a.thinkIn -= dt
        when {
            // Linemen already locked up are moved by the block itself.
            a.foe != null -> {}
            ball.inAir && goForBall(a, dt) -> {}
            c != null && c.offense != a.offense -> pursue(a, c, dt)
            c != null -> leadBlock(a, c, dt)
            a.offense -> offenseBeforeThrow(a)
            else -> defenseBeforeThrow(a, dt)
        }
    }
}

/** Receivers and defensive backs attack a ball in flight, diving when they have to. */
private fun PlaySim.goForBall(a: Actor, dt: Float): Boolean {
    if (!ball.live) return false
    val eligible = if (a.offense) a in receivers else a.role != Role.DL
    if (!eligible) return false
    val (lx, ly, t) = ball.landing()
    val dist = a.distanceTo(lx, ly)
    val range = if (ball.tipped) 8f else if (a.offense) 11f else 14f
    val noticed = ball.age > (if (ball.tipped) 0.1f else a.reaction / skill.coerceAtLeast(0.9f))
    if (!noticed || dist > range) return false
    a.runTo(lx, ly, 1f, ease = dist < 1.5f)
    // Lay out when running alone won't get there.
    val reachable = a.speed * t + 0.7f
    if (t < 0.3f && dist > reachable && dist < reachable + 2.2f && lx >= 0f && ly in 0f..FIELD_WIDTH &&
        rng.nextFloat() < dt * 14f * a.aggression) a.diveAt(lx, ly, 1.35f)
    return true
}

private fun PlaySim.offenseBeforeThrow(a: Actor) {
    when {
        a === qb -> pocket(a)
        a.role == Role.OL -> protect(a)
        a === runningBack && isRunPlay -> {}
        // On a run call the receivers stalk block.
        isRunPlay -> blockNearest(a)
        a === runningBack && elapsed < 2.2f && pickUpBlitz(a) -> {}
        else -> runRoute(a)
    }
}

/** The quarterback drops back and slides away from pressure. */
private fun PlaySim.pocket(q: Actor) {
    q.face = 1
    if (phase != Phase.DROPBACK) return
    var tx = los - 7f
    var ty = q.y
    val rusher = actors.filter { !it.offense && it.free && it.foe == null }.minByOrNull { it.distanceTo(q) }
    if (rusher != null && rusher.distanceTo(q) < 4f) {
        ty += if (rusher.y > q.y) -2f else 2f
        tx = max(los - 9f, q.x - if (rusher.x > q.x) 1f else 0f)
    }
    q.runTo(tx, ty, 0.45f)
    q.face = 1
}

private fun PlaySim.pickUpBlitz(back: Actor): Boolean {
    val threat = actors.filter { !it.offense && it.free && it.foe == null && it.blitz && it.x < los + 1f }
        .minByOrNull { it.distanceTo(qb) } ?: return false
    if (threat.distanceTo(qb) > 9f) return false
    goBlock(back, threat, qb.x, qb.y)
    return true
}

private fun PlaySim.runRoute(r: Actor) {
    val point = r.route.getOrNull(r.routeIndex)
    if (point != null) {
        r.runTo(point.first, point.second, 1f, ease = false)
        if (r.distanceTo(point.first, point.second) < 0.8f) r.routeIndex++
        return
    }
    if (r.checkdown) {
        // Sit in the soft spot and show the quarterback a target.
        val near = actors.filter { !it.offense && it.upright }.minByOrNull { it.distanceTo(r) }
        if (near != null && near.distanceTo(r) < 4f) {
            r.runTo(r.x + (r.x - near.x), (r.y + (r.y - near.y) * 2f).coerceIn(2f, FIELD_WIDTH - 2f), 0.55f)
        }
        r.face = -1
        return
    }
    getOpen(r)
}

/** After the route: keep moving and work toward grass. */
private fun PlaySim.getOpen(r: Actor) {
    var spot = r.openSpot
    if (spot == null || r.thinkIn <= 0f || r.distanceTo(spot.first, spot.second) < 1.5f) {
        r.thinkIn = 0.7f + rng.nextFloat() * 0.5f
        spot = (0 until 8).map {
            val x = (r.x + rng.nextFloat() * 18f - 6f).coerceIn(los + 2f, max(los + 3f, 108f))
            val y = (r.y + rng.nextFloat() * 24f - 12f).coerceIn(2f, FIELD_WIDTH - 2f)
            x to y
        }.maxByOrNull { (x, y) ->
            val open = actors.filter { !it.offense }.minOf { it.distanceTo(x, y) }
            val crowd = receivers.filter { it !== r }.minOf { it.distanceTo(x, y) }
            min(open, 8f) + min(crowd, 6f) * 0.5f + (x - los) * 0.08f
        }
        r.openSpot = spot
    }
    r.runTo(spot!!.first, spot.second, 0.92f, ease = false)
}

private fun PlaySim.defenseBeforeThrow(d: Actor, dt: Float) {
    d.face = -1
    val reading = runReadAt >= 0f && elapsed - runReadAt > d.reaction / skill
    val ballMan = if (handedToBack()) runningBack else qb
    when {
        d.role == Role.DL || d.blitz -> rush(d, ballMan)
        // Run read: the second level fills, the deep man stays honest.
        reading && isRunPlay && phase == Phase.DROPBACK && !d.deepZone -> d.runTo(los + 2f, ballMan.y, 0.9f)
        d.mark != null -> manCover(d, d.mark!!, dt)
        d.zone != null -> zoneCover(d)
    }
}

private fun PlaySim.handedToBack() = isRunPlay && carrier === runningBack

private fun PlaySim.rush(d: Actor, target: Actor) {
    var tx = target.x
    var ty = target.y
    // Swing around a blocker standing in the way.
    val wall = actors.firstOrNull {
        it.offense && it.role == Role.OL && it.upright && it.distanceTo(d) < 2f && it.x < d.x && abs(it.y - d.y) < 0.9f
    }
    if (wall != null && d.noBlock > 0f) {
        ty = d.y + if (d.y > wall.y) 3f else -3f
        tx = d.x - 2f
    }
    d.runTo(tx, ty, 1f, ease = false)
    if (d.free && d.distanceTo(target) in 1.3f..2.6f && rng.nextFloat() < 0.02f * d.aggression)
        d.diveAt(target.x + target.vx * 0.2f, target.y + target.vy * 0.2f)
}

private fun PlaySim.manCover(d: Actor, m: Actor, dt: Float) {
    val k = (dt / (d.reaction / skill)).coerceAtMost(1f)
    d.seenVx += (m.vx - d.seenVx) * k
    d.seenVy += (m.vy - d.seenVy) * k
    // Give a cushion off the snap, then close into the hip pocket.
    val cushion = max(0.8f, 4f - elapsed * 1.6f) + max(0f, d.seenVx - 5f) * 0.25f
    val inside = if (m.y < mid) 0.6f else -0.6f
    if (m.x < los + 1f && m === runningBack) {
        d.runTo(los + 4f, m.y, 0.7f)
    } else {
        d.runTo(m.x + d.seenVx * 0.3f + cushion, m.y + d.seenVy * 0.3f + inside, 1f, ease = false)
        if (d.distanceTo(m.x + cushion, m.y + inside) < 0.6f) { d.wantX = d.seenVx; d.wantY = d.seenVy }
    }
}

private fun PlaySim.zoneCover(d: Actor) {
    val (zx, zy) = d.zone ?: return
    if (d.deepZone) {
        // Stay on top of everything in this part of the field.
        val width = if (zoneCoverage) 11f else 30f
        val threat = receivers.filter { abs(it.y - zy) < width }.maxByOrNull { it.x }
        val x = max(zx, (threat?.x ?: zx) + 3.5f).coerceAtMost(108f)
        val y = if (threat != null && threat.x > zx - 8f) (threat.y * 0.7f + zy * 0.3f) else zy
        d.runTo(x, y, if (elapsed < 0.6f) 0.5f else 0.95f)
    } else {
        val man = receivers.filter { it.distanceTo(zx, zy) < 9f }.minByOrNull { it.distanceTo(d) }
        if (man != null) d.runTo(man.x + 1.2f, man.y * 0.8f + zy * 0.2f, 0.9f)
        else d.runTo(zx, zy + (qb.y - zy) * 0.15f, 0.6f)
    }
}

/** Chase the ball carrier at an angle that cuts him off, and dive when he is getting away. */
private fun PlaySim.pursue(d: Actor, c: Actor, dt: Float) {
    // Linebackers have to see through the fake before they commit.
    val wait = d.reaction / skill + if (isRunPlay && d.role == Role.LB) 0.2f else 0f
    if (runReadAt >= 0f && elapsed - runReadAt < wait && d.role != Role.DL) {
        d.wantX = d.vx; d.wantY = d.vy
        return
    }
    val dist = d.distanceTo(c)
    val lead = min(0.9f, dist / d.speed * 0.8f)
    var tx = c.x + c.vx * lead
    var ty = c.y + c.vy * lead
    // Deep men keep the runner in front of them.
    if (d.role == Role.S && dist > 8f) tx += if (c.offense) 3f else -3f
    if (dist < 2f) { tx = c.x + c.vx * 0.12f; ty = c.y + c.vy * 0.12f }
    d.runTo(tx, ty, 1f, ease = false)
    if (d.free && dist in 1.2f..3f) {
        val away = (c.vx - d.vx) * (c.x - d.x) + (c.vy - d.vy) * (c.y - d.y) > 0f
        val urge = if (away) 7f else 1.5f
        if (rng.nextFloat() < dt * urge * d.aggression)
            d.diveAt(c.x + c.vx * 0.25f, c.y + c.vy * 0.25f)
    }
}

/** An interceptor runs it back, weaving away from whoever is closest in front of him. */
internal fun PlaySim.returnKick(c: Actor) {
    val threat = actors.filter { it.offense && it.upright && it.x < c.x + 1f }.minByOrNull { it.distanceTo(c) }
    var side = 0f
    if (threat != null && threat.distanceTo(c) < 6f) side = if (threat.y > c.y) -0.6f else 0.6f
    if (c.y < 5f) side = 0.5f
    if (c.y > FIELD_WIDTH - 5f) side = -0.5f
    c.wantX = -c.speed * 0.95f
    c.wantY = c.speed * side
}

/** After the whistle: momentum carries everyone, then they celebrate, sulk or jog back. */
internal fun PlaySim.settle(dt: Float) {
    val end = result?.end ?: return
    val turnover = end == PlayEnd.INTERCEPTION || end == PlayEnd.FUMBLE
    val gain = (result?.spot ?: los) - los
    val offenseHappy = !turnover && end != PlayEnd.SACK && end != PlayEnd.SAFETY && end != PlayEnd.INCOMPLETE &&
        (end == PlayEnd.TOUCHDOWN || gain >= 8f || message == "FIRST DOWN!")
    val defenseHappy = turnover || end == PlayEnd.SACK || end == PlayEnd.SAFETY ||
        end == PlayEnd.INCOMPLETE || gain <= 1f
    val star = carrier ?: actors.minByOrNull { hypot(it.x - ball.x, it.y - ball.y) }!!
    actors.forEachIndexed { i, a ->
        a.release()
        a.wantX = 0f
        a.wantY = 0f
        if (!a.upright || overTime < 0.35f + i % 5 * 0.08f) {
            // Still rolling out of the play.
            if (a.upright) { a.wantX = a.vx * 0.6f; a.wantY = a.vy * 0.6f }
            return@forEachIndexed
        }
        val happy = if (a.offense) offenseHappy else defenseHappy
        if (happy) {
            val near = a.distanceTo(star)
            if (a === star || near < 4f) a.celebrating = overTime > 0.6f
            else if (near < 22f && i % 3 != 0) a.runTo(star.x + sin(i * 2.4f) * 3f, star.y + sin(i * 1.7f) * 3f, 0.6f)
            else a.celebrating = i % 2 == 0 && overTime > 0.9f
        } else if (i % 4 != 0) {
            // Trudge back toward the huddle.
            a.runTo(los + if (a.offense) -8f else 8f, mid + (i % 11 - 5) * 2f, 0.3f)
        }
    }
}

/** Keeps bodies from standing inside one another. */
internal fun PlaySim.spreadOut() {
    for (i in actors.indices) {
        val a = actors[i]
        if (!a.upright || a === carrier) continue
        for (j in i + 1 until actors.size) {
            val b = actors[j]
            if (!b.upright || b === carrier || a.foe === b) continue
            val dx = b.x - a.x
            val dy = b.y - a.y
            val d = hypot(dx, dy)
            if (d >= 0.9f || d < 0.001f) continue
            val push = (0.9f - d) * 0.3f / d
            a.x -= dx * push; a.y -= dy * push
            b.x += dx * push; b.y += dy * push
        }
    }
}
