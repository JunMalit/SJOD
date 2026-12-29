package io.github.pixelgridiron.engine

/**
 * The ball carrier's moves off the joystick. Each one beats at most one tackler,
 * works best in a certain spot, and leaves him on a cooldown.
 */
enum class Move(val seconds: Float, val shout: String) {
    /** Good against anyone; costs a little speed. */
    SPIN(0.35f, "SPIN MOVE!"),
    /** Strength against strength, but a diver gets his legs. */
    TRUCK(0.45f, "TRUCKED!"),
    /** Clears a diving tackler. Kills his momentum. */
    HURDLE(0.5f, "HURDLED!"),
    /** A man in front or beside him, strength against strength. */
    STIFF_ARM(0.4f, "STIFF ARM!"),
}

/** [side] is -1 (up screen) or 1 (down screen) and only matters for the spin. */
fun PlaySim.skillMove(move: Move, side: Float = 1f) {
    if (!userCarrying() || moveCooldown > 0f) return
    val c = carrier ?: return
    c.move = move
    c.moveTime = move.seconds
    moveSpent = false
    moveSide = side
    moveCooldown = if (c.inZone(Zone.HIGHLIGHT) || c.inZone(Zone.JUGGERNAUT) || c.inZone(Zone.HOUDINI)) 0.7f else 1.3f
    when (move) {
        Move.SPIN -> { c.vy = side * 6f; c.vx *= 0.85f }
        Move.TRUCK -> c.vx = maxOf(c.vx, c.speed * 1.02f)
        Move.HURDLE -> {
            c.vx *= if (c.has(Ability.HURDLER)) 0.9f else 0.6f
            c.vy *= 0.5f
        }
        Move.STIFF_ARM -> {}
    }
}

/** What the carrier's move does to his odds of getting past [d]. */
internal fun PlaySim.moveOdds(c: Actor, d: Actor, base: Float): Float {
    val move = c.move ?: return base
    if (moveSpent) return base
    val diving = d.act == Act.DIVE
    val muscle = Player.unit(c.player.str) - Player.unit(d.player.tak)
    var odds = base + when (move) {
        Move.SPIN -> 0.28f + (c.agility - 0.5f) * 0.3f + if (c.has(Ability.ANKLE_BREAKER)) 0.2f else 0f
        Move.TRUCK -> (if (diving) -0.12f else 0.23f + muscle * 0.5f) +
            if (c.has(Ability.BATTERING_RAM)) 0.22f else 0f
        Move.HURDLE -> if (diving) (if (c.has(Ability.HURDLER)) 0.65f else 0.52f) else -0.07f
        // Nothing to push off when the man is behind him.
        Move.STIFF_ARM -> if (d.x < c.x - 0.4f) 0f else 0.26f + muscle * 0.45f +
            if (c.has(Ability.IRON_ARM)) 0.22f else 0f
    }
    if (c.has(Ability.ESCAPE_ARTIST)) odds += 0.12f
    val zoneMove = c.inZone(Zone.HIGHLIGHT) || c.inZone(Zone.HOUDINI) ||
        c.inZone(Zone.JUGGERNAUT) && (move == Move.TRUCK || move == Move.STIFF_ARM)
    return if (zoneMove) 0.85f else odds.coerceAtMost(0.9f)
}

/** Pitch it to a teammate the user picked. He has to be behind the ball, and ready for it. */
fun PlaySim.lateralTo(to: Actor) {
    if (!userCarrying() || lateralTime > 0f) return
    val c = carrier ?: return
    if (!to.offense || to === c) return
    if (to.x > c.x - 0.3f) {
        call("NOT BEHIND YOU")
        return
    }
    val dist = c.distanceTo(to)
    if (dist > 20f) {
        call("TOO FAR")
        return
    }
    val pressure = actors.any { !it.offense && it.upright && (it.distanceTo(c) < 1.6f || it.distanceTo(to) < 1.8f) }
    var risk = 0.04f + dist * 0.007f + (if (pressure) 0.1f else 0f) - (to.hands - 0.5f) * 0.08f
    // Busy blocking, flat on the ground or still stumbling.
    if (to.foe != null || !to.free) risk += 0.4f
    // Running away with his eyes downfield, he isn't expecting it.
    if (to.vx > 4f && dist > 5f) risk += 0.12f
    if (to.role == Role.OL) risk += 0.25f
    if (c.has(Ability.PITCH_PERFECT)) risk *= 0.35f
    lateralFrom = c.x to c.y
    c.move = null
    c.stun = 0.5f
    c.release()
    val ready = to.upright
    giveBall(to)
    facts.lateraled = true
    abandonLane()
    steer = null
    if (!ready || rng.nextFloat() < risk.coerceIn(0.02f, 0.85f)) {
        popLoose(to, -3f, 0f)
        finish(PlayEnd.FUMBLE, to.x, "FUMBLE!")
    } else {
        lateralTime = PlaySim.LATERAL_SECONDS
        call("LATERAL!")
    }
}
