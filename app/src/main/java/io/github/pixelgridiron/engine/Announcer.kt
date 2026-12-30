package io.github.pixelgridiron.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

/** MAC calls the plays and yells. DOC breaks them down, dryly. */
enum class Voice { MAC, DOC }

class Caption(val voice: Voice, val text: String, val excited: Boolean)

/**
 * The radio booth. It only watches: nothing here changes the game, and it has its own dice.
 * To add chatter, add strings to a pool.
 */
class Announcer(private val rng: Random = Random.Default) {
    private class Cue(val caption: Caption, val priority: Int, var wait: Float)

    /** What is on screen now, if anything. */
    var current: Caption? = null
        private set
    private var priority = 0
    private var shown = 0f
    private var hold = 0f
    private var quiet = 1f
    private val queue = ArrayList<Cue>()
    private val recent = LinkedHashSet<String>()

    // ---- the stat sheet ----
    private class Line(var catches: Int = 0, var catchYards: Int = 0, var carries: Int = 0, var rushYards: Int = 0)
    private class Tally(var plays: Int = 0, var yards: Int = 0)
    private val men = HashMap<Int, Line>()
    private val labels = HashMap<Int, String>()
    private val formations = HashMap<String, Tally>()
    private var attempts = 0
    private var completions = 0
    private var passYards = 0
    private var rushes = 0
    private var rushYards = 0
    private var sacks = 0
    private var picks = 0
    private var us = "HOME"
    private var them = "AWAY"

    // ---- what we saw last frame ----
    private var play: PlaySim? = null
    private var phase = Phase.PRE_SNAP
    private var lastFlash = ""
    private var lastFlashTime = 0f
    private var setTime = 0f
    private var formation = ""
    private var readDone = false
    private var milestone = 0
    private var pressured = false
    private var thrown = false
    private var receiver: Actor? = null
    private var handed = false
    private var counted = false
    private var shout = ""
    private val called = HashSet<String>()

    fun reset(home: String, away: String) {
        us = home; them = away
        men.clear(); labels.clear(); formations.clear(); recent.clear(); queue.clear()
        attempts = 0; completions = 0; passYards = 0; rushes = 0; rushYards = 0; sacks = 0; picks = 0
        current = null; play = null
        mac("WELCOME IN! $home AGAINST $away, AND I HAD TWO BREAKFASTS!", 2)
        doc(pick("GOOD TO BE HERE. I HAD BLACK COFFEE AND A SPREADSHEET.",
            "I'VE STUDIED THE TAPE. SOME OF IT WAS EVEN THE RIGHT TEAMS.",
            "KEEP AN EYE ON THE LINE OF SCRIMMAGE TODAY. NOBODY ELSE WILL."), 2, after = 0.3f)
    }

    // ---- talking ----

    private fun pick(vararg lines: String): String {
        val fresh = lines.filter { it !in recent }
        val line = if (fresh.isEmpty()) lines[rng.nextInt(lines.size)] else fresh[rng.nextInt(fresh.size)]
        recent.add(line)
        while (recent.size > 80) recent.remove(recent.first())
        return line
    }

    private fun say(voice: Voice, text: String, level: Int, excited: Boolean, after: Float) {
        val cue = Cue(Caption(voice, text, excited), level, after)
        // Bigger news talks over smaller talk.
        if (after <= 0f && (current == null || level > priority || level == priority && shown > 0.8f)) show(cue)
        else {
            if (queue.size >= 3) queue.removeAt(0)
            queue.add(cue)
        }
    }

    private fun mac(text: String, level: Int = 1, excited: Boolean = false, after: Float = 0f) =
        say(Voice.MAC, text, level, excited, after)
    private fun doc(text: String, level: Int = 1, excited: Boolean = false, after: Float = 0f) =
        say(Voice.DOC, text, level, excited, after)

    private fun show(cue: Cue) {
        current = cue.caption
        priority = cue.priority
        shown = 0f
        hold = 1.1f + cue.caption.text.length * 0.045f
    }

