package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

enum class Role { QB, RB, WR, TE, OL, DL, LB, CB, S }

/** What a player's body is doing. */
enum class Act { UP, DIVE, DOWN }

/**
 * One of the 22 players. Brains only say where they *want* to go ([wantX], [wantY]);
 * [step] turns that into motion with limited acceleration, so everyone carries momentum.
 */
class Actor(var role: Role, val offense: Boolean, var x: Float, var y: Float, speed: Float) {
    var speed = speed
        private set
    fun speedBoost(factor: Float) { speed *= factor }
    internal fun setPace(value: Float) { speed = value }
    /** A package player off the bench: no tracker, can't be the man who gets hurt. */
    var packaged = false
    /** How wide a slice of the deep field this man answers for. */
    var deepWidth = 30f
    var vx = 0f
    var vy = 0f
    var wantX = 0f
    var wantY = 0f
    var act = Act.UP
        private set
    /** Seconds left in a dive or on the ground. */
    var actTime = 0f
    var pancaked = false
        private set
    /** Stumbling: can't block, tackle or catch. */
    var stun = 0f
    var throwPose = 0f
    /** 1 faces downfield (+x), -1 faces back. */
    var face = if (offense) 1 else -1
    /** Distance run, drives the leg animation. */
    var stride = 0f
    var celebrating = false
    /** Injured: he stays down. */
    var hurt = false
    /** 0..1, how long he can run flat out before fading. */
    var endurance = 0.5f
    /** Seconds of hard running not yet recovered from. */
    private var wind = 0f
    private var slowDepth = 0f
    private var slowLeft = 0f
    private var slowFor = 1f
    /** Knocks him off his stride: [depth] of his speed and burst is lost, returning over [seconds]. */
    fun slow(depth: Float, seconds: Float) {
        slowDepth = depth; slowFor = seconds; slowLeft = seconds
    }
    /** Share of top speed left in the tank. */
    val gas: Float get() {
        val over = wind - (1.2f + endurance * 4f)
        return if (over <= 0f) 1f else 1f - min(over * 0.05f, 0.24f - 0.15f * endurance)
    }
    /** 1 on fire, -1 iced. */
    var mood = 0
    /** Flames (1) or snow (-1) puffing off him for [sparkTime] more seconds. */
    var spark = 0
    var sparkTime = 0f
    /** Seconds left in a leap for the ball. */
    var leap = 0f
    /** Who he is; set when he lines up. */
    var slot = 0
    lateinit var player: Player
    /** The skill move under way, and the seconds left in it. */
    var move: Move? = null
    var moveTime = 0f
    /** Playing in The Zone this snap. */
    var zoned = false

    fun has(a: Ability) = player.ability == a
    fun inZone(z: Zone) = zoned && player.zone == z

    // personality
    var power = 1f
    var reaction = 0.25f
    var aggression = 1f

    // ratings, 0..1
    var hands = 0.5f
    var awareness = 0.5f
    var agility = 0.5f
    /** Release for receivers, press for defensive backs. */
    var release = 0.5f
    var accel = 24f

    // assignments
    var route: List<Pair<Float, Float>> = emptyList()
    var routeIndex = 0
    /** Turns into a blocker once the route is run. */
    var blocksAfterRoute = false
    /** Where a lineman releases to on a screen, and when. */
    var slip: Pair<Float, Float>? = null
    var slipAfter = 0f
    var slipped = false
    /** Seconds left walling a defender off from the hole, and to which side. */
    var seal = 0f
    var sealSide = 1f
    /** A route that ends by sitting down in space instead of running on. */
    var checkdown = false
    var mark: Actor? = null
    var zone: Pair<Float, Float>? = null
    var deepZone = false
    var blitz = false
    /** Route runners and coverage men can't stop or cut on a dime. */
    val heavyFeet get() = role == Role.WR || role == Role.TE || role == Role.CB || role == Role.S || role == Role.LB
    /** Had his back to the passer at the throw. */
    var blind = false
    /** The one jam / release battle of this play has happened. */
    var fought = false
    /** Running down or blocking for a ball carrier: square up freely. */
    var chasing = false
    /** Recent positions and velocities, one entry per step, so others can see him late. */
    private val trail = FloatArray(TRAIL * 4)
    private var steps = 0

    /** x, y, vx, vy as they were [seconds] ago (assumes 60 steps a second). */
    fun past(seconds: Float): FloatArray {
        if (steps == 0) return floatArrayOf(x, y, vx, vy)
        val back = (seconds * 60f / PlaySim.PACE).toInt().coerceIn(0, min(steps, TRAIL) - 1)
        val i = (steps - 1 - back) % TRAIL * 4
        return floatArrayOf(trail[i], trail[i + 1], trail[i + 2], trail[i + 3])
    }
    /** Point an open receiver is working toward after his route. */
    var openSpot: Pair<Float, Float>? = null
    var thinkIn = 0f

