package io.github.pixelgridiron.engine

/*
 * Ice and fire. Repeated failures ice a man, repeated big plays set him on fire.
 * Season mode (not built yet) should carry these streaks between games for players
 * who play very well or very poorly.
 */
internal fun PlaySim.resolveMood(end: PlayEnd, spot: Float) {
    if (end == PlayEnd.DEAD) return
    val f = facts
    val gain = (spot - los) / YARD
    val caught = f.catcher != null && end != PlayEnd.INTERCEPTION && end != PlayEnd.INCOMPLETE
    val ballMan = carrier ?: qb
    val loss = end == PlayEnd.SACK || end == PlayEnd.TACKLED && gain < -0.5f
    for (a in actors) {
        if (a.packaged) continue
        var good = a in f.pancakers || a in f.moveWins || a === f.breaker || a === f.interceptor ||
            a === f.tackler && loss
        var bad = a in f.pancaked || a in f.floored || a in f.shaken || a === f.loser || a === f.dropper
        if (a.offense && a === ballMan) {
            if (loss || end == PlayEnd.FUMBLE) bad = true
            else if (!f.thrown && gain >= 15f) good = true
        }
        // Deep balls and big runs after the catch.
        if (caught && a === f.catcher && (gain >= 20f || (spot - f.catchX) / YARD >= 12f)) good = true
        if (a === qb && f.thrown) {
            if (end == PlayEnd.INTERCEPTION) bad = true
            else if (!caught) rosters.cleanThrows = 0
            else if (++rosters.cleanThrows >= 4) { good = true; rosters.cleanThrows = 0 }
        }
        if (good == bad) continue
        rosters.judge(a.slot, good)
        a.spark = if (good) 1 else -1
        a.sparkTime = 1.5f
    }
}