    /** Advances the captions. */
    fun tick(dt: Float) {
        shown += dt
        queue.forEach { it.wait -= dt }
        // Old news is not worth saying.
        queue.removeAll { it.wait < -4f }
        if (current != null && shown < hold) return
        val next = queue.firstOrNull { it.wait <= 0f }
        if (next != null) { queue.remove(next); show(next); return }
        if (current != null) { current = null; priority = 0; quiet = 1.2f + rng.nextFloat() * 2.5f }
        quiet -= dt
    }

    private val silent get() = current == null && queue.isEmpty() && quiet <= 0f

    private fun name(a: Actor) = "${a.role.name} #${a.player.number}"
    private fun num(a: Actor) = "#${a.player.number}"

    // ---- watching a live play ----

    fun watch(p: PlaySim, m: Match, dt: Float) {
        if (p !== play) begin(p, m)
        val was = phase
        phase = p.phase
        if (p.shoutTime > 0f && p.shout != shout) {
            shout = p.shout
            if (rng.nextFloat() < 0.35f) doc(pick("TRYING TO DRAW THEM OFF WITH THE HARD COUNT.",
                "LISTEN TO THAT CADENCE. HE WANTS A FREE FIVE.", "HE'S FISHING. LET'S SEE WHO BITES."), 1)
        }
        if (phase == Phase.PRE_SNAP) { preSnap(p, m, dt); return }
        if (was == Phase.PRE_SNAP && phase != Phase.OVER) {
            queue.clear()
            mac(pick("SNAP.", "HERE'S THE SNAP.", "HE TAKES IT.", "BALL'S IN PLAY.", "AND THEY'RE OFF.",
                "SNAPPED."), 2)
        }
        flashes(p)
        if (phase == Phase.DROPBACK) dropback(p)
        if (phase == Phase.PASS && !thrown) throwing(p)
        if (phase == Phase.CARRY) carrying(p, was)
        if (phase == Phase.OVER && was != Phase.OVER) finished(p, m)
        if (phase == Phase.OVER && silent && p.overTime > 1f) filler(m)
    }

    private fun begin(p: PlaySim, m: Match) {
        play = p
        phase = Phase.PRE_SNAP
        lastFlash = ""; lastFlashTime = 0f; setTime = 0f; readDone = false
        milestone = 0; pressured = false; thrown = false; receiver = null; handed = false; counted = false; shout = ""
        formation = ""
        called.clear()
        if (m.down == 4 && !m.awaitingConversion) mac(pick("FOURTH DOWN! DO THEY HAVE THE STOMACH FOR IT?",
            "IT'S FOURTH AND EVERYBODY'S STANDING UP!", "FOURTH DOWN. MY PALMS ARE SWEATING."), 2, true)
    }

    private fun preSnap(p: PlaySim, m: Match, dt: Float) {
        if (!p.isSet) { if (silent) filler(m); return }
        // Players flip through calls, so only talk about one they have settled on.
        val label = p.set.label
        if (label != formation) { formation = label; setTime = 0f }
        setTime += dt
        if (!readDone && setTime > 2.2f && current == null && queue.isEmpty()) {
            readDone = true
            read(p, m)
        } else if (silent) filler(m)
    }