    // blocking
    var foe: Actor? = null
    var blockTarget: Actor? = null
    var leverage = 0f
    var rollIn = 0f
    var noBlock = 0f
    /** Time before this player can touch a free ball again. */
    var ballCool = 0f

    val upright get() = act == Act.UP
    val free get() = act == Act.UP && stun <= 0f

    fun distanceTo(o: Actor) = hypot(x - o.x, y - o.y)
    fun distanceTo(px: Float, py: Float) = hypot(x - px, y - py)

    /** Ask to run toward a point, slowing down on arrival when [ease] is set. */
    fun runTo(tx: Float, ty: Float, pace: Float = 1f, ease: Boolean = true) {
        val dx = tx - x
        val dy = ty - y
        val d = hypot(dx, dy)
        if (d < 0.15f) { wantX = 0f; wantY = 0f; return }
        val v = if (ease) min(speed * pace, d * 4f) else speed * pace
        wantX = dx / d * v
        wantY = dy / d * v
    }

    fun diveAt(tx: Float, ty: Float, boost: Float = 1.45f) {
        if (!free) return
        val d = hypot(tx - x, ty - y).coerceAtLeast(0.1f)
        vx = (tx - x) / d * speed * boost
        vy = (ty - y) / d * speed * boost
        if (abs(vx) > 0.5f) face = if (vx > 0) 1 else -1
        act = Act.DIVE
        actTime = 0.4f
        release()
    }

    fun knockDown(seconds: Float, pancake: Boolean = false) {
        act = Act.DOWN
        actTime = seconds
        pancaked = pancake
        release()
    }

    /** Ends a block from either side. */
    fun release() {
        foe?.let { it.foe = null }
        foe = null
    }

    fun step(dt: Float, accel: Float = this.accel) {
        if (moveTime > 0f) {
            moveTime -= dt
            if (moveTime <= 0f || act != Act.UP) move = null
        }
        if (sparkTime > 0f) sparkTime -= dt
        if (leap > 0f) leap -= dt
        if (stun > 0f) stun -= dt
        if (throwPose > 0f) throwPose -= dt
        if (noBlock > 0f) noBlock -= dt
        if (ballCool > 0f) ballCool -= dt
        if (slowLeft > 0f) slowLeft -= dt
        val legs = if (slowLeft > 0f) 1f - slowDepth * (slowLeft / slowFor) else 1f
        wind = if (hypot(vx, vy) > speed * 0.6f) wind + dt * (if (has(Ability.MOTOR)) 0.5f else 1f)
            else (wind - dt * 1.5f).coerceAtLeast(0f)
        val burst = accel * legs
        if (act == Act.UP) {
            val slow = (if (stun > 0f) 0.35f else 1f) * legs * gas
            val dx = wantX * slow - vx
            val dy = wantY * slow - vy
            val v = hypot(vx, vy)
            if (heavyFeet && !chasing && v > 3f) {
                // Split the change into speed (along) and direction (across), each with its own limit.
                val ux = vx / v
                val uy = vy / v
                val grip = 15f + agility * 10f
                val along = (dx * ux + dy * uy).coerceIn(-grip * dt, burst * dt)
                // The faster he runs, the wider the turn.
                val turn = grip * dt * (1f - (v - 5f).coerceIn(0f, 4f) * 0.07f)
                val across = (dy * ux - dx * uy).coerceIn(-turn, turn)
                vx += ux * along - uy * across
                vy += uy * along + ux * across
            } else {
                val d = hypot(dx, dy)
                val k = if (d > burst * dt) burst * dt / d else 1f
                vx += dx * k
                vy += dy * k
            }
        } else {
            // Diving and fallen players slide on their momentum.
            val drag = if (act == Act.DIVE) 1.2f else 6f
            val k = (1f - drag * dt).coerceAtLeast(0f)
            vx *= k
            vy *= k
            if (!hurt) actTime -= dt
            if (actTime <= 0f) {
                if (act == Act.DIVE) { act = Act.DOWN; actTime = 0.6f }
                else { act = Act.UP; pancaked = false; stun = 0.15f }
            }
        }
        x = (x + vx * dt).coerceIn(-9f, GOAL + 9f)
        y = (y + vy * dt).coerceIn(-2f, FIELD_WIDTH + 2f)
        stride += hypot(vx, vy) * dt
        val i = steps % TRAIL * 4
        trail[i] = x; trail[i + 1] = y; trail[i + 2] = vx; trail[i + 3] = vy
        steps++
        if (act == Act.UP && abs(vx) > 1.2f) face = if (vx > 0) 1 else -1
    }

    private companion object {
        const val TRAIL = 48
    }
}
