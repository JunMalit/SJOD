package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

/** The ball. While [inAir] it is a free object that flies, bounces and rolls. */
class Ball(var x: Float, var y: Float) {
    var height = 1f
    /** Not in anyone's hands. */
    var inAir = false
    /** A forward pass that can still be caught: it dies when it touches the ground. */
    var live = false
    /** Touched since it left the passer's hand. */
    var tipped = false
    var vx = 0f
    var vy = 0f
    var vz = 0f
    var gravity = 22f
    /** Seconds since it was thrown or last touched. */
    var age = 0f
    /** Full turns, for the tumbling animation. */
    var spin = 0f

    fun hold(a: Actor) {
        inAir = false
        live = false
        x = a.x
        y = a.y
        height = if (a.upright) 1.2f else 0.3f
    }

    fun launch(tx: Float, ty: Float, time: Float, peak: Float) {
        inAir = true; live = true; tipped = false; age = 0f
        height = 2f
        vx = (tx - x) / time
        vy = (ty - y) / time
        gravity = 8f * peak / (time * time)
        vz = (CATCH_HEIGHT - height) / time + gravity * time / 2f
    }

    /** Bounces off a pair of hands or a body: slower, upward and unpredictable. */
    /** A [swat] sends it down rather than up, leaving little time to get under it. */
    fun deflect(rng: Random, swat: Boolean = false) {
        val keep = rng.nextFloat() * 0.35f - 0.08f
        vx = vx * keep + rng.nextFloat() * 6f - 3f
        vy = vy * keep + rng.nextFloat() * 6f - 3f
        vz = if (swat) rng.nextFloat() * 2f - 1f else 4f + rng.nextFloat() * 4f
        gravity = 20f
        height = max(height, 1f)
        tipped = true
        age = 0f
    }

    /** Where the ball will next be at catching height, and in how many seconds. */
    fun landing(): Triple<Float, Float, Float> {
        val disc = vz * vz + 2f * gravity * (height - CATCH_HEIGHT)
        val t = if (disc <= 0f) 0f else (vz + sqrt(disc)) / gravity
        return Triple(x + vx * t, y + vy * t, t)
    }

    /** Returns true on the tick it hits the ground. */
    fun fly(dt: Float, rng: Random): Boolean {
        age += dt
        vz -= gravity * dt
        x += vx * dt
        y += vy * dt
        height += vz * dt
        if (abs(vx) + abs(vy) + abs(vz) > 1f) spin += dt * if (tipped) 7f else 3f
        if (height > 0f) return false
        height = 0f
        val impact = -vz
        gravity = max(gravity, 22f)
        // A football takes odd hops.
        vz = if (impact > 2f) impact * (0.35f + rng.nextFloat() * 0.3f) else 0f
        vx = vx * 0.55f + (rng.nextFloat() - 0.5f) * impact * 0.5f
        vy = vy * 0.55f + (rng.nextFloat() - 0.5f) * impact * 0.5f
        if (vz == 0f) { vx *= 0.8f; vy *= 0.8f }
        return impact > 1f
    }

    companion object {
        const val CATCH_HEIGHT = 1.2f
    }
}