    private fun read(p: PlaySim, m: Match) {
        val set = p.set.label
        val past = formations[set]
        if (past != null && past.plays >= 2 && rng.nextFloat() < 0.6f) {
            val avg = past.yards.toFloat() / past.plays
            doc(when {
                avg >= 7f -> "$set HAS BEEN GOOD TO $us: ${avg.roundToInt()} YARDS A SNAP. $them HASN'T SOLVED IT."
                avg <= 2.5f -> "$them HAS SNUFFED OUT $set ALL DAY. I'D LOOK ELSEWHERE."
                else -> "$set AGAIN. ${past.plays} TIMES NOW, ${past.yards} YARDS. SERVICEABLE."
            }, 1)
            return
        }
        when {
            m.awaitingConversion -> mac("GOING FOR TWO! NO GUTS, NO GRAVY!", 2, true)
            m.yardsToGo <= 2f -> doc(pick("SHORT YARDAGE. I EXPECT A RUN RIGHT UP THE MIDDLE.",
                "THIS IS A HANDOFF DOWN. UNLESS THEY'RE FEELING CUTE.",
                "PLAY ACTION WOULD EAT HERE. THE BOX IS HUNGRY."))
            m.down >= 3 && m.yardsToGo >= 8f -> doc(pick("LONG ONE. $them WILL SIT DEEP, SO WATCH UNDERNEATH.",
                "OBVIOUS PASSING DOWN. PROTECT THE QUARTERBACK FIRST.",
                "THEY NEED ${m.yardsToGo.roundToInt()}. A SCREEN WOULD SURPRISE SOME PEOPLE."))
            m.los >= 80f -> mac(pick("RED ZONE! I CAN SMELL THE PAINT IN THAT END ZONE!",
                "KNOCKING ON THE DOOR! KNOCK KNOCK!", "THE FIELD GETS SMALL DOWN HERE, FOLKS!"), 1, true)
            m.los <= 8f -> doc("BACKED UP AT THEIR OWN DOORSTEP. A SAFETY IS VERY MUCH ALIVE.")
            else -> doc(pick("$us SHOWS $set. WATCH THE ${p.run.label} OUT OF THIS.",
                "THEY'RE IN $set. THE SAFETIES WILL TELL YOU THE COVERAGE.",
                "$set HERE. I LIKE THE MATCHUP OUTSIDE.",
                "COUNT THE BOX. THAT TELLS YOU IF THE RUN IS ON.",
                "DON'T SLEEP ON THE TIGHT END OUT OF THIS LOOK."))
        }
    }

    /** The simulation already shouts the big moments; we elaborate. */
    private fun flashes(p: PlaySim) {
        val fresh = p.flashTime > 0f && (p.flash != lastFlash || p.flashTime > lastFlashTime)
        lastFlash = p.flash; lastFlashTime = p.flashTime
        // One call of each kind per play is plenty.
        if (!fresh || !called.add(p.flash)) return
        val who = p.carrier?.let { num(it) } ?: "HE"
        when (p.flash) {
            "SPIN MOVE!" -> mac(pick("$who SPINS OUT OF IT!", "SPIN CYCLE! $who IS DOING LAUNDRY!"), 3, true)
            "TRUCKED!" -> mac(pick("$who RAN HIM OVER!", "BEEP BEEP! THAT'S A DELIVERY TRUCK!"), 3, true)
            "HURDLED!" -> mac(pick("$who HURDLES HIM! GOODNESS!", "OVER THE TOP! THAT MAN HAS SPRINGS!"), 3, true)
            "STIFF ARM!" -> mac(pick("STIFF ARM! GET OFF ME!", "$who PUTS A HAND IN HIS FACE!"), 3, true)
            "BROKEN TACKLE" -> mac(pick("$who BREAKS IT!", "HE WON'T GO DOWN!", "BOUNCES OFF ONE!"), 3, true)
            "PANCAKE!" -> mac(pick("PANCAKE! BUTTER AND SYRUP!", "FLAT AS A FLAPJACK!", "ORDER UP! ONE PANCAKE!"), 2, true)
            "TIPPED!" -> mac(pick("TIPPED! IT'S UP FOR GRABS!", "GOT A FINGER ON IT!"), 3, true)
            "SWATTED!" -> mac(pick("SWATTED AWAY!", "NOT IN MY HOUSE!"), 3, true)
            "BATTED!" -> mac("BATTED AT THE LINE!", 3, true)
            "BIG HIT - BROKEN UP!" -> mac("OHHH! HE GOT SENT TO NEXT TUESDAY!", 3, true)
            "SPECTACULAR CATCH!" -> mac("ARE YOU KIDDING ME?! WHAT A CATCH!", 3, true)
            "OFF HIS HANDS" -> doc("OFF THE HANDS. THAT BALL IS STILL LIVE.", 3)
            "LATERAL!" -> mac("A LATERAL! WHAT IS THIS, RUGBY?!", 3, true)
            "PLAYER DOWN!" -> doc("SOMEBODY'S DOWN AND HE'S NOT GETTING UP.", 2)
            "LATE HIT!", "WAY TOO HARD!" -> doc("THAT WAS LATE. THAT WAS VERY LATE.", 3)
            "FREE PLAY!" -> mac("FREE PLAY! LET IT FLY!", 3, true)
        }
    }

