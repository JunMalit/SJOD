package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** Field width in yards (y axis). x runs from 0 (own goal) to 100 (opponent goal). */
const val FIELD_WIDTH = 53.3f

enum class Role { QB, RB, WR, TE, OL, DL, LB, CB, S }

class Actor(val role: Role, val offense: Boolean, var x: Float, var y: Float, val speed: Float) {
    var vx = 0f
    var vy = 0f
    var down = false
    var stun = 0f
    /** Route waypoints for receivers, in field coordinates. */
    var route: List<Pair<Float, Float>> = emptyList()
    var routeIndex = 0
    var mark: Actor? = null
    /** Seconds a pass rusher stays blocked. */
    var shedIn = 0f
    var throwPose = 0f

    fun moveToward(tx: Float, ty: Float, dt: Float, pace: Float = 1f) {
        val dx = tx - x
        val dy = ty - y
        val d = hypot(dx, dy)
        if (d < 0.15f) { vx = 0f; vy = 0f; return }
        val step = min(d, speed * pace * dt)
        vx = dx / d * speed * pace
        vy = dy / d * speed * pace
        x += dx / d * step
        y += dy / d * step
    }

    fun distanceTo(o: Actor) = hypot(x - o.x, y - o.y)
}

class Ball(var x: Float, var y: Float) {
    var height = 1f
    var inAir = false
    var fromX = 0f
    var fromY = 0f
    var toX = 0f
    var toY = 0f
    var time = 0f
    var duration = 1f
    var peak = 3f
}

enum class Phase { PRE_SNAP, DROPBACK, PASS, CARRY, OVER }

