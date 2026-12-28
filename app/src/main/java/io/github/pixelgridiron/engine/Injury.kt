package io.github.pixelgridiron.engine

/*
 * When and how players get hurt. Injuries happen on real contact during the play,
 * so you see who went down and why.
 */

/** [chance] is the base risk of this particular bump. At most one man is hurt per play. */
internal fun PlaySim.hurt(a: Actor, chance: Float) {
    if (injury != null || injuryRisk <= 0f || a.packaged || !rosters.canInjure(a.slot)) return
    val fragile = if (rosters.health(a.slot) == Health.LIMITED) 2f else 1f
    if (rng.nextFloat() >= chance * injuryRisk * fragile) return
    injury = rosters.injure(a.slot, rng)
    a.knockDown(1f)
    a.hurt = true
    call("PLAYER DOWN!")
}

/** Once in a while somebody pulls up lame with nobody near him. */
internal fun PlaySim.nonContactInjury() {
    if (softTissueChecked || elapsed < 1.3f) return
    softTissueChecked = true
    val running = actors.filter { it !== qb && it.upright && it.vx * it.vx + it.vy * it.vy > 25f }
    if (running.isNotEmpty()) hurt(running[rng.nextInt(running.size)], 0.006f)
}