    private fun dropback(p: PlaySim) {
        if (p.handOffPending && !handed) {
            handed = true
            mac(if (p.run.pitch) "TOSSES IT WIDE!" else pick("HANDS IT OFF.", "GIVES IT TO THE BACK.",
                "IN THE BELLY OF #${p.runningBack.player.number}."), 2)
        }
        if (!pressured && !p.isRunPlay && p.elapsed > 0.5f &&
            p.actors.any { !it.offense && it.free && it.foe == null && it.distanceTo(p.qb) < 3f }) {
            pressured = true
            mac(pick("HERE COMES THE HEAT!", "HE'S GOT COMPANY!", "THE POCKET IS CAVING!"), 2, true)
        }
    }

    private fun throwing(p: PlaySim) {
        thrown = true
        val q = p.qb
        val (x, y, _) = p.ball.landing()
        val target = p.receivers.minByOrNull { hypot(it.x - x, it.y - y) }
        receiver = target
        val deep = (x - p.los) / YARD > 18f
        val how = when {
            p.actors.any { !it.offense && it.upright && it.distanceTo(q) < 2.5f } -> "WITH A MAN IN HIS FACE,"
            abs(q.vy) > 2.5f -> "ON THE MOVE,"
            q.vx > 1f -> "STEPS INTO IT,"
            q.vx < -1f -> "OFF HIS BACK FOOT,"
            else -> pick("SETS HIS FEET,", "LOOKS, FIRES,", "LETS IT GO,")
        }
        val to = if (target == null || hypot(target.x - x, target.y - y) > 7f) "TO NOBODY IN PARTICULAR"
            else if (deep) "DEEP FOR ${num(target)}!" else "LOOKING FOR ${name(target)}."
        mac("$how $to", 2, deep)
    }

    private fun carrying(p: PlaySim, was: Phase) {
        val c = p.carrier ?: return
        if (was != Phase.CARRY && c.offense) {
            if (was == Phase.PASS) mac(pick("${num(c)} HAS IT!", "CAUGHT BY ${name(c)}!", "${num(c)} REELS IT IN!"), 3,
                (c.x - p.los) / YARD > 12f)
            else if (c === p.qb) mac(pick("HE TUCKS IT AND RUNS!", "THE QUARTERBACK TAKES OFF!"), 3, true)
        }
        if (!c.offense) return
        val gain = (c.x - p.los) / YARD
        if (milestone == 0 && gain >= 10f) {
            milestone = 1
            mac(pick("${num(c)} IS INTO THE SECOND LEVEL!", "ROOM TO RUN FOR ${num(c)}!"), 3, true)
        } else if (milestone == 1 && gain >= 22f) {
            milestone = 2
            mac(pick("HE'S LOOSE! HE IS LOOSE!", "GO ${num(c)} GO GO GO!", "NOBODY'S GONNA CATCH HIM, I THINK!"), 3, true)
        }
    }

