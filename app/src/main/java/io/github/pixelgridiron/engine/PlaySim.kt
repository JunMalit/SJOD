package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Field width in yards (y axis). x runs from 0 (own goal) to 100 (opponent goal). */
const val FIELD_WIDTH = 53.3f
/** Field units per football yard: drives are longer while everyone runs at the same speed. */
const val YARD = 1.15f
/** The far goal line in field units. The [Match] still counts plain yards. */
const val GOAL = 100f * YARD

enum class Phase { PRE_SNAP, DROPBACK, PASS, CARRY, OVER }

/** What the receiver is told to do while the ball is in the air. */
enum class Adjust { AGGRESSIVE, RUN_AFTER, POSSESSION }

/**
 * One live play on the field, stepped at a fixed rate by the UI.
 * This file holds the flow of the play; player behaviour is in Brains.kt,
 * blocking in Blocking.kt and everything that touches a free ball in BallPlay.kt.
 */
class PlaySim(
    losYards: Float,
    firstDownYards: Float,
    internal val skill: Float,
    internal val rng: Random = Random.Default,
    /** The same players all game. */
    val rosters: Rosters = Rosters(rng.nextLong()),
    /** Chance of each foul on this snap. Empty means a clean play. */
    odds: Map<Foul, Float> = emptyMap(),
    private val down: Int = 1,
    /** 0..1: fourth down, or the last plays of a close game. */
    private val tension: Float = 0f,
    /** 0..1, how loud the stadium is. */
    private val pulse: Float = 0f,
) {
    /** Line of scrimmage and marker in field units. */
    val los = losYards * YARD
    private val firstDownAt = firstDownYards * YARD
    val actors = mutableListOf<Actor>()
    internal val facts = PlayFacts()
    /** Tracker changes from this snap. */
    val news = mutableListOf<ZoneNews>()
    var phase = Phase.PRE_SNAP
        internal set
    lateinit var qb: Actor
        private set
    lateinit var runningBack: Actor
        private set
    /** Eligible receivers. */
    val receivers = mutableListOf<Actor>()
    var carrier: Actor? = null
        internal set
    val ball = Ball(los, FIELD_WIDTH / 2)
    var result: PlayResult? = null
        private set
    var message = ""
        private set
    /** A short call-out while the play is still live, such as TIPPED or PANCAKE. */
    var flash = ""
        private set
    var flashTime = 0f
        private set
    var elapsed = 0f
        private set
    /** Seconds since the whistle. */
    var overTime = 0f
        private set
    var zoneCoverage = false
        private set
    /** The defensive call for this snap. */
    val scheme = pickScheme(down, firstDownYards - losYards, losYards, skill, rng)
    internal val press = rng.nextFloat() < 0.35f
    /** The offensive set, which also decides the run that goes with it. */
    lateinit var set: Formation
        private set
    private var clock = 0f
    private var jukeTime = 0f
    private var jukeDir = 0f
    private var juked = false
    internal var immune = 0f
    internal var moveCooldown = 0f
    /** The current move has already had its one tackler. */
    internal var moveSpent = false
    internal var moveSide = 1f
    /** Where a lateral was thrown from, and how long it still has to travel. */
    var lateralFrom = 0f to 0f
        internal set
    var lateralTime = 0f
        internal set
    var adjust: Adjust? = null
        private set
    fun adjustCatch(a: Adjust) {
        if (phase == Phase.PASS && ball.live && !ball.tipped) adjust = a
    }
    /** The movement stick: a field direction of length 0..1, or null to run on automatically. */
    var steer: Pair<Float, Float>? = null
    /** False while the joystick has to wait. */
    val canMove get() = moveCooldown <= 0f

    /** What the quarterback is yelling, and for how much longer. */
    var shout = ""
        private set
    var shoutTime = 0f
        private set
    private var counts = 0
    private val silly = rng.nextFloat() < 0.05f
    /** The offense just made a big play, so the defense is on its heels. */
    var momentum = false

    /** The center in the line of five. */
    val center: Actor get() = actors[8]

    /**
     * Try to draw the defense offside. [stale] is how many times it has been tried this quarter.
     * Returns false if nothing could be yelled.
     */
    fun hardCount(stale: Int): Boolean {
        if (phase != Phase.PRE_SNAP || !isSet || motioning || jumper != null || shoutTime > 0.3f) return false
        val words = if (silly) listOf("HUT 1!", "HUT 2!", "WHO LET THE DOGS OUT?")
            else listOf("SET HUT!", "TURBO SET!", "SOMEBODY JUMP OFFSIDES, DAMN!")
        shout = words[minOf(counts, 2)]
        shoutTime = 1.1f
        val fade = listOf(1f, 0.55f, 0.3f)[minOf(counts, 2)] / (1f + stale * 0.3f)
        counts++
        var tense = 1f
        if (down == 4 && firstDownAt - los <= 3f) tense *= 2.2f
        if (los >= 95f * YARD) tense *= 1.6f
        if (momentum) tense *= 1.5f
        val roll = rng.nextFloat()
        val draw = (0.045f * tense * fade).coerceAtMost(0.2f)
        // Your own man is the one who flinches, now and then.
        val flinch = 0.008f * (1f + (counts - 1) * 0.4f)
        val foul = when {
            roll < draw -> if (rng.nextBoolean()) Foul.OFFSIDE else Foul.NEUTRAL_ZONE
            roll < draw + flinch -> Foul.FALSE_START
            else -> return true
        }
        plan = foul
        jumpAt = setTime + 0.25f
        unabated = false
        return true
    }
    /** When the ball first left the quarterback's hands or legs became a run; defenses read it. */
    internal var runReadAt = -1f
    /** Sideline position a called run aims for until it crosses the line. */
    private var lane: Float? = null

    private var handOffIn = 0f
    internal var handOffPending = false
        private set
    var isRunPlay = false
        private set
    /** Where the back lines up. */
    var formation = ""
        internal set
    /** The designed play on top of the formation. */
    var call = PlayCall.BASE
        internal set
    /** The run this play carries. */
    val run: RunConcept get() = call.run ?: set.run
    internal var runSide = 1f
    /** The first read; his line is drawn red. */
    lateinit var primary: Actor
        internal set
    /** Waypoints of the designed run, drawn before the snap and followed after it. */
    var runPath: List<Pair<Float, Float>> = emptyList()
        internal set
    var jetPath: List<Pair<Float, Float>> = emptyList()
        internal set
    lateinit var jetMan: Actor
        internal set
    internal var jetDir = 1f
    /** Pre-snap jet motion is under way. */
    var motioning = false
        private set
    /** The jet man takes the ball; otherwise his motion is a fake. */
    private var jetTakes = false
    private var following: List<Pair<Float, Float>> = emptyList()
    private var pathStep = 0
    internal var gapOpen = false
    /** Flat, fast throws instead of lobs. */
    var bullet = false
    /** Call before the snap: the quarterback fakes a handoff on a pass. */
    var playAction = false
    internal val faking get() = playAction && !isRunPlay && elapsed < 0.7f

    /** The flag on this play, if any. */
    var flag: Flag? = null
        internal set
    var flagAge = 0f
        internal set
    internal var plan: Foul? = null
    internal var jumper: Actor? = null
    internal var jumpAt = 0f
    internal var jumpTime = 0f
    internal var setTime = 0f
    internal var foulAt = 0f
    /** One offside in three comes free at the quarterback. */
    internal var unabated = false
    internal var holder: Actor? = null
    internal var held: Actor? = null
    internal var grabTime = 0f
    internal var lateHitter: Actor? = null
    var taunter: Actor? = null
        internal set
    /** 0 means nobody can get hurt. */
    var injuryRisk = 0f
    var injury: Injury? = null
        internal set
    internal var softTissueChecked = false
    /** Seconds after the whistle before the referee explains a flag. */
    val announced get() = flag != null && overTime >= ANNOUNCE_AT

    init {
        zoneCoverage = scheme.zone
        lineUp()
        // Blitzes draw more holding and roughing; tight man coverage draws more grabbing.
        val blitzing = actors.any { it.blitz }
        plan = pickFoul(odds.mapValues { (foul, p) -> p * when {
            blitzing && (foul == Foul.ROUGHING_PASSER || foul == Foul.OFF_HOLDING) -> 1.35f
            !zoneCoverage && (foul == Foul.DEF_HOLDING || foul == Foul.DEF_INTERFERENCE) -> 1.2f
            zoneCoverage && (foul == Foul.DEF_HOLDING || foul == Foul.DEF_INTERFERENCE) -> 0.8f
            else -> 1f
        } }, rng)
        if (plan != null) {
            jumpAt = 0.4f + rng.nextFloat() * 2.5f
            unabated = rng.nextFloat() < 0.33f
            foulAt = 0.4f + rng.nextFloat() * 1.3f
        }
    }

    internal val mid get() = FIELD_WIDTH / 2

    private fun add(role: Role, offense: Boolean, x: Float, y: Float, speed: Float): Actor {
        val slot = actors.size
        val b = Actor(role, offense, x.coerceIn(-9f, GOAL + 9f), y, speed)
        b.slot = slot
        outfit(b, rosters.inSlot(slot), speed)
        actors.add(b)
        return b
    }

    /** Puts a player's ratings into a body on the field. */
    private fun outfit(b: Actor, p: Player, speed: Float) {
        fun u(r: Int) = Player.unit(r)
        // Stars have an extra gear.
        val pace = speed * (1f + p.stars * 0.02f) * (0.9f + u(p.spd) * 0.2f) * (0.98f + rng.nextFloat() * 0.04f) *
            if (b.offense) 1f else 0.9f + skill * 0.1f
        b.setPace(pace)
        b.player = p
        b.zoned = !b.packaged && p.zone != null && rosters.zoneState(b.slot).active
        if (b.zoned) b.speedBoost(if (p.zone == Zone.HEAT_SEEKER) 1.08f else 1.03f)
        b.endurance = u(p.sta)
        b.hands = u(p.hnd)
        b.release = u(p.tec)
        b.agility = u(p.agi)
        b.awareness = u(p.awr)
        b.accel = 20f + u(p.agi) * 8f
        b.power = (0.75f + u(p.str) * 0.5f) * (1f + p.stars * 0.07f)
        b.reaction = 0.42f - u(p.awr) * 0.24f + rng.nextFloat() * 0.04f
        b.aggression = 0.6f + rng.nextFloat() * 0.8f
        b.mood = if (b.packaged) 0 else rosters.mood(b.slot)
        val m = b.mood.toFloat()
        b.speedBoost(1f + 0.03f * m)
        b.hands = (b.hands + 0.09f * m).coerceIn(0f, 1f)
        b.agility = (b.agility + 0.09f * m).coerceIn(0f, 1f)
        b.awareness = (b.awareness + 0.09f * m).coerceIn(0f, 1f)
        b.release = (b.release + 0.09f * m).coerceIn(0f, 1f)
        b.power *= 1f + 0.07f * m
        b.reaction -= 0.02f * m
        if (b.has(Ability.SHOWTIME) && pulse > 0.6f) b.speedBoost(1.04f)
    }

    private fun lineUp() {
        qb = add(Role.QB, true, los - 5f, mid, 6.6f)
        runningBack = add(Role.RB, true, los - 5.5f, mid + 7f, 7.6f)
        val wr1 = add(Role.WR, true, los - 0.6f, 5f, 8.0f)
        val wr2 = add(Role.WR, true, los - 0.6f, FIELD_WIDTH - 5f, 8.0f)
        val slot = add(Role.WR, true, los - 1.2f, 13f, 7.8f)
        val te = add(Role.TE, true, los - 1f, mid + 8.6f, 6.9f)
        for (dy in listOf(-6f, -3f, 0f, 3f, 6f)) add(Role.OL, true, los - 0.8f, mid + dy, 5f)
        receivers.addAll(listOf(wr1, wr2, slot, te, runningBack))

        for (dy in listOf(-7f, -2.3f, 2.3f, 7f)) add(Role.DL, false, los + 0.9f, mid + dy, 5.7f)
        add(Role.LB, false, los + 5f, mid + 5f, 6.8f)
        add(Role.LB, false, los + 5f, mid - 4f, 6.8f)
        add(Role.CB, false, los + 5f, wr1.y + 0.5f, 7.9f)
        add(Role.CB, false, los + 5f, wr2.y - 0.5f, 7.9f)
        add(Role.CB, false, los + 4f, slot.y + 1f, 7.8f)
        add(Role.S, false, los + 9f, mid + 11f, 7.7f)
        add(Role.S, false, los + 14f, mid - 2f, 7.8f)
        newRoutes()
    }

    /** Picks a fresh formation and routes. Also used by the audible button. */
    fun newRoutes() {
        if (phase != Phase.PRE_SNAP || !isSet || motioning) return
        newFormation()
        for (r in receivers) {
            val inward = if (r.y < mid) 1f else -1f
            val x = r.x
            val y = r.y
            // Each route is its waypoints plus whether the receiver sits down at the end.
            val routes: List<Pair<List<Pair<Float, Float>>, Boolean>> = if (r.role == Role.RB) listOf(
                listOf(x + 3f to y + 9f, x + 9f to y + 12f) to true,
                listOf(x + 6f to y - 14f, x + 9f to y - 17f) to true,
                listOf(x + 9f to y + 1f) to true,
                listOf(x + 4f to y + 10f, x + 30f to y + 14f) to false,             // wheel
                listOf(x + 2f to y - 12f, x + 6f to y - 18f) to false,              // swing
                listOf(x + 7f to y + 5f, x + 13f to y - 4f) to false,               // angle
            ) else listOf(
                listOf(x + 45f to y) to false,                                      // go
                listOf(x + 11f to y, x + 9f to y + inward * 2f) to true,            // curl
                listOf(x + 7f to y, x + 24f to y + inward * 17f) to false,          // post
                listOf(x + 9f to y, x + 10f to y + inward * 20f) to false,          // in
                listOf(x + 3f to y, x + 20f to y + inward * 15f) to false,          // slant
                listOf(x + 12f to y, x + 25f to y - inward * 5f) to false,          // corner
                listOf(x + 10f to y, x + 11f to y - inward * 8f) to true,           // out
                listOf(x + 16f to y, x + 12f to y - inward * 3f) to true,           // comeback
                listOf(x + 4f to y + inward * 4f, x + 7f to y + inward * 30f) to false, // drag
                listOf(x + 3f to y - inward * 6f, x + 5f to y - inward * 9f) to true,   // flat
                listOf(x + 6f to y + inward * 3f, x + 40f to y + inward * 4f) to false, // seam
            )
            val (points, sits) = routes[rng.nextInt(routes.size)]
            r.route = points.map { (px, py) ->
                (px + rng.nextFloat() * 1.6f - 0.8f).coerceAtMost(GOAL + 8f) to
                    (py + rng.nextFloat() * 1.6f - 0.8f).coerceIn(2f, FIELD_WIDTH - 2f)
            }
            r.routeIndex = 0
            r.checkdown = sits
        }
        dressPlay()
    }

    private fun newFormation() {
        // Heavy sets belong near the goal line, mostly.
        val pool = Formation.ALL.filter { it.run != RunConcept.DIVE || los >= 90f * YARD || rng.nextFloat() < 0.25f }
        var next = pool[rng.nextInt(pool.size)]
        if (::set.isInitialized) while (next === set) next = pool[rng.nextInt(pool.size)]
        set = next

        fun place(a: Actor, x: Float, y: Float) {
            a.x = x.coerceIn(-9f, GOAL + 9f)
            a.y = y
        }
        place(qb, los + next.qb.first, mid + next.qb.second)
        place(runningBack, los + next.rb.first, mid + next.rb.second)
        val third = receivers[2]
        val backup = if (next.twoTightEnds) rosters.secondTightEnd() else null
        if (backup != null) {
            third.role = Role.TE
            third.packaged = true
            outfit(third, backup, 6.8f)
        } else if (third.packaged) {
            third.role = Role.WR
            third.packaged = false
            outfit(third, rosters.inSlot(third.slot), 7.8f)
        }
        listOf(next.wr1, next.wr2, next.slot, next.te).forEachIndexed { i, (dx, y) ->
            place(receivers[i], los + dx, y)
        }
        alignDefense()
    }

    /** Where each man is headed while the offense hurries to the line without a huddle. */
    private var spots: List<Pair<Float, Float>>? = null

    /** False while a no huddle offense is still getting into place. */
    val isSet: Boolean get() = spots == null

    /** No huddle: everyone starts where the last play left him and hustles back. */
    fun hustleFrom(last: List<Pair<Float, Float>>) {
        if (phase != Phase.PRE_SNAP || last.size != actors.size) return
        spots = actors.map { it.x to it.y }
        actors.forEachIndexed { i, a ->
            a.x = last[i].first.coerceIn(los - 30f, los + 30f).coerceIn(-9f, GOAL + 9f)
            a.y = last[i].second.coerceIn(0f, FIELD_WIDTH)
        }
    }

    /** True while the offense is huddled or breaking it, as opposed to racing back without one. */
    var huddled = false
        private set
    private var huddleTime = 0f

    /** Standard and chew clock: meet in a huddle, then break and get set. */
    fun huddle() {
        if (phase != Phase.PRE_SNAP) return
        spots = actors.map { it.x to it.y }
        huddled = true
        huddleTime = 0.8f
        actors.forEach { a ->
            if (a.offense) {
                // Two rows facing each other.
                a.x = los - if (a.slot % 2 == 0) 6f else 7.6f
                a.y = mid + (a.slot / 2 - 2.5f) * 1.2f
                a.face = if (a.slot % 2 == 0) -1 else 1
            } else {
                a.x = (a.x + 2f).coerceAtMost(GOAL + 9f)
                a.y += (mid - a.y) * 0.2f
            }
        }
    }

    /** A tap skips the walk to the line. */
    fun skipHuddle() {
        val to = spots ?: return
        if (!huddled) return
        actors.forEachIndexed { i, a -> a.x = to[i].first; a.y = to[i].second; a.vx = 0f; a.vy = 0f; a.face = if (a.offense) 1 else -1 }
        spots = null
        huddled = false
    }

    private fun hustle(dt: Float) {
        val to = spots ?: return
        if (huddleTime > 0f) { huddleTime -= dt; return }
        var ready = true
        actors.forEachIndexed { i, a ->
            val (x, y) = to[i]
            a.chasing = true
            a.runTo(x, y, if (huddled) 0.85f else 1f)
            a.step(dt)
            if (a.offense && a.distanceTo(x, y) > 0.6f) ready = false
        }
        if (!ready) return
        // The defense is wherever it managed to get to.
        for (a in actors) { a.vx = 0f; a.vy = 0f; a.face = if (a.offense) 1 else -1 }
        actors.forEachIndexed { i, a -> if (a.offense) { a.x = to[i].first; a.y = to[i].second } }
        spots = null
        huddled = false
    }

    fun snap() {
        if (phase == Phase.PRE_SNAP && isSet && !motioning) {
            // The marker on a returning player has done its job.
            rosters.returning.clear()
            shoutTime = 0f
            if (foulsAtSnap()) phase = Phase.DROPBACK
        }
    }

    /** Snaps and hands the ball to the running back. */
    fun runPlay() {
        if (phase != Phase.PRE_SNAP || !isSet || motioning) return
        if (call == PlayCall.JET) { startJet(false); return }
        snap()
        if (phase != Phase.DROPBACK) return
        beginRun()
    }

    /** Sends the jet man in motion; the ball is snapped as he passes the center. */
    fun startJet(toJetMan: Boolean) {
        if (phase != Phase.PRE_SNAP || !isSet || motioning || call != PlayCall.JET) return
        motioning = true
        jetTakes = toJetMan
        shoutTime = 0f
    }

    private fun motion(dt: Float) {
        val m = jetMan
        val before = m.y
        m.chasing = true
        m.wantX = (los - 2.2f - m.x) * 2f
        m.wantY = jetDir * m.speed * 0.95f
        m.step(dt)
        // His man travels with him.
        for (d in actors) if (d.mark === m) d.y += (m.y - before) * 0.8f
        if ((m.y - mid) * jetDir < -0.5f) return
        motioning = false
        snap()
        if (phase == Phase.DROPBACK) beginRun()
    }

    private fun beginRun() {
        val jet = call == PlayCall.JET
        isRunPlay = true
        handOffPending = true
        handOffIn = when {
            jet && jetTakes -> 0.05f
            run.pitch -> 0.3f
            run == RunConcept.DRAW -> 0.7f
            set.underCenter -> 0.3f
            else -> 0.12f
        }
        // A draw looks like a pass until the last moment, and a fake jet holds them too.
        runReadAt = if (run == RunConcept.DRAW) 0.75f else if (jet && !jetTakes) 0.6f else 0.3f
        openHole()
    }

    /** Aim target for an offset from the passer in yards, limited to the longest possible throw. */
    fun aimTarget(dx: Float, dy: Float): Pair<Float, Float> {
        var tx = dx
        var ty = dy
        val d = hypot(tx, ty)
        val max = maxThrow
        if (d > max) { tx *= max / d; ty *= max / d }
        return (qb.x + tx) to (qb.y + ty)
    }

    /** Longest possible throw. Without a star arm it is a lot shorter. */
    val maxThrow: Float get() {
        val arm = qb.player.str
        val reach = if (arm >= Player.STAR_AT) 50f + (arm - Player.STAR_AT) * 0.5f else 31f + (arm - 50) * 0.4f
        return reach * (if (bullet) 0.65f else 1f) * (if (qb.inZone(Zone.BAZOOKA)) 1.25f else 1f) *
            (if (qb.has(Ability.CANNON)) 1.15f else 1f)
    }

    /** Why a throw is shaky: too far, rattled, or not set. 0 is rock steady. */
    class Shake(val far: Float, val nerves: Float, val moving: Float) {
        val total get() = far + nerves + moving
    }

    fun shake(tx: Float, ty: Float): Shake {
        val dist = hypot(tx - qb.x, ty - qb.y)
        val max = maxThrow
        val comfort = max * 0.7f
        // Nobody's composure helps with a heave.
        val far = if (dist <= comfort) 0f else 0.4f + 0.6f * ((dist - comfort) / (max - comfort)).coerceIn(0f, 1f)
        val heat = if (phase == Phase.PRE_SNAP) 0f else actors.filter { !it.offense && it.upright }
            .maxOfOrNull { ((4.5f - it.distanceTo(qb)) / 3f).coerceIn(0f, 1f) * if (it.foe != null) 0.4f else 1f } ?: 0f
        val noise = ((pulse - 0.45f) / 0.55f).coerceIn(0f, 1f)
        val raw = maxOf(heat, tension * 0.6f, noise * 0.45f)
        // Composure calms it, but never all the way: a good passer still feels the rush.
        val nerves = if (raw < 0.02f) 0f else maxOf(0.12f, raw * (1f - 0.85f * if (qb.has(Ability.ICE_VEINS)) 1f else Player.unit(qb.player.cmp)))
        val pace = ((hypot(qb.vx, qb.vy) / qb.speed - 0.12f) / 0.83f).coerceIn(0f, 1f)
        val onTheRun = if (qb.has(Ability.ON_THE_RUN) || qb.player.tor >= 88) 0.1f
            else 1f - Player.unit(qb.player.tor) * 0.4f
        return Shake(far, nerves, pace * pace * onTheRun)
    }

    /** Once the user moves the passer, he goes only where he is told. */
    internal var userQb = false

    /** A throw aimed behind the passer means "scramble". */
    fun isBackward(tx: Float) = tx < qb.x - 3f

    fun flightPeak(dist: Float) = if (bullet) 0.3f + dist * 0.022f
        else 0.4f + dist * 0.15f * (0.6f + 0.4f * deepness(dist)) + 1.3f * deepness(dist)

    /** 0 for a dump-off, 1 from about 24 yards: short balls don't hang. */
    private fun deepness(dist: Float) = ((dist - 6f) / 18f).coerceIn(0f, 1f)

    private fun flightTime(dist: Float) = if (bullet) (0.12f + dist / 42f + 0.06f * deepness(dist)) *
        (0.75f + 0.25f * deepness(dist))
        else (0.18f + dist / 26f + 0.22f * deepness(dist)) * (0.62f + 0.38f * deepness(dist))

    /** True once the passer may no longer throw. */
    fun pastLine() = qb.x > los + 0.2f

    fun throwBall(tx: Float, ty: Float) {
        if (phase != Phase.DROPBACK || isRunPlay || faking || !qb.upright || pastLine()) return
        val dist = hypot(tx - qb.x, ty - qb.y)
        if (dist < 3f) return
        // Longer throws are a little less accurate.
        val wobble = dist * (if (bullet) 0.02f else 0.028f) * (1.5f - Player.unit(qb.player.tec)) * (1f - qb.player.stars * 0.2f) *
            (if (qb.has(Ability.DEADEYE)) 0.6f else 1f) * (if (qb.inZone(Zone.LASER)) 0.15f else 1f)
        val jitter = shake(tx, ty)
        val spread = (1f - 0.2f * qb.mood) * wobble + dist * (0.05f * jitter.nerves + 0.09f * jitter.far + 0.09f * jitter.moving) +
            1.5f * jitter.moving
        // Anyone running downfield has to find the ball first.
        actors.forEach { it.ballCool = 0f; it.blind = !it.offense && it.vx > 2.5f }
        ball.x = qb.x
        ball.y = qb.y
        ball.launch(
            tx + (rng.nextFloat() - 0.5f) * spread * 2,
            ty + (rng.nextFloat() - 0.5f) * spread * 2,
            flightTime(dist) * PASS_ZIP / (if (bullet && qb.has(Ability.GUNSLINGER)) 1.2f else 1f) /
                (if (qb.has(Ability.CANNON)) 1.08f else 1f),
            flightPeak(dist),
        )
        facts.thrown = true
        qb.throwPose = 0.4f
        qb.face = 1
        phase = Phase.PASS
    }

    fun handOff() {
        if (phase != Phase.DROPBACK || isRunPlay || qb.distanceTo(runningBack) > 9f || elapsed > 1.6f) return
        isRunPlay = true
        handOffPending = true
        handOffIn = 0.08f
        runReadAt = elapsed
        openHole()
    }

    /** The quarterback tucks the ball and runs. */
    fun scramble() {
        if (phase != Phase.DROPBACK || !qb.upright) return
        runReadAt = elapsed
        lane = bestLane(qb)
        following = emptyList()
        qb.accel = 20f + qb.agility * 8f
        giveBall(qb)
    }

    /** Ball carrier moves. dir is -1 (up screen) or 1 (down screen). */
    fun juke(dir: Float) {
        if (!userCarrying() || moveCooldown > 0f) return
        jukeDir = dir
        jukeTime = 0.2f
        immune = 0.18f
        // All sideways: the forward momentum is gone and has to be rebuilt.
        carrier?.let {
            it.vx = minOf(it.vx * 0.4f, it.speed * 0.4f)
            it.slow(0.25f, 0.65f)
        }
        moveCooldown = 0.55f
        juked = true
    }

    fun dive() {
        val c = carrier ?: return
        if (!userCarrying()) return
        c.diveAt(c.x + 5f, c.y + c.vy * 0.2f, 1.5f)
    }

    fun stiffArm() = skillMove(Move.STIFF_ARM)

    internal fun abandonLane() {
        lane = null
        juked = true
    }

    internal fun userCarrying() = phase == Phase.CARRY && carrier?.offense == true && carrier?.free == true

    internal fun giveBall(a: Actor) {
        a.release()
        carrier = a
        phase = Phase.CARRY
        ball.hold(a)
        if (runReadAt < 0f) runReadAt = elapsed
    }

    internal fun call(text: String) {
        flash = text
        flashTime = 1f
    }

    fun update(realDt: Float) {
        // Everything on the field moves at [PACE]; call-outs and whistles keep real time.
        val dt = realDt * PACE
        clock += realDt
        if (flashTime > 0f) flashTime -= realDt
        if (shoutTime > 0f) shoutTime -= realDt
        if (flag != null) flagAge += realDt
        if (phase == Phase.PRE_SNAP) {
            if (isSet) {
                fidget(realDt)
                preSnapFouls(realDt)
                if (motioning && phase == Phase.PRE_SNAP) motion(dt)
            } else hustle(realDt * 0.85f)
            return
        }
        if (phase == Phase.OVER) { aftermath(realDt); return }
        elapsed += dt
        if (immune > 0f) immune -= dt
        if (moveCooldown > 0f) moveCooldown -= dt
        if (lateralTime > 0f) lateralTime -= dt
        for (a in actors) { a.wantX = 0f; a.wantY = 0f }

        updateHandOff(dt)
        think(dt)
        moveCarrier(dt)
        updateBlocks(dt)
        liveFouls(dt)
        nonContactInjury()
        for (a in actors) a.step(dt)
        spreadOut()
        if (phase == Phase.DROPBACK && userQb && !isRunPlay && qb.x > los + 0.5f) scramble()
        updateBall(dt)
        if (phase == Phase.CARRY) checkCarrierBounds()
        checkTackles(dt)
    }

    /** Players don't stand like statues while waiting for the snap. */
    private fun fidget(dt: Float) {
        actors.forEachIndexed { i, a ->
            if (a.offense || a.role == Role.DL || a === jumper || motioning && a.mark === jetMan) return@forEachIndexed
            val sway = sin(clock * (1.3f + i % 3 * 0.4f) + i * 2f)
            a.wantX = 0f
            a.wantY = if (abs(sway) > 0.75f) sway * 0.9f else 0f
            // A blitzer creeps toward the line: a tell for sharp eyes.
            if (a.blitz && clock > 1f && a.x > los + 2.5f) a.wantX = -0.6f
            a.step(dt)
            a.face = -1
        }
    }

    private fun updateHandOff(dt: Float) {
        if (!handOffPending || phase != Phase.DROPBACK) return
        handOffIn -= dt
        val jet = call == PlayCall.JET && jetTakes
        val toss = jet || run.pitch
        val man = if (jet) jetMan else runningBack
        val draw = isRunPlay && run == RunConcept.DRAW && runReadAt > elapsed
        // On a draw the back waits, as if in protection.
        if (toss) {
            val to = (if (jet) jetPath else runPath).first()
            man.chasing = true
            man.runTo(to.first, to.second, 1f, ease = false)
        } else if (!(draw && handOffIn > 0.25f)) man.runTo(qb.x + 0.6f, qb.y, 1f, ease = false)
        qb.face = if (man.x < qb.x) -1 else 1
        if (toss && handOffIn < 0f || !toss && (handOffIn < 0f && qb.distanceTo(man) < 2.2f || handOffIn < -0.6f)) {
            handOffPending = false
            if (!man.upright) return
            if (toss) {
                lateralFrom = qb.x to qb.y
                lateralTime = LATERAL_SECONDS
                qb.throwPose = 0.25f
            }
            following = if (jet) jetPath else runPath
            pathStep = 0
            val aim = following.first()
            val d = man.distanceTo(aim.first, aim.second).coerceAtLeast(0.1f)
            man.vx = (aim.first - man.x) / d * man.speed
            man.vy = (aim.second - man.y) / d * man.speed
            giveBall(man)
        }
    }

    /** The widest hole along the line, for a scrambling passer. */
    private fun bestLane(runner: Actor): Float = listOf(-10f, -4.5f, -1.5f, 1.5f, 4.5f, 10f)
        .map { mid + it }
        .maxByOrNull { y ->
            val gap = actors.filter { !it.offense && it.upright }.minOf { it.distanceTo(los + 2f, y) }
            gap + rng.nextFloat() * 2f - abs(y - runner.y) * 0.12f
        } ?: mid

    private fun moveCarrier(dt: Float) {
        val c = carrier ?: return
        if (phase != Phase.CARRY || !c.upright) return
        ball.hold(c)
        if (!c.offense) { returnKick(c); return }
        var sideways = 0f
        // Carrying the ball costs a step, except for a passer who has taken off.
        var forward = c.speed * if (c === qb) 1f else 0.9f
        // A back hits it harder behind the line.
        if (isRunPlay && c !== qb && c.x < los) forward = c.speed * BACKFIELD_BURST
        val hole = lane
        if (hole != null && !juked && c.x < los + 1.5f) {
            sideways = ((hole - c.y) * 3f).coerceIn(-c.speed, c.speed)
            if (abs(hole - c.y) > 3f) forward *= 0.7f
        }
        when (c.move) {
            Move.SPIN -> { forward *= 0.75f; sideways = moveSide * 5f }
            Move.HURDLE -> forward *= if (c.has(Ability.HURDLER)) 0.9f else 0.55f
            Move.TRUCK -> forward *= 1.08f
            else -> {}
        }
        if (c.has(Ability.AFTERBURNER) && c.x > los + 8f) forward *= 1.07f
        c.wantX = forward
        c.wantY = sideways
        // Designed runs follow the drawn line until the user takes over.
        var onPath = false
        if (!juked && c.move != Move.SPIN) {
            var to = following.getOrNull(pathStep)
            while (to != null && (c.x >= to.first - 0.3f || c.distanceTo(to.first, to.second) < 1f))
                to = following.getOrNull(++pathStep)
            if (to != null) {
                val d = c.distanceTo(to.first, to.second)
                c.wantX = (to.first - c.x) / d * forward
                c.wantY = (to.second - c.y) / d * forward
                onPath = true
            }
        }
        // Past the designed line a good back slides off the man in his way.
        if (isRunPlay && !onPath && !juked && c === carrier && steer == null) {
            actors.filter { !it.offense && it.upright && it.foe == null && it.x > c.x && it.distanceTo(c) < 4.5f }
                .minByOrNull { it.distanceTo(c) }?.let {
                    c.wantY = (if (it.y > c.y) -1f else 1f) * c.speed * (0.25f + c.awareness * 0.4f)
                    c.wantX = forward * 0.9f
                }
        }
        c.chasing = steer != null || onPath
        steer?.let { (dx, dy) ->
            // The user has the wheel. A passer on the run is always flat out.
            var k = c.speed * 0.95f
            val push = hypot(dx, dy)
            if (c === qb) k = if (push > 0.01f) c.speed / push else 0f
            c.wantX = dx * k
            c.wantY = dy * k
            abandonLane()
        }
        if (jukeTime > 0f) {
            jukeTime -= dt
            // A juke is a hard plant: it beats momentum.
            c.vy = jukeDir * 13f
            c.wantX = c.speed * 0.35f
            c.wantY = jukeDir * c.speed
        }
    }

    private fun checkCarrierBounds() {
        val c = carrier ?: return
        if (c.offense) {
            when {
                c.x >= GOAL -> finish(PlayEnd.TOUCHDOWN, GOAL, "TOUCHDOWN!")
                c.y < 0f || c.y > FIELD_WIDTH -> downAt(c, c.x, PlayEnd.OUT_OF_BOUNDS, "OUT OF BOUNDS")
                c.act == Act.DOWN -> downAt(c, c.x, PlayEnd.TACKLED, "DIVE")
            }
        } else {
            when {
                c.x <= 0f -> finish(PlayEnd.INTERCEPTION, 0f, "PICK SIX!")
                c.y < 0f || c.y > FIELD_WIDTH -> finish(PlayEnd.INTERCEPTION, c.x, "INTERCEPTED!")
                c.act == Act.DOWN -> finish(PlayEnd.INTERCEPTION, c.x, "INTERCEPTED!")
            }
        }
    }

    private fun checkTackles(dt: Float) {
        if (phase != Phase.DROPBACK && phase != Phase.CARRY || lateralTime > 0f) return
        val c = carrier ?: qb
        for (d in actors) {
            if (d.offense == c.offense || d.stun > 0f || d.act == Act.DOWN) continue
            val diving = d.act == Act.DIVE
            // A diving man adjusts his aim at the legs as he goes.
            if (diving && d.foe == null) {
                val len = d.distanceTo(c)
                val v = hypot(d.vx, d.vy)
                if (len in 0.1f..4f) {
                    val k = (dt * 7f).coerceAtMost(1f)
                    d.vx += ((c.x - d.x) / len * v - d.vx) * k
                    d.vy += ((c.y - d.y) / len * v - d.vy) * k
                }
            }
            val dist = d.distanceTo(c)
            val behind = d.x < c.x - 0.3f == c.offense
            if (d.foe != null) {
                if ((d.foe?.seal ?: 0f) > 0f) continue
                // A blocked man can still reach out as the runner goes by.
                if (dist > 1.1f || rng.nextFloat() > dt * (if (isRunPlay) 0.5f else 1.2f)) continue
            } else if (dist > if (diving) 1.8f else if (behind) 1.3f else 1.05f) continue
            if (phase == Phase.CARRY && immune > 0f) { d.knockDown(0.8f); continue }
            var breakChance = when {
                phase != Phase.CARRY -> 0.06f
                c.offense -> (if (diving) 0.04f else if (behind) 0.06f else 0.11f) / skill
                else -> 0.15f
            } + (if (d.foe != null) 0.35f else 0f) + (if (c === runningBack) 0.05f else 0f) +
                (Player.unit(c.player.str) - Player.unit(d.player.tak)) * 0.1f +
                c.player.stars * 0.07f - d.player.stars * 0.05f -
                // Still gathering the catch, or facing the last man, who was coached to wrap up.
                (if (c.stun > 0f) 0.12f else 0f) - (if (d.role == Role.S) 0.06f else 0f)
            if (phase == Phase.CARRY) {
                if (c.has(Ability.BULLDOZER) && facts.shaken.isEmpty()) breakChance += 0.3f
                if (c.has(Ability.LOW_CENTER) && diving) breakChance += 0.1f
                if (d.has(Ability.BIG_HITTER)) breakChance -= 0.12f
                if (d.inZone(Zone.HEAT_SEEKER)) breakChance -= 0.3f
                // One man alone can't stop a freight train.
                if (c.inZone(Zone.FREIGHT_TRAIN) &&
                    actors.count { it.offense != c.offense && it.upright && it.distanceTo(c) < 2.2f } <= 1)
                    breakChance = 0.9f
            }
            // A spin does nothing against a dive or a man running him down.
            val move = if (phase == Phase.CARRY && !moveSpent && !(c.move == Move.SPIN && (diving || behind))) c.move else null
            if (move != null) {
                breakChance = moveOdds(c, d, breakChance)
                moveSpent = true
            }
            if (rng.nextFloat() < breakChance) {
                facts.shaken.add(d)
                if (move != null) facts.moveWins.add(c)
                d.knockDown(0.9f, pancake = move == Move.TRUCK)
                hurt(d, 0.008f)
                // Shaking a man costs speed, and it takes a moment to get it back.
                val (keep, drag) = when (move) {
                    Move.SPIN -> 0.65f to 0.3f
                    Move.TRUCK -> 0.55f to 0.35f
                    Move.STIFF_ARM, Move.HURDLE -> 0.7f to 0.25f
                    null -> 0.5f to 0.4f
                }
                c.vx *= keep
                c.vy *= keep
                c.slow(drag, 1.1f)
                immune = 0.2f
                call(move?.shout ?: "BROKEN TACKLE")
                continue
            }
            tackle(c, d)
            return
        }
    }

    private fun tackle(c: Actor, d: Actor) {
        facts.tackler = d
        tackleFouls(c, d)
        val spot = c.x + c.vx * 0.06f +
            if (c.offense && c.has(Ability.PILE_DRIVER) && c.x > los) 1.5f else 0f
        // Both bodies share the momentum of the hit.
        val mx = c.vx * 0.65f + d.vx * 0.35f
        val my = c.vy * 0.65f + d.vy * 0.35f
        c.knockDown(1.4f)
        d.knockDown(1.0f)
        c.vx = mx; c.vy = my; d.vx = mx; d.vy = my
        // Teammates who like contact pile on.
        for (o in actors) {
            if (o.offense != c.offense && o !== d && o.free && o.distanceTo(c) < 3f &&
                rng.nextFloat() < 0.35f * o.aggression) {
                o.diveAt(c.x, c.y, 1.1f)
                hurt(o, 0.003f)
            }
        }
        hurt(c, 0.016f)
        hurt(d, 0.009f)
        when {
            !c.offense -> finish(PlayEnd.INTERCEPTION, spot, "INTERCEPTED!")
            rng.nextFloat() < (if (d.has(Ability.BIG_HITTER)) 0.03f else 0.012f) *
                (if (d.has(Ability.STRIP_ARTIST)) 3f else 1f) * (if (c.has(Ability.GLUE_HANDS)) 0.25f else 1f) -> {
                popLoose(c, mx, my)
                finish(PlayEnd.FUMBLE, spot, "FUMBLE!")
            }
            else -> downAt(c, spot, PlayEnd.TACKLED, "TACKLED")
        }
    }

    internal fun popLoose(from: Actor, mx: Float, my: Float) {
        carrier = null
        ball.x = from.x
        ball.y = from.y
        ball.height = 1f
        ball.inAir = true
        ball.live = false
        ball.tipped = true
        ball.vx = mx * 0.6f + rng.nextFloat() * 6f - 3f
        ball.vy = my * 0.6f + rng.nextFloat() * 8f - 4f
        ball.vz = 4f + rng.nextFloat() * 3f
        ball.gravity = 22f
        from.ballCool = 2f
    }

    internal fun downAt(a: Actor, spot: Float, end: PlayEnd, text: String) {
        val yards = Math.round((spot - los) / YARD)
        when {
            spot >= GOAL -> finish(PlayEnd.TOUCHDOWN, GOAL, "TOUCHDOWN!")
            spot <= 0f -> finish(PlayEnd.SAFETY, 0f, "SAFETY!")
            a === qb && spot < los && end == PlayEnd.TACKLED -> finish(PlayEnd.SACK, spot, "SACKED $yards")
            spot >= firstDownAt && firstDownAt < GOAL -> finish(end, spot, "FIRST DOWN!")
            else -> finish(end, spot, "$text  $yards YDS")
        }
    }

    internal fun finish(end: PlayEnd, spot: Float, text: String) {
        if (result != null) return
        phase = Phase.OVER
        message = text
        flashTime = 0f
        result = PlayResult(end, spot / YARD, elapsed)
        // Stats on a flagged play don't count.
        if (flag == null) {
            resolveZones(end, spot)
            resolveMood(end, spot)
        }
    }

    companion object {
        const val ANNOUNCE_AT = 1.8f
        /** Speed of the whole field: 10 yards at a sprint takes about two and a half seconds. */
        const val PACE = 0.68f
        const val BACKFIELD_BURST = 1.18f
        /** Share of the old hang time, so throws keep their zip on the slower field. */
        const val PASS_ZIP = 0.68f
        const val LATERAL_SECONDS = 0.25f
    }

    private fun aftermath(realDt: Float) {
        val dt = realDt * PACE
        overTime += realDt
        deadBallFouls()
        settle(dt)
        penaltyShow()
        for (a in actors) a.step(dt, 11f)
        spreadOut()
        val c = carrier
        if (ball.inAir) {
            ball.fly(dt, rng)
            recoverLooseBall()
        } else {
            ball.hold(c ?: qb)
            // Spike it after scoring.
            val scored = result?.end == PlayEnd.TOUCHDOWN || message == "PICK SIX!"
            if (scored && c != null && overTime > 1.1f && c.upright) {
                c.throwPose = 0.4f
                popLoose(c, 0f, 0f)
                ball.vx = c.face * 1.5f
                ball.vy = 0f
                ball.vz = -9f
                ball.height = 2f
            }
        }
    }
}
