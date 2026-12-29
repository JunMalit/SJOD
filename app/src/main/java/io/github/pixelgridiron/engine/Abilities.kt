package io.github.pixelgridiron.engine

/*
 * Superstar abilities and Zone objectives. To add one, add a line here and check for it
 * where the simulation makes that decision: `actor.has(Ability.X)` or `actor.inZone(Zone.X)`.
 */

/** Always on. Every star and X factor at a skill position draws one from his position's pool. */
enum class Ability(val label: String, val blurb: String, vararg val roles: Role) {
    GUNSLINGER("GUNSLINGER", "BULLET PASSES FLY 20% FASTER", Role.QB),
    ON_THE_RUN("ON THE RUN", "PERFECT THROWS WHILE SCRAMBLING", Role.QB),
    ICE_VEINS("ICE VEINS", "NEVER RATTLED, NEVER ICED", Role.QB),
    HOT_HAND("HOT HAND", "CATCHES FIRE TWICE AS FAST", Role.RB, Role.WR, Role.TE, Role.DL, Role.CB),
    SHOWTIME("SHOWTIME", "FASTER WHEN THE STADIUM ROARS", Role.RB, Role.WR, Role.CB, Role.S),
    MOTOR("MOTOR", "TIRES HALF AS FAST", Role.RB, Role.WR, Role.DL, Role.LB),
    DEADEYE("DEADEYE", "MUCH TIGHTER BALL PLACEMENT", Role.QB),
    BULLDOZER("BULLDOZER", "+30% TO BREAK THE FIRST TACKLE", Role.RB),
    LOW_CENTER("LOW CENTER", "DIVING TACKLERS SLIDE OFF", Role.RB),
    ROUTE_TECH("ROUTE TECH", "SHARP CUTS SHAKE THE DEFENDER", Role.WR),
    SURE_HANDS("SURE HANDS", "ALMOST NEVER DROPS IT", Role.WR, Role.TE),
    SKY_HOOK("SKY HOOK", "HARDER TO SWAT OFF A JUMP BALL", Role.TE),
    EDGE_THREAT("EDGE THREAT", "SHEDS PASS BLOCKS FASTER", Role.DL),
    SWAT_KING("SWAT KING", "BATS DOWN FAR MORE PASSES", Role.DL),
    BIG_HITTER("BIG HITTER", "HARD TO BREAK HIS TACKLES", Role.LB),
    BALL_HAWK("BALL HAWK", "PICKS OFF MORE TIPS AND THROWS", Role.LB, Role.CB, Role.S),
    ACROBAT("ACROBAT", "BIGGER DIVING INTERCEPTION REACH", Role.CB, Role.S),
    LOCKDOWN("LOCKDOWN", "READS HIS RECEIVER SOONER", Role.CB, Role.S),
    // Skill move specialists.
    ANKLE_BREAKER("ANKLE BREAKER", "DEADLIER SPIN MOVE", Role.RB, Role.WR),
    BATTERING_RAM("BATTERING RAM", "DEADLIER TRUCK", Role.RB, Role.TE),
    HURDLER("HURDLER", "HURDLES WITHOUT SLOWING DOWN", Role.RB, Role.WR),
    IRON_ARM("IRON ARM", "DEADLIER STIFF ARM", Role.RB, Role.TE, Role.QB),
    ESCAPE_ARTIST("ESCAPE ARTIST", "EVERY SKILL MOVE WORKS BETTER", Role.QB),
    CANNON("CANNON ARM", "LONGER, FASTER DEEP BALLS", Role.QB),
    NO_LOOK("NO LOOK", "DEFENSE BREAKS ON HIS THROWS LATE", Role.QB),
    PITCH_PERFECT("PITCH PERFECT", "LATERALS RARELY GO WRONG", Role.QB, Role.RB, Role.WR),
    AFTERBURNER("AFTERBURNER", "EXTRA GEAR 8 YARDS DOWNFIELD", Role.RB, Role.WR),
    PILE_DRIVER("PILE DRIVER", "ALWAYS FALLS FORWARD", Role.RB, Role.TE),
    GLUE_HANDS("GLUE HANDS", "ALMOST NEVER FUMBLES", Role.RB, Role.TE, Role.WR),
    CIRCUS_CATCH("CIRCUS CATCH", "DIVING CATCHES COME EASY", Role.WR, Role.TE),
    TOE_DRAG("TOE DRAG", "KEEPS HIS FEET IN AT THE SIDELINE", Role.WR),
    HIGH_POINT("HIGH POINT", "WINS MORE JUMP BALLS", Role.WR),
    BULL_RUSH("BULL RUSH", "WALKS BLOCKERS BACKWARD", Role.DL),
    STRIP_ARTIST("STRIP ARTIST", "PUNCHES THE BALL OUT", Role.DL, Role.LB, Role.CB),
    HIT_STICK("HIT STICK", "BIG HITS JAR PASSES LOOSE", Role.LB, Role.S),
    CLOSER("CLOSER", "FASTER CHASING THE BALL CARRIER", Role.LB, Role.CB, Role.S),
    PRESS_KING("PRESS KING", "JAMS RECEIVERS AT THE LINE", Role.CB);