    private fun finished(p: PlaySim, m: Match) {
        val r = p.result ?: return
        val gain = ((r.spot * YARD - p.los) / YARD).roundToInt()
        queue.clear()
        val c = p.carrier
        if (p.flag != null) {
            mac(pick("FLAG ON THE PLAY!", "LAUNDRY ON THE FIELD!", "HOLD THE PHONE, THERE'S A FLAG!"), 3)
            doc(if (p.flag?.foul == Foul.OFFSIDE) "SOMEBODY JUMPED. YOU HATE TO SEE IT. UNLESS YOU'RE $us."
                else pick("LET'S SEE WHO THEY GOT.", "THE OFFICIALS ARE EARNING THEIR CHECK.",
                    "THAT'S A DRIVE KILLER IF IT'S ON THE OFFENSE."), 2, after = 0.5f)
            return
        }
        if (r.end == PlayEnd.DEAD) return
        tally(p, r, gain)
        if (p.injury != null) doc("THEY'RE LOOKING AT #${p.injury?.number}. HOPE HE'S ALL RIGHT.", 2, after = 2f)
        when (r.end) {
            PlayEnd.TOUCHDOWN -> {
                mac(pick("TOUCHDOWN $us!!!", "HE'S IN! PUT IT ON THE BOARD!", "SIX POINTS! SOMEBODY HOLD MY SANDWICH!"), 4, true)
                doc(pick("WELL EXECUTED. I ALMOST SMILED.", "THAT'S HOW YOU DRAW IT UP.",
                    "$them HAD NO ANSWER THERE."), 2, after = 0.5f)
            }
            PlayEnd.INTERCEPTION -> {
                mac(pick("INTERCEPTED! OH NO!", "PICKED OFF!", "THAT'S A MEATBALL SUB, AND $them IS EATING!",
                    "HE THREW IT RIGHT TO THE WRONG SHIRT!"), 4, true)
                doc(pick("HE NEVER SAW THE DEFENDER.", "THAT BALL HAD NO BUSINESS BEING THROWN.",
                    "SOMEWHERE, A COACH JUST ATE HIS HEADSET.", "FOR THE RECORD, A MEATBALL SUB IS A BAD THROW. I LOOKED IT UP."), 2, after = 0.5f)
            }
            PlayEnd.FUMBLE -> {
                mac(pick("FUMBLE! THE BALL IS OUT!", "HE COUGHED IT UP!", "BUTTERFINGERS! EXTRA BUTTER!"), 4, true)
                doc("HIGH AND TIGHT. THEY TEACH IT IN PEE WEE.", 2, after = 0.5f)
            }
            PlayEnd.SAFETY -> mac("SAFETY! TWO POINTS THE HARD WAY!", 4, true)
            PlayEnd.SACK -> {
                mac(pick("SACKED!", "DOWN HE GOES!", "THEY BURIED HIM!", "HE GOT FOLDED LIKE A LAWN CHAIR!"), 3, true)
                doc(pick("A LOSS OF ${-gain}. THE BALL HAS TO COME OUT SOONER.", "THE PROTECTION BROKE DOWN.",
                    "THAT IS SACK NUMBER $sacks ON THE DAY."), 2, after = 0.4f)
            }
            PlayEnd.INCOMPLETE -> {
                mac(pick("INCOMPLETE.", "NO GOOD, FALLS TO THE TURF.", "CAN'T CONNECT.", "OFF THE MARK."), 3)
                if (attempts >= 4 && rng.nextFloat() < 0.5f) doc(passing(), 1, after = 0.3f)
            }
            else -> {
                val who = c?.let { num(it) } ?: "HE"
                when {
                    gain >= 20 -> mac("WHAT A PLAY! $gain YARDS FOR $who!", 3, true)
                    gain >= 8 -> mac(pick("A NICE CHUNK OF $gain.", "$who PICKS UP $gain.", "$gain MORE FOR $us."), 3)
                    gain > 0 -> mac(pick("GAIN OF $gain.", "$who GETS $gain.", "JUST $gain THERE."), 3)
                    gain == 0 -> mac("NOTHING DOING. NO GAIN.", 3)
                    else -> mac("STUFFED! LOSS OF ${-gain}!", 3, true)
                }
                if (r.spot >= m.firstDownAt - 0.05f) doc(pick("THAT MOVES THE CHAINS.", "FIRST DOWN, $us. CARRY ON.",
                    "AND A FRESH SET OF DOWNS."), 2, after = 0.4f)
                else if (gain <= 1) doc(pick("THE FRONT OF $them WON THAT ONE.",
                    "NO HOLE. NONE. NOT EVEN A SMALL ONE."), 2, after = 0.4f)
            }
        }
    }

