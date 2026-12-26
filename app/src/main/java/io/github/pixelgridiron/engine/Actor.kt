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
class Actor(val role: Role, val offense: Boolean, var x: Float, var y: Float, val speed: Float) {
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

    // personality
    var power = 1f
    var reaction = 0.25f
    var aggression = 1f

    // assignments
    var route: List<Pair<Float, Float>> = emptyList()
    var routeIndex = 0
    /** A route that ends by sitting down in space instead of running on. */
    var checkdown = false
    var mark: Actor? = null
    var zone: Pair<Float, Float>? = null
    var deepZone = false
    var blitz = false
    /** Smoothed view of the marked man's velocity: defenders react late to cuts. */
    var seenVx = 0f
    var seenVy = 0f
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

    fun step(dt: Float, accel: Float = 24f) {
        if (stun > 0f) stun -= dt
        if (throwPose > 0f) throwPose -= dt
        if (noBlock > 0f) noBlock -= dt
        if (ballCool > 0f) ballCool -= dt
        if (act == Act.UP) {
            val slow = if (stun > 0f) 0.35f else 1f
            val dx = wantX * slow - vx
            val dy = wantY * slow - vy
            val d = hypot(dx, dy)
            val k = if (d > accel * dt) accel * dt / d else 1f
            vx += dx * k
            vy += dy * k
        } else {
            // Diving and fallen players slide on their momentum.
            val drag = if (act == Act.DIVE) 1.2f else 6f
            val k = (1f - drag * dt).coerceAtLeast(0f)
            vx *= k
            vy *= k
            actTime -= dt
            if (actTime <= 0f) {
                if (act == Act.DIVE) { act = Act.DOWN; actTime = 0.6f }
                else { act = Act.UP; pancaked = false; stun = 0.15f }
            }
        }
        x = (x + vx * dt).coerceIn(-9f, 109f)
        y = (y + vy * dt).coerceIn(-2f, FIELD_WIDTH + 2f)
        stride += hypot(vx, vy) * dt
        if (act == Act.UP && abs(vx) > 1.2f) face = if (vx > 0) 1 else -1
    }
}