    companion object {
        fun pool(role: Role) = values().filter { role in it.roles }
    }
}

/** An X factor's objective and what he gets for reaching it. */
enum class Zone(
    val objective: String,
    val goal: Int,
    val buff: String,
    val buffBlurb: String,
    val knockout: String,
    vararg val roles: Role,
) {
    BAZOOKA("3 STRAIGHT 10+ YD PASSES", 3, "BAZOOKA", "+25% THROW DISTANCE", "PICKED OR SACKED", Role.QB),
    LASER("2 PASSES OF 20+ YDS", 2, "LASER", "NEAR PERFECT ACCURACY", "PICKED OR SACKED", Role.QB),
    FREIGHT_TRAIN("3 RUSHES OF 10+ YDS", 3, "FREIGHT TRAIN", "ONE MAN CAN'T BRING HIM DOWN",
        "TACKLED FOR A LOSS OR FUMBLE", Role.RB),
    DOUBLE_ME("3 CATCHES OF 10+ YDS", 3, "DOUBLE ME", "WINS 90% OF CONTESTED CATCHES", "DROPS A PASS", Role.WR),
    MISMATCH("2 CATCHES OF 10+ YDS", 2, "MISMATCH", "WINS 90% OF CONTESTED CATCHES", "DROPS A PASS", Role.TE),
    UNSTOPPABLE("2 SACKS", 2, "UNSTOPPABLE", "TEARS THROUGH BLOCKS", "GETS PANCAKED", Role.DL),
    HEAT_SEEKER("3 TACKLES", 3, "HEAT SEEKER", "FASTER, TACKLES STICK", "A RUNNER BREAKS HIS TACKLE", Role.LB),
    NO_FLY("2 PASS BREAKUPS OR PICKS", 2, "NO FLY ZONE", "OWNS EVERY JUMP BALL", "BEATEN FOR 20+ YDS", Role.CB, Role.S),
    HIGHLIGHT("3 SKILL MOVE ESCAPES", 3, "UNTOUCHABLE", "SKILL MOVES ALMOST ALWAYS WORK",
        "TACKLED FOR A LOSS OR FUMBLE", Role.RB, Role.WR),
    JUGGERNAUT("2 SKILL MOVE ESCAPES", 2, "JUGGERNAUT", "TRUCK AND STIFF ARM RARELY FAIL",
        "DROPS IT OR FUMBLES", Role.TE),
    HOUDINI("2 SKILL MOVE ESCAPES", 2, "HOUDINI", "SKILL MOVES ALMOST ALWAYS WORK", "PICKED OR SACKED", Role.QB);

    companion object {
        fun pool(role: Role) = values().filter { role in it.roles }
    }
}

/** How far along an X factor is. Lasts the whole game. */
class ZoneState {
    var progress = 0
    var active = false
}

/** Something that just happened to a tracker, for the number to flash. */
class ZoneNews(val slot: Int, val text: String, val good: Boolean)