    private fun tally(p: PlaySim, r: PlayResult, gain: Int) {
        if (counted) return
        counted = true
        if (r.end != PlayEnd.INTERCEPTION && r.end != PlayEnd.FUMBLE) {
            val t = formations.getOrPut(p.set.label) { Tally() }
            t.plays++; t.yards += gain
        }
        if (r.end == PlayEnd.SACK) { sacks++; return }
        val c = p.carrier
        fun line(a: Actor) = men.getOrPut(a.slot) { Line() }.also { labels[a.slot] = name(a) }
        if (thrown) {
            attempts++
            if (r.end == PlayEnd.INTERCEPTION) picks++
            else if (r.end != PlayEnd.INCOMPLETE && c != null && c.offense) {
                completions++; passYards += gain
                line(c).let { it.catches++; it.catchYards += gain }
            }
        } else if (c != null && c.offense) {
            rushes++; rushYards += gain
            line(c).let { it.carries++; it.rushYards += gain }
        }
    }

    private fun passing() = "THE $us PASSER IS $completions OF $attempts, $passYards YARDS" +
        (if (picks > 0) " AND $picks PICKED" else "") + ". THAT'S ${completions * 100 / maxOf(1, attempts)}%."

    /** Lulls: numbers, opinions and the occasional nonsense. */
    private fun filler(m: Match) {
        val lines = ArrayList<Pair<Voice, String>>()
        if (attempts >= 3) lines += Voice.DOC to passing()
        if (rushes >= 3) lines += Voice.DOC to "$us ON THE GROUND: $rushes CARRIES, $rushYards YARDS, " +
            "${(rushYards * 10f / rushes).roundToInt() / 10f} A POP."
        men.entries.maxByOrNull { it.value.catchYards }?.takeIf { it.value.catches >= 2 }?.let {
            lines += Voice.MAC to "${labels[it.key]} IS COOKING: ${it.value.catches} CATCHES, ${it.value.catchYards} YARDS!"
        }
        men.entries.maxByOrNull { it.value.rushYards }?.takeIf { it.value.rushYards >= 25 }?.let {
            lines += Voice.MAC to "${labels[it.key]} KEEPS CHURNING. ${it.value.rushYards} YARDS ON THE GROUND!"
        }
        val margin = m.playerScore - m.cpuScore
        lines += Voice.DOC to when {
            margin > 8 -> "$us IS IN CONTROL. NOW DON'T GET BORED."
            margin < -8 -> "$us NEEDS POINTS, AND SOON."
            else -> "ONE SCORE EITHER WAY. EVERY SNAP MATTERS."
        }
        play?.let { p ->
            val star = p.actors.filter { it.offense && it.player.stars > 0 && men[it.slot] == null && it.role != Role.QB }
                .randomOrNull(rng)
            if (star != null && m.quarter >= 2) lines += Voice.DOC to "I EXPECTED MORE FROM ${name(star)} BY NOW."
            val best = p.actors.filter { !it.offense && it.player.stars > 0 }.randomOrNull(rng)
            if (best != null) lines += Voice.MAC to "KEEP YOUR EYES ON $them ${name(best)}. THE MAN IS A PROBLEM!"
        }
        val chatter = listOf(
            Voice.MAC to "I ORDERED NACHOS IN THE FIRST QUARTER. STILL WAITING.",
            Voice.MAC to "THIS CROWD IS LOUDER THAN MY UNCLE AT A BUFFET!",
            Voice.MAC to "I LOVE FOOTBALL. I LOVE IT SO MUCH. ASK MY WIFE. SHE'S TIRED OF IT.",
            Voice.MAC to "SOMEBODY IN ROW TWO HAS A HOT DOG THE SIZE OF A PUNTER.",
            Voice.MAC to "BACK IN MY DAY WE TACKLED UPHILL. BOTH WAYS!",
            Voice.DOC to "GAMES ARE WON IN THE TRENCHES. ALSO ON THE SCOREBOARD.",
            Voice.DOC to "STATISTICALLY, THE TEAM WITH MORE POINTS TENDS TO WIN.",
            Voice.DOC to "I HAVE A CHART FOR THIS. IT IS A VERY GOOD CHART.",
            Voice.DOC to "MY PARTNER HAS MENTIONED NACHOS NINE TIMES. I'M TRACKING IT.",
            Voice.DOC to "WATCH THE GUARDS. NOBODY EVER WATCHES THE GUARDS.",
            Voice.DOC to "DISCIPLINE WINS. FLAGS LOSE. IT'S NOT COMPLICATED.",
            Voice.MAC to "IF YOU'RE JUST JOINING US, WHERE HAVE YOU BEEN?!",
        )
        val options = lines.filter { it.second !in recent }
        val (voice, text) = if (options.isNotEmpty() && rng.nextFloat() < 0.7f) options.random(rng)
            else chatter.filter { it.second !in recent }.ifEmpty { chatter }.random(rng)
        recent.add(text)
        while (recent.size > 80) recent.remove(recent.first())
        say(voice, text, 0, false, 0f)
    }