/** One live play on the field, stepped at a fixed rate by the UI. */
class PlaySim(
    private val los: Float,
    private val firstDownAt: Float,
    private val skill: Float,
    private val rng: Random = Random.Default,
) {
    val actors = mutableListOf<Actor>()
    var phase = Phase.PRE_SNAP
        private set
    lateinit var qb: Actor
        private set
    lateinit var runningBack: Actor
        private set
    val receivers = mutableListOf<Actor>()
    var carrier: Actor? = null
        private set
    val ball = Ball(los, FIELD_WIDTH / 2)
    var result: PlayResult? = null
        private set
    var message = ""
        private set
    var elapsed = 0f
        private set

    private var dive = -1f
    private var jukeTime = 0f
    private var jukeDir = 0f
    private var immune = 0f
    private var moveCooldown = 0f

    init { lineUp() }

    private fun add(role: Role, offense: Boolean, x: Float, y: Float, speed: Float): Actor {
        val pace = if (offense) speed else speed * (0.9f + skill * 0.1f)
        val a = Actor(role, offense, x.coerceIn(-9f, 109f), y, pace)
        actors.add(a)
        return a
    }

    private fun lineUp() {
        actors.clear()
        receivers.clear()
        val mid = FIELD_WIDTH / 2
        qb = add(Role.QB, true, los - 5f, mid, 6.4f)
        runningBack = add(Role.RB, true, los - 6f, mid + 4f, 7.6f)
        val wr1 = add(Role.WR, true, los - 0.6f, 7f, 8.0f)
        val wr2 = add(Role.WR, true, los - 0.6f, FIELD_WIDTH - 7f, 8.0f)
        val te = add(Role.TE, true, los - 1f, mid + 10f, 6.8f)
        val line = listOf(-6f, -2f, 2f, 6f).map { add(Role.OL, true, los - 0.8f, mid + it, 5f) }
        receivers.addAll(listOf(wr1, wr2, te, runningBack))

        line.forEach { blocker ->
            val rusher = add(Role.DL, false, los + 0.8f, blocker.y, 5.8f)
            rusher.mark = blocker
            rusher.shedIn = (2.0f + rng.nextFloat() * 3.0f) / skill
        }
        add(Role.LB, false, los + 5f, mid + 6f, 6.6f).mark = runningBack
        add(Role.LB, false, los + 6f, mid - 5f, 6.6f)
        add(Role.CB, false, los + 4f, wr1.y + 0.5f, 7.6f).mark = wr1
        add(Role.CB, false, los + 4f, wr2.y - 0.5f, 7.6f).mark = wr2
        add(Role.S, false, los + 13f, mid + 5f, 7.2f).mark = te
        newRoutes()
    }

    /** Picks fresh routes for every receiver. Also used by the audible button. */
    fun newRoutes() {
        if (phase != Phase.PRE_SNAP) return
        for (r in receivers) {
            val inward = if (r.y < FIELD_WIDTH / 2) 1f else -1f
            val x = r.x
            val y = r.y
            val routes: List<List<Pair<Float, Float>>> = if (r.role == Role.RB) listOf(
                listOf(x + 3f to y + 9f, x + 14f to y + 12f),
                listOf(x + 8f to y - 12f, x + 16f to y - 14f),
                listOf(x + 7f to y + 2f),
            ) else listOf(
                listOf(x + 45f to y),                                  // go
                listOf(x + 11f to y, x + 9f to y + inward * 2f),       // curl
                listOf(x + 7f to y, x + 24f to y + inward * 17f),      // post
                listOf(x + 9f to y, x + 10f to y + inward * 20f),      // in
                listOf(x + 3f to y, x + 20f to y + inward * 15f),      // slant
                listOf(x + 12f to y, x + 25f to y - inward * 5f),      // corner
            )
            r.route = routes[rng.nextInt(routes.size)].map { (px, py) ->
                px.coerceAtMost(108f) to py.coerceIn(2f, FIELD_WIDTH - 2f)
            }
            r.routeIndex = 0
        }
    }

    fun snap() {
        if (phase == Phase.PRE_SNAP) phase = Phase.DROPBACK
    }

    /** Aim target for a drag of (dx, dy) yards pulled back from the passer. */
    fun aimTarget(dx: Float, dy: Float): Pair<Float, Float> {
        var tx = -dx * 2.4f
        var ty = -dy * 2.4f
        val d = hypot(tx, ty)
        if (d > MAX_THROW) { tx *= MAX_THROW / d; ty *= MAX_THROW / d }
        return (qb.x + tx) to (qb.y + ty)
    }

    fun flightPeak(dist: Float) = 1.5f + dist * 0.14f

    fun throwBall(tx: Float, ty: Float) {
        if (phase != Phase.DROPBACK || qb.x > los + 0.2f) return
        val dist = hypot(tx - qb.x, ty - qb.y)
        if (dist < 3f) return
        ball.inAir = true
        ball.fromX = qb.x; ball.fromY = qb.y
        // Longer throws are a little less accurate.
        val wobble = dist * 0.025f
        ball.toX = tx + (rng.nextFloat() - 0.5f) * wobble * 2
        ball.toY = ty + (rng.nextFloat() - 0.5f) * wobble * 2
        ball.time = 0f
        ball.duration = 0.35f + dist / 27f
        ball.peak = flightPeak(dist)
        qb.throwPose = 0.4f
        phase = Phase.PASS
    }

    fun handOff() {
        if (phase != Phase.DROPBACK || qb.distanceTo(runningBack) > 9f || elapsed > 1.6f) return
        runningBack.x = qb.x + 0.5f
        runningBack.y = qb.y
        giveBall(runningBack)
    }

    /** The quarterback tucks the ball and runs. */
    fun scramble() {
        if (phase == Phase.DROPBACK) giveBall(qb)
    }

    /** Ball carrier moves. dir is -1 (up screen) or 1 (down screen). */
    fun juke(dir: Float) {
        if (phase != Phase.CARRY || moveCooldown > 0f) return
        jukeDir = dir
        jukeTime = 0.28f
        immune = 0.25f
        moveCooldown = 0.6f
    }

    fun dive() {
        if (phase != Phase.CARRY || dive >= 0f) return
        dive = 0.25f
    }

    fun stiffArm() {
        if (phase != Phase.CARRY || moveCooldown > 0f) return
        immune = 0.45f
        moveCooldown = 1.4f
    }

    private fun giveBall(a: Actor) {
        carrier = a
        phase = Phase.CARRY
    }

    fun update(dt: Float) {
        if (phase == Phase.PRE_SNAP || phase == Phase.OVER) return
        elapsed += dt
        if (immune > 0f) immune -= dt
        if (moveCooldown > 0f) moveCooldown -= dt
        for (a in actors) {
            if (a.stun > 0f) a.stun -= dt
            if (a.throwPose > 0f) a.throwPose -= dt
        }
        moveReceivers(dt)
        moveBlockers(dt)
        moveDefense(dt)
        for (a in actors) a.y = a.y.coerceIn(-1f, FIELD_WIDTH + 1f)
        moveBall(dt)
        if (phase == Phase.CARRY) moveCarrier(dt)
        checkTackles()
    }

    private fun moveReceivers(dt: Float) {
        for (r in receivers) {
            if (r === carrier || r.down) continue
            val c = carrier
            if (phase == Phase.CARRY && c != null) { block(r, dt); continue }
            if (phase == Phase.PASS && hypot(r.x - ball.toX, r.y - ball.toY) < 8f) {
                r.moveToward(ball.toX, ball.toY, dt)
                continue
            }
            val point = r.route.getOrNull(r.routeIndex)
            if (point == null) { r.vx = 0f; r.vy = 0f; continue }
            r.moveToward(point.first, point.second, dt)
            if (hypot(r.x - point.first, r.y - point.second) < 0.4f) r.routeIndex++
        }
    }

    private fun block(blocker: Actor, dt: Float) {
        val threat = actors.filter { !it.offense && !it.down && it.stun <= 0f }
            .minByOrNull { it.distanceTo(blocker) } ?: return
        blocker.moveToward(threat.x - 0.6f, threat.y, dt, 0.85f)
        if (blocker.distanceTo(threat) < 1.1f && rng.nextFloat() < dt * 3f) threat.stun = 0.45f
    }

    private fun moveBlockers(dt: Float) {
        for (a in actors) {
            if (a.role == Role.QB && a !== carrier) {
                if (phase == Phase.DROPBACK) a.moveToward(los - 7f, a.y, dt, 0.5f) else { a.vx = 0f; a.vy = 0f }
            }
            if (a.role != Role.OL) continue
            if (phase == Phase.CARRY) { block(a, dt); continue }
            val rusher = actors.firstOrNull { it.mark === a } ?: continue
            if (rusher.shedIn > 0f) a.moveToward(rusher.x - 0.9f, rusher.y, dt, 0.6f) else { a.vx = 0f; a.vy = 0f }
        }
    }

    private fun moveDefense(dt: Float) {
        val c = carrier
        for (d in actors) {
            if (d.offense || d.down) continue
            if (d.stun > 0f) { d.vx = 0f; d.vy = 0f; continue }
            if (d.role == Role.DL) {
                if (d.shedIn > 0f) {
                    d.shedIn -= dt
                    // Blocked: push the lineman back slowly.
                    d.moveToward(qb.x, qb.y, dt, 0.07f)
                    continue
                }
                val t = c ?: qb
                d.moveToward(t.x, t.y, dt)
                continue
            }
            val crossedLine = c != null && (c.x > los || c !== qb)
            if (c != null && crossedLine) {
                // Lead the runner a little.
                val lead = min(0.5f, d.distanceTo(c) / 16f)
                d.moveToward(c.x + c.vx * lead, c.y + c.vy * lead, dt)
            } else if (phase == Phase.PASS && hypot(d.x - ball.toX, d.y - ball.toY) < 13f) {
                if (ball.time > 0.3f / skill) d.moveToward(ball.toX, ball.toY, dt)
            } else {
                val m = d.mark
                if (m != null) {
                    val cushion = if (d.role == Role.S) 9f else 2.2f
                    d.moveToward(m.x + cushion, m.y, dt, if (elapsed < 0.4f) 0.3f else 0.92f)
                } else {
                    d.moveToward(los + 8f, qb.y - 4f, dt, 0.4f)
                }
            }
        }
    }

    private fun moveBall(dt: Float) {
        if (!ball.inAir) {
            val holder = carrier ?: qb
            ball.x = holder.x; ball.y = holder.y; ball.height = 1f
            return
        }
        ball.time += dt
        val p = (ball.time / ball.duration).coerceAtMost(1f)
        ball.x = ball.fromX + (ball.toX - ball.fromX) * p
        ball.y = ball.fromY + (ball.toY - ball.fromY) * p
        ball.height = 1f + ball.peak * 4f * p * (1f - p)

        if (p > 0.08f && p < 0.85f && ball.height < 2.6f) {
            val batter = actors.firstOrNull {
                !it.offense && it.stun <= 0f && hypot(it.x - ball.x, it.y - ball.y) < 0.8f
            }
            if (batter != null && rng.nextFloat() < 0.4f * skill) { incomplete("BATTED DOWN"); return }
            if (batter != null) batter.stun = 0.3f
        }
        if (p >= 1f) arrive()
    }

    private fun arrive() {
        ball.inAir = false
        val catcher = receivers.minByOrNull { hypot(it.x - ball.toX, it.y - ball.toY) }
            ?.takeIf { hypot(it.x - ball.toX, it.y - ball.toY) < 2.2f }
        val defender = actors.filter { !it.offense && it.stun <= 0f }
            .minByOrNull { hypot(it.x - ball.toX, it.y - ball.toY) }
            ?.takeIf { hypot(it.x - ball.toX, it.y - ball.toY) < 1.6f }
        val out = ball.toY < 0f || ball.toY > FIELD_WIDTH || ball.toX > 110f
        val roll = rng.nextFloat()
        when {
            out -> incomplete("OUT OF BOUNDS")
            catcher != null && defender == null ->
                if (roll < 0.94f) catchBall(catcher) else incomplete("DROPPED")
            catcher != null && defender != null -> when {
                roll < 0.55f / skill -> catchBall(catcher)
                roll > 1f - 0.14f * skill -> intercept()
                else -> incomplete("BROKEN UP")
            }
            defender != null -> if (roll < 0.4f * skill) intercept() else incomplete("INCOMPLETE")
            else -> incomplete("INCOMPLETE")
        }
    }

    private fun catchBall(a: Actor) {
        giveBall(a)
        immune = 0.15f
        if (a.x >= 100f) finish(PlayEnd.TOUCHDOWN, 100f, "TOUCHDOWN!")
    }

    private fun incomplete(text: String) {
        ball.inAir = false
        ball.height = 0f
        finish(PlayEnd.INCOMPLETE, los, text)
    }

    private fun intercept() = finish(PlayEnd.INTERCEPTION, ball.toX, "INTERCEPTED!")

    private fun moveCarrier(dt: Float) {
        val c = carrier ?: return
        var forward = c.speed
        var sideways = 0f
        if (jukeTime > 0f) {
            jukeTime -= dt
            sideways = jukeDir * 12f
            forward *= 0.6f
        }
        if (dive >= 0f) {
            dive -= dt
            forward = c.speed * 1.7f
        }
        c.vx = forward
        c.vy = sideways
        c.x += forward * dt
        c.y += sideways * dt
        ball.x = c.x; ball.y = c.y
        when {
            c.x >= 100f -> finish(PlayEnd.TOUCHDOWN, 100f, "TOUCHDOWN!")
            c.y < 0f || c.y > FIELD_WIDTH -> downAt(c, PlayEnd.OUT_OF_BOUNDS, "OUT OF BOUNDS")
            dive < 0f && dive > -0.5f -> { c.down = true; downAt(c, PlayEnd.TACKLED, "DIVE") }
        }
    }

    private fun checkTackles() {
        if (phase != Phase.DROPBACK && phase != Phase.CARRY) return
        val target = carrier ?: qb
        for (d in actors) {
            if (d.offense || d.down || d.stun > 0f || (d.role == Role.DL && d.shedIn > 0f)) continue
            if (d.distanceTo(target) > 1.0f) continue
            if (phase == Phase.CARRY && immune > 0f) { d.stun = 1.1f; continue }
            if (phase == Phase.CARRY && rng.nextFloat() < 0.14f / skill) {
                d.stun = 1.1f
                immune = 0.2f
                continue
            }
            target.down = true
            d.down = true
            if (rng.nextFloat() < 0.012f) finish(PlayEnd.FUMBLE, target.x, "FUMBLE!")
            else downAt(target, PlayEnd.TACKLED, "TACKLED")
            return
        }
    }

    private fun downAt(a: Actor, end: PlayEnd, text: String) {
        val spot = a.x
        val yards = Math.round(spot - los)
        when {
            spot <= 0f -> finish(PlayEnd.SAFETY, 0f, "SAFETY!")
            a === qb && spot < los && end == PlayEnd.TACKLED -> finish(PlayEnd.SACK, spot, "SACKED $yards")
            spot >= firstDownAt && firstDownAt < 100f -> finish(end, spot, "FIRST DOWN!")
            else -> finish(end, spot, "$text  $yards YDS")
        }
    }

    private fun finish(end: PlayEnd, spot: Float, text: String) {
        if (result != null) return
        phase = Phase.OVER
        message = text
        result = PlayResult(end, spot, elapsed)
    }

    /** True once the passer may no longer throw. */
    fun pastLine() = qb.x > los + 0.2f || abs(qb.y - FIELD_WIDTH / 2) > 40f

    companion object {
        const val MAX_THROW = 55f
    }
}
