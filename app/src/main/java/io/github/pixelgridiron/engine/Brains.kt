package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Decides where every player without the ball wants to go. */
internal fun PlaySim.think(dt: Float) {
    val c = carrier
    for (a in actors) {
        if (a === c || !a.upright) continue
        a.thinkIn -= dt
        a.chasing = c != null
        when {
            // Linemen already locked up are moved by the block itself.
            a.offense && slipOut(a) -> {}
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
    if (!eligible || a.blocksAfterRoute || !sees(a)) return false
    val (lx, ly, t) = ball.landing()
    val dist = a.distanceTo(lx, ly)
    val range = if (ball.tipped) 8f else if (a.offense) 11f else 14f
    val noticed = ball.age > (if (ball.tipped) 0.1f else a.reaction / skill.coerceAtLeast(0.9f) +
        if (!a.offense && qb.has(Ability.NO_LOOK)) 0.15f else 0f)
    if (!noticed || dist > range) return false
    // A deep man who can't get there stays between the catch and the goal line to make the tackle.
    if (!a.offense && a.deepZone && dist > a.speed * t + 1.6f) {
        a.runTo(min(lx + 5f, GOAL + 1f), ly, 1f, ease = false)
        return true
    }
    a.runTo(lx, ly, 1f, ease = dist < 1.5f)
    // Told to go get it: meet the ball in the air, or sell out with a dive.
    if (a.offense && adjust == Adjust.AGGRESSIVE && !ball.tipped && t < 0.42f) {
        val run = a.speed * t
        if (dist <= run + 0.7f) { if (a.leap <= 0f) a.leap = 0.45f }
        else if (dist < run + 3.5f && ly in 0f..FIELD_WIDTH) a.diveAt(lx, ly, 1.5f)
        return true
    }
    // Lay out when running alone won't get there.
    val reachable = a.speed * t + 0.7f
    if (t < 0.3f && dist > reachable && dist < reachable + 2.2f && lx >= 0f && ly in 0f..FIELD_WIDTH &&
        rng.nextFloat() < dt * 14f * a.aggression) a.diveAt(lx, ly, 1.35f)
    return true
}

/** A man with his back turned only finds the ball once his head comes round or hands go up. */
internal fun PlaySim.sees(a: Actor): Boolean {
    if (a.offense || !a.blind || ball.tipped) return true
    val handsUp = ball.landing().third < 0.3f
    return handsUp || ball.age > 0.3f + (1f - a.awareness) * 0.35f
}

private fun PlaySim.offenseBeforeThrow(a: Actor) {
    when {
        a === qb -> pocket(a)
        a.role == Role.OL -> protect(a)
        a === runningBack && isRunPlay -> {}
        call == PlayCall.JET && a === jetMan && isRunPlay && elapsed < 1f -> jetPath.getOrNull(1)?.let { a.runTo(it.first, it.second, 1f, ease = false) }
        a === runningBack && faking -> a.runTo(los - 1f, mid, 0.9f, ease = false)
        // On a run call the receivers stalk block.
        isRunPlay -> blockNearest(a)
        a === runningBack && elapsed < 2.2f && call != PlayCall.RB_SCREEN && pickUpBlitz(a) -> {}
        else -> runRoute(a)
    }
}

/** The quarterback drops back and slides away from pressure. */
private fun PlaySim.pocket(q: Actor) {
    q.face = 1
    if (phase != Phase.DROPBACK) return
    val stick = steer
    if (stick != null) userQb = true
    if (userQb && !handOffPending) {
        // The stick's own length says walk or sprint.
        val pace = q.speed
        q.wantX = (stick?.first ?: 0f) * pace
        q.wantY = (stick?.second ?: 0f) * pace
        // Pulling up from a sprint takes a few steps.
        val braking = hypot(q.vx, q.vy) > q.speed * 0.55f && hypot(q.wantX, q.wantY) < q.speed * 0.55f
        q.accel = if (braking) 9f else 20f + q.agility * 8f
        return
    }
    if (handOffPending && (run.pitch || call == PlayCall.JET)) return
    if (handOffPending && set.underCenter) {
        // Turn and run the ball back to the deep man.
        q.runTo(los - 4.8f, mid, 0.85f)
        q.face = -1
        return
    }
    if (handOffPending || faking) { q.runTo(runningBack.x, runningBack.y, 0.35f); q.face = 1; return }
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
        // Gear down to plant before a sharp break; round off gentle ones.
        val next = r.route.getOrNull(r.routeIndex + 1)
        var sharp = next == null && r.checkdown
        if (next != null) {
            val ax = point.first - r.x
            val ay = point.second - r.y
            val bx = next.first - point.first
            val by = next.second - point.second
            val len = hypot(ax, ay) * hypot(bx, by)
            sharp = len > 0.1f && (ax * bx + ay * by) / len < 0.55f
        }
        val dist = r.distanceTo(point.first, point.second)
        val pace = if (sharp && dist < 2.5f && !r.has(Ability.ROUTE_TECH)) 0.7f + r.agility * 0.15f else 1f
        r.runTo(point.first, point.second, pace, ease = false)
        if (dist < if (sharp) 0.9f else 1.6f) r.routeIndex++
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
    if (r.blocksAfterRoute) { blockNearest(r); return }
    getOpen(r)
}

/** After the route: keep moving and work toward grass. */
private fun PlaySim.getOpen(r: Actor) {
    var spot = r.openSpot
    if (spot == null || r.thinkIn <= 0f || r.distanceTo(spot.first, spot.second) < 1.5f) {
        r.thinkIn = 0.7f + rng.nextFloat() * 0.5f
        spot = (0 until 8).map {
            val x = (r.x + rng.nextFloat() * 18f - 6f).coerceIn(los + 2f, max(los + 3f, GOAL + 8f))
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
        // Play action: linebackers and the box safety bite; sharp ones recover sooner.
        playAction && !isRunPlay && (d.role == Role.LB || d.role == Role.S && !d.deepZone) &&
            elapsed < 1.35f - d.awareness * 0.5f -> d.runTo(los + 1f, mid, 0.8f)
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
    if (d.free && d.distanceTo(target) in 1.3f..2.6f && rng.nextFloat() < 0.02f * PlaySim.PACE * d.aggression)
        d.diveAt(target.x + target.vx * 0.2f, target.y + target.vy * 0.2f)
}

/** How late a defender sees what his man is doing: 150 to 300 ms. */
private fun PlaySim.readLag(d: Actor) = (0.3f - d.awareness * 0.15f) / skill.coerceIn(0.9f, 1.1f) *
    (if (d.has(Ability.LOCKDOWN)) 0.7f else 1f) + (if (d.mark?.has(Ability.ROUTE_TECH) == true) 0.07f else 0f)

private fun PlaySim.manCover(d: Actor, m: Actor, dt: Float) {
    if (m.x < los + 1f && m === runningBack) {
        d.runTo(los + 4f, m.y, 0.7f)
        return
    }
    handFight(d, m, dt)
    val lag = readLag(d)
    val (px, py, pvx, pvy) = m.past(lag)
    // Stay a step inside and on top: take away the slant and post, give up the outside.
    val cushion = max(0.6f, 3f - elapsed * 1.6f) + max(0f, pvx - 6f) * 0.2f
    val inside = if (m.y < mid) 1.3f else -1.3f
    val tx = px + pvx * (lag + 0.25f) + cushion
    val ty = py + pvy * (lag + 0.25f) + inside
    d.runTo(tx, ty, 1f, ease = false)
    if (d.distanceTo(tx, ty) < 0.7f) { d.wantX = pvx; d.wantY = pvy }
}

/** A jam or a clean release off the line, then light contact in tight coverage. */
private fun PlaySim.handFight(d: Actor, m: Actor, dt: Float) {
    val gap = d.distanceTo(m)
    if (gap > 1.4f || !d.free || !m.upright) return
    val side = if (m.y > d.y) 1f else -1f
    if (!d.fought && m.x < los + 6f) {
        d.fought = true
        if (d.release + rng.nextFloat() * 0.5f + (if (d.has(Ability.PRESS_KING)) 0.25f else 0f) > m.release + 0.25f) {
            m.vx *= 0.45f; m.vy = m.vy * 0.45f + side * 1.5f
        } else {
            d.vx *= 0.4f; d.vy -= side * 2f
            m.vy += side * 1.5f
        }
    } else {
        val drag = 1f - dt * (0.4f + d.release)
        m.vx *= drag
        m.vy *= drag
    }
}

private fun PlaySim.zoneCover(d: Actor) {
    val (zx, zy) = d.zone ?: return
    if (d.deepZone) {
        // Stay on top of everything in this part of the field: nothing gets behind him.
        val threat = receivers.filter { abs(it.y - zy) < d.deepWidth }.maxByOrNull { it.x }
        val cushion = if (d.role == Role.S) 7f else 4.5f
        val x = max(zx, (threat?.x ?: zx) + cushion).coerceAtMost(GOAL + 8f)
        val y = if (threat != null && threat.x > zx - 9f) (threat.y * 0.65f + zy * 0.35f) else zy
        d.runTo(x, y, if (elapsed < 0.5f) 0.6f else 1f)
    } else {
        val man = receivers.filter { it.distanceTo(zx, zy) < 9f }.minByOrNull { it.distanceTo(d) }
        if (man != null) {
            val (px, py) = man.past(readLag(d))
            // Underneath men pass a deep route off rather than chase it.
            d.runTo(min(px + 1.2f, zx + 6f), py * 0.8f + zy * 0.2f, 0.9f)
        }
        else d.runTo(zx, zy + (qb.y - zy) * 0.15f, 0.6f)
    }
}

/** Seconds until a man running at [s] can cut off a runner, or null if he never will. */
private fun interceptTime(px: Float, py: Float, vx: Float, vy: Float, s: Float): Float? {
    val a = vx * vx + vy * vy - s * s
    val b = 2f * (px * vx + py * vy)
    val c = px * px + py * py
    if (abs(a) < 0.001f) return if (b < 0f) -c / b else null
    val disc = b * b - 4f * a * c
    if (disc < 0f) return null
    val r = sqrt(disc)
    return listOf((-b - r) / (2f * a), (-b + r) / (2f * a)).filter { it > 0f }.minOrNull()
}

/** Chase the ball carrier at an angle that cuts him off, and dive when he is getting away. */
private fun PlaySim.pursue(d: Actor, c: Actor, dt: Float) {
    // Linebackers have to see through the fake before they commit.
    // A screen takes the second level by surprise.
    val screen = call == PlayCall.BUBBLE || call == PlayCall.TUNNEL || call == PlayCall.RB_SCREEN || call == PlayCall.TE_SCREEN
    val wait = d.reaction / skill + if (!isRunPlay) (if (screen) 0.55f else 0f) else when (d.role) {
        Role.LB -> (if (gapOpen) 0.5f else 0.3f) + if (run.gap >= 10f) 0.35f else 0f
        Role.CB, Role.S -> if (run.gap >= 10f) 0.85f else 0.55f
        else -> 0f
    }
    if (runReadAt >= 0f && elapsed - runReadAt < wait && d.role != Role.DL) {
        d.wantX = d.vx; d.wantY = d.vy
        return
    }
    val dist = d.distanceTo(c)
    var tx: Float
    var ty: Float
    if (c.offense) {
        // Assume he turns on the jets toward the goal, and take the angle that gets there first.
        val vx = max(c.vx, c.speed * 0.8f)
        val vy = c.vy * 0.5f
        val t = interceptTime(c.x - d.x, c.y - d.y, vx, vy, d.speed)
        val lead = min(t ?: 2.5f, 2.5f)
        tx = min(c.x + vx * lead, GOAL + 0.5f)
        ty = (c.y + vy * lead).coerceIn(1f, FIELD_WIDTH - 1f)
        // No angle at all: the safety runs for the pylon side to force him out.
        if (t == null && d.role == Role.S) tx = min(tx + 4f, GOAL + 0.5f)
    } else {
        val lead = min(0.9f, dist / d.speed * 0.8f)
        tx = c.x + c.vx * lead
        ty = c.y + c.vy * lead
        if (d.role == Role.S && dist > 8f) tx -= 3f
    }
    if (dist < 2f) { tx = c.x + c.vx * 0.12f; ty = c.y + c.vy * 0.12f }
    d.runTo(tx, ty, if (d.has(Ability.CLOSER)) 1.1f else 1.04f, ease = false)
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
    // Nothing happened: nobody has anything to cheer about yet.
    if (end == PlayEnd.DEAD) {
        for (a in actors) { a.release(); a.wantX = 0f; a.wantY = 0f }
        return
    }
    val turnover = end == PlayEnd.INTERCEPTION || end == PlayEnd.FUMBLE
    val gain = (result?.spot?.times(YARD) ?: los) - los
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

/** The team that got the call lets everyone know about it. Offside gets the full production. */
internal fun PlaySim.penaltyShow() {
    taunter?.let { t ->
        t.wantX = 0f
        t.wantY = 0f
        t.celebrating = true
    }
    val f = flag ?: return
    val jumped = f.foul == Foul.OFFSIDE || f.foul == Foul.NEUTRAL_ZONE
    if (overTime < if (jumped) 0.5f else PlaySim.ANNOUNCE_AT) return
    actors.forEachIndexed { i, a ->
        // Not every flag is worth a party.
        if (a.offense == f.byOffense || !a.upright || !jumped && (f.number + i) % 4 != 0) return@forEachIndexed
        a.celebrating = true
        if (jumped && i % 2 == 0) {
            // Victory laps.
            a.wantX = kotlin.math.cos(overTime * 5f + i) * 5f
            a.wantY = sin(overTime * 5f + i) * 5f
        } else {
            a.wantX = 0f
            a.wantY = 0f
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