/** What one snap contributed toward anyone's objective. */
class PlayFacts {
    var thrown = false
    var catcher: Actor? = null
    /** The defender closest to the catch. */
    var beaten: Actor? = null
    var dropper: Actor? = null
    var breaker: Actor? = null
    var interceptor: Actor? = null
    var tackler: Actor? = null
    val shaken = mutableListOf<Actor>()
    val pancaked = mutableListOf<Actor>()
    /** One entry for every tackler a skill move beat. */
    val moveWins = mutableListOf<Actor>()
    var lateraled = false
    var catchX = 0f
    /** The receiver who lost a contested ball. */
    var loser: Actor? = null
    val pancakers = mutableListOf<Actor>()
    /** Blockers put on their backs. */
    val floored = mutableListOf<Actor>()
}

/** Settles every X factor's tracker after a snap that counted. */
internal fun PlaySim.resolveZones(end: PlayEnd, spot: Float) {
    if (end == PlayEnd.DEAD) return
    val gain = (spot - los) / YARD
    val f = facts
    val picked = end == PlayEnd.INTERCEPTION
    val caught = f.catcher != null && !picked && end != PlayEnd.INCOMPLETE
    val rush = isRunPlay && !f.thrown
    for (a in actors) {
        if (a.packaged) continue
        val zone = a.player.zone ?: continue
        val state = rosters.zoneState(a.slot)
        var up = false
        var steps = 1
        fun escapes() { steps = f.moveWins.count { it === a }; up = steps > 0 }
        var reset = false
        var out = false
        when (zone) {
            Zone.BAZOOKA -> {
                up = a === qb && caught && gain >= 10f
                reset = a === qb && f.thrown && !up
                out = a === qb && (picked && f.thrown || end == PlayEnd.SACK)
            }
            Zone.LASER -> {
                up = a === qb && caught && gain >= 20f
                out = a === qb && (picked && f.thrown || end == PlayEnd.SACK)
            }
            Zone.HIGHLIGHT -> {
                escapes()
                out = a === carrier && (end == PlayEnd.FUMBLE || end == PlayEnd.TACKLED && gain < -0.5f)
            }
            Zone.JUGGERNAUT -> {
                escapes()
                out = a === f.dropper || a === carrier && end == PlayEnd.FUMBLE
            }
            Zone.HOUDINI -> {
                escapes()
                out = a === qb && (picked && f.thrown || end == PlayEnd.SACK)
            }
            Zone.FREIGHT_TRAIN -> if (rush && a === runningBack && (!f.lateraled || a === carrier)) {
                up = !picked && end != PlayEnd.FUMBLE && gain >= 10f
                out = end == PlayEnd.FUMBLE || gain < -0.5f
            }
            Zone.DOUBLE_ME, Zone.MISMATCH -> {
                up = a === f.catcher && caught && gain >= 10f
                out = a === f.dropper
            }
            Zone.UNSTOPPABLE -> {
                up = a === f.tackler && end == PlayEnd.SACK
                out = a in f.pancaked
            }
            Zone.HEAT_SEEKER -> {
                up = a === f.tackler
                out = a in f.shaken
            }
            Zone.NO_FLY -> {
                up = a === f.interceptor || a === f.breaker && end == PlayEnd.INCOMPLETE
                out = a === f.beaten && caught && gain >= 20f
            }
        }
        when {
            out -> {
                if (state.active) news.add(ZoneNews(a.slot, "ZONE LOST", false))
                else if (state.progress > 0) news.add(ZoneNews(a.slot, "0/${zone.goal}", false))
                state.active = false
                state.progress = 0
            }
            // Once he is in, only a knockout changes anything.
            state.active -> {}
            up -> {
                state.progress = minOf(zone.goal, state.progress + steps)
                if (state.progress >= zone.goal) {
                    state.active = true
                    news.add(ZoneNews(a.slot, "THE ZONE!", true))
                } else news.add(ZoneNews(a.slot, "${state.progress}/${zone.goal}", true))
            }
            // Streaks have to be unbroken.
            reset && state.progress > 0 -> {
                state.progress = 0
                news.add(ZoneNews(a.slot, "0/${zone.goal}", false))
            }
        }
    }
}