    // ---- everything off the field of play ----

    /** Call while the CPU has the ball. */
    fun idle(m: Match) { if (silent) filler(m) }

    fun drive(text: String) {
        queue.clear()
        when {
            "TOUCHDOWN" in text -> mac("$them FINDS THE END ZONE. UGH!", 4, true)
            "INTERCEPTED" in text -> mac("$us TAKES IT AWAY! SERVE THAT MEATBALL SUB!", 4, true)
            "FUMBLE" in text -> mac("$them PUTS IT ON THE GROUND! $us BALL!", 4, true)
            "SAFETY" in text -> mac("SAFETY! THE DEFENSE GETS TWO!", 4, true)
            "NO GOOD" in text || "MISSED" in text -> mac("$them MISSES THE KICK! HA!", 3, true)
            "IS GOOD" in text -> doc("$them SETTLES FOR THREE.", 2)
            "PUNTS" in text -> doc(pick("$them HAS TO PUNT. A FINE DEFENSIVE SERIES.", "THREE AND SOMETHING. OUT COMES THE PUNTER."), 2)
            "SACK" in text -> mac("$us GETS HOME! SACK!", 3, true)
            "FLAG" in text -> doc("A FLAG OVER THERE. SOMEBODY'S UNHAPPY.", 2)
            "CPU BALL" in text -> doc("$them TAKES OVER. LET'S SEE WHAT THE DEFENSE HAS.", 2)
        }
    }

    fun kickSetup(distance: Int, extra: Boolean) {
        queue.clear()
        if (extra) doc("THE EXTRA POINT. SHOULD BE ROUTINE. SHOULD.", 2)
        else if (distance >= 50) mac("FROM $distance YARDS?! HE'S GOT TO CRUSH IT!", 2, true)
        else doc("A $distance YARD TRY. WATCH THE ACCURACY WINDOW.", 2)
    }

    fun kickResult(good: Boolean) {
        queue.clear()
        if (good) mac(pick("IT'S GOOD!", "RIGHT DOWN THE PIPE!", "SPLITS 'EM!"), 4, true)
        else mac(pick("NO GOOD! HE SHANKED IT!", "WIDE! OH, HE'LL HEAR ABOUT THAT!",
            "THAT KICK IS STILL LOOKING FOR THE UPRIGHTS."), 4, true)
    }

    fun punt() { queue.clear(); doc("OUT COMES THE PUNT UNIT. FIELD POSITION FOOTBALL.", 3) }

    fun halftime(m: Match) {
        queue.clear()
        mac("THAT'S THE HALF! $us ${m.playerScore}, $them ${m.cpuScore}. SNACK TIME!", 4)
        if (attempts > 0) doc(passing(), 2, after = 0.5f)
    }

    fun over(m: Match) {
        queue.clear()
        if (m.playerScore > m.cpuScore) mac("$us WINS IT! WHAT A DAY! I'M HOARSE!", 4, true)
        else mac("$them TAKES IT. SOMEBODY CHECK ON OUR $us FANS.", 4)
        doc("FINAL NUMBERS: $passYards THROUGH THE AIR, $rushYards ON THE GROUND.", 2, after = 0.5f)
    }
}
