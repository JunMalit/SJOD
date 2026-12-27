package io.github.pixelgridiron.ui

import io.github.pixelgridiron.engine.Role
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import io.github.pixelgridiron.engine.Act
import io.github.pixelgridiron.engine.Actor
import io.github.pixelgridiron.engine.FIELD_WIDTH
import io.github.pixelgridiron.engine.Health
import io.github.pixelgridiron.engine.Flag
import io.github.pixelgridiron.engine.Kick
import io.github.pixelgridiron.engine.Match
import io.github.pixelgridiron.engine.Move
import io.github.pixelgridiron.engine.Phase
import io.github.pixelgridiron.engine.PlaySim
import io.github.pixelgridiron.engine.Tier
import kotlin.math.hypot
import kotlin.math.sin

const val OUTLINE = 0xFF1D1922.toInt()
const val CREAM = 0xFFF4F1E8.toInt()
const val GOLD = 0xFFF3D27A.toInt()
const val NAVY = 0xFF2C3E6B.toInt()
const val GREY = 0xFF93A0B0.toInt()
const val RED = 0xFFC4483F.toInt()
const val GREEN = 0xFF5BD15B.toInt()
const val FLAG_YELLOW = 0xFFFFE135.toInt()

/** Draws into a low resolution canvas that is later scaled up with hard pixel edges. */
class Renderer {
    val paint = Paint().apply { isAntiAlias = false }
    /** Bitmaps need their own paint: [fill] leaves its alpha behind, which made players see-through. */
    private val sprites = Paint().apply { isAntiAlias = false; isFilterBitmap = false }

    var width = 360
    val height = 200

    fun fill(c: Canvas, x: Int, y: Int, w: Int, h: Int, color: Int) {
        paint.color = color
        c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), paint)
    }

    fun panel(c: Canvas, x: Int, y: Int, w: Int, h: Int, color: Int = NAVY) {
        fill(c, x, y, w, h, OUTLINE)
        fill(c, x + 1, y + 1, w - 2, h - 2, color)
        fill(c, x + 1, y + 1, w - 2, 1, 0x40FFFFFF)
    }

    /** The offense attacks right to left. [camera] is the field x at the right edge of the screen. */
    fun screenX(x: Float, camera: Float) = width - Math.round((x - camera) * SCALE_X)
    private fun sx(x: Float, camera: Float) = screenX(x, camera)
    fun screenY(y: Float) = FIELD_TOP + Math.round(y * SCALE_Y)

    fun field(c: Canvas, camera: Float, los: Float?, firstDown: Float?) {
        fill(c, 0, 0, width, height, 0xFF2F5233.toInt())
        // Mowing stripes every five yards, end zones in team colors.
        var yard = -10
        while (yard < 110) {
            val x = sx(yard + 5f, camera)
            val color = when {
                yard < 0 -> HOME.jerseyShade
                yard >= 100 -> AWAY.jerseyShade
                (yard / 5).mod(2) == 0 -> 0xFF4F8A4B.toInt()
                else -> 0xFF477F46.toInt()
            }
            fill(c, x, FIELD_TOP, (5 * SCALE_X).toInt(), height - FIELD_TOP, color)
            yard += 5
        }
        for (line in 0..100 step 5) {
            val x = sx(line.toFloat(), camera)
            fill(c, x, FIELD_TOP, if (line == 0 || line == 100) 3 else 1, height - FIELD_TOP, 0xB0F4F1E8.toInt())
            if (line % 10 == 0 && line in 10..90) {
                val label = (if (line <= 50) line else 100 - line).toString()
                PixelFont.draw(c, paint, label, x - PixelFont.width(label, 2) / 2, FIELD_TOP + 14, 0xC0F4F1E8.toInt(), 2)
                PixelFont.draw(c, paint, label, x - PixelFont.width(label, 2) / 2, height - 24, 0xC0F4F1E8.toInt(), 2)
            }
        }
        for (mark in 1 until 100) {
            val x = sx(mark.toFloat(), camera)
            fill(c, x, screenY(FIELD_WIDTH * 0.36f), 1, 2, 0x90F4F1E8.toInt())
            fill(c, x, screenY(FIELD_WIDTH * 0.64f), 1, 2, 0x90F4F1E8.toInt())
        }
        // Midfield diamond.
        val mx = sx(50f, camera)
        val my = screenY(FIELD_WIDTH / 2)
        for (i in -18..18) {
            val half = (18 - kotlin.math.abs(i)) * 2
            fill(c, mx - half, my + i, half * 2, 1, 0x602C3E6B)
        }
        PixelFont.centered(c, paint, "SJOD", mx, my - 5, GOLD, 2)
        endZoneName(c, HOME.name, sx(-5f, camera))
        endZoneName(c, AWAY.name, sx(105f, camera))
        if (los != null) fill(c, sx(los, camera), FIELD_TOP, 1, height - FIELD_TOP, 0xFF4F74B8.toInt())
        if (firstDown != null && firstDown < 100f)
            fill(c, sx(firstDown, camera), FIELD_TOP, 1, height - FIELD_TOP, GOLD)
        crowd(c, camera)
    }

    private fun endZoneName(c: Canvas, name: String, x: Int) {
        name.forEachIndexed { i, ch ->
            PixelFont.centered(c, paint, ch.toString(), x, FIELD_TOP + 24 + i * 18, CREAM, 3)
        }
    }

    private fun crowd(c: Canvas, camera: Float) {
        fill(c, 0, 14, width, FIELD_TOP - 14, 0xFF3B3447.toInt())
        val shirts = intArrayOf(HOME.jersey, AWAY.jersey, CREAM, GOLD, GREY, HOME.jerseyShade)
        val offset = -Math.round(camera * SCALE_X * 0.5f)
        for (row in 0..2) {
            var i = offset.floorDiv(7) - 1
            while (i * 7 - offset < width) {
                val x = i * 7 - offset + row * 3
                val y = 17 + row * 7
                val h = (i * 73 + row * 31).mod(97)
                fill(c, x + 1, y, 3, 3, if (h % 3 == 0) 0xFF8C5A4A.toInt() else 0xFFECC0A0.toInt())
                fill(c, x, y + 3, 5, 3, shirts[h % shirts.size])
                i++
            }
        }
        fill(c, 0, FIELD_TOP - 3, width, 2, CREAM)
        fill(c, 0, FIELD_TOP - 1, width, 1, OUTLINE)
    }

    private fun sprite(c: Canvas, team: Team, a: Actor, sim: PlaySim, aiming: Boolean,
                       camera: Float, time: Float) {
        val speed = hypot(a.vx, a.vy)
        val preSnap = sim.phase == Phase.PRE_SNAP
        val moving = !preSnap && speed > 0.8f
        val hasBall = !sim.ball.inAir && sim.lateralTime <= 0f && a === (sim.carrier ?: sim.qb)
        // Each player breathes and celebrates on his own beat.
        val beat = time * 7f + System.identityHashCode(a) % 17
        val cheer = a.celebrating && !moving && sin(beat) > -0.2f
        val pose = when {
            // Writhing on the turf.
            a.hurt -> if (sin(time * 5f) > 0f) Pose.DOWN else Pose.DIVE
            a.act == Act.DIVE -> Pose.DIVE
            a.act == Act.DOWN -> if (hasBall) Pose.DOWN_BALL else if (a.pancaked || a.offense) Pose.DOWN else Pose.DIVE
            a.move == Move.STIFF_ARM -> Pose.THROW
            a.move == Move.TRUCK -> Pose.CROUCH
            a.throwPose > 0f -> Pose.THROW
            aiming && a === sim.qb -> Pose.AIM
            cheer -> Pose.AIM
            preSnap && (a.role == Role.OL || a.role == Role.DL) -> Pose.CROUCH
            a.foe != null -> if (sin(beat * 1.7f) > 0f) Pose.CROUCH else Pose.STAND
            moving || preSnap && speed > 0.3f -> if (hasBall) Pose.RUN_BALL else Pose.RUN
            else -> if (hasBall) Pose.STAND_BALL else Pose.STAND
        }
        var lift = 0
        if (a.act == Act.DIVE) lift = 2 + Math.round(a.actTime.coerceAtLeast(0f) * 10f)
        if (cheer) lift = Math.round(kotlin.math.abs(sin(beat)) * 4f)
        if (a.move == Move.HURDLE) lift = Math.round(sin(3.1416f * (a.moveTime / Move.HURDLE.seconds).coerceIn(0f, 1f)) * 10f)
        // A spin flips him back and forth.
        val right = if (a.move == Move.SPIN) (a.moveTime * 14f).toInt() % 2 == 0 else a.face > 0
        val x = sx(a.x, camera)
        val y = screenY(a.y)
        fill(c, x - 4, y - 1, 9, 2, 0x50000000)
        val art = Sprites.get(team, pose, right, (a.stride * 2.6f).toInt(), a.player.skin, a.player.cleat)
        // Tight ends are built a size up, anchored at the feet.
        val size = if (a.role == Role.TE) 1.12f else 1f
        val left = x - Sprites.ANCHOR_X * size
        val top = y - Sprites.ANCHOR_Y * size - lift
        box.set(left, top, left + Sprites.CELL * size, top + Sprites.CELL * size)
        c.drawBitmap(art, null, box, sprites)
    }

    private val box = RectF()
    /** Which side of each man his number sat on last frame, so they don't flicker. */
    private val numberSide = IntArray(32) { -1 }

    /** A small jersey number beside every man, moved around to stay out of the way. */
    private fun numbers(c: Canvas, sim: PlaySim, camera: Float, time: Float) {
        val placed = ArrayList<IntArray>()
        val bodies = sim.actors.map { intArrayOf(sx(it.x, camera) - 4, screenY(it.y) - 15, 9, 16) }
        fun overlap(a: IntArray, b: IntArray): Int {
            val w = minOf(a[0] + a[2], b[0] + b[2]) - maxOf(a[0], b[0])
            val h = minOf(a[1] + a[3], b[1] + b[3]) - maxOf(a[1], b[1])
            return if (w > 0 && h > 0) w * h else 0
        }
        // The men you are watching get first pick of the space.
        val order = sim.actors.indices.sortedBy {
            val a = sim.actors[it]
            if (a === sim.carrier || a in sim.receivers) 0 else 1
        }
        for (i in order) {
            val a = sim.actors[i]
            val x = sx(a.x, camera)
            val y = screenY(a.y)
            if (x < -10 || x > width + 10) continue
            val text = a.player.number.toString()
            val w = PixelFont.width(text)
            val below = intArrayOf(x - w / 2, y + 3)
            val above = intArrayOf(x - w / 2, y - if (a.role == Role.TE) 25 else 23)
            val spots = arrayOf(below, above, intArrayOf(x + 7, y - 9), intArrayOf(x - 7 - w, y - 9),
                intArrayOf(x + 6, y + 2), intArrayOf(x - 6 - w, y + 2))
            var best = 0
            var bestCost = Int.MAX_VALUE
            spots.forEachIndexed { n, p ->
                val r = intArrayOf(p[0] - 1, p[1] - 1, w + 2, 7)
                var cost = n * 2
                placed.forEach { cost += overlap(r, it) * 6 }
                bodies.forEachIndexed { j, b -> if (j != i) cost += overlap(r, b) }
                if (p[1] + 5 > height || p[1] < FIELD_TOP - 8) cost += 500
                if (n == numberSide[i]) cost -= 9
                if (cost < bestCost) { bestCost = cost; best = n }
            }
            numberSide[i] = best
            val (nx, ny) = spots[best]
            placed.add(intArrayOf(nx - 1, ny - 1, w + 2, 7))
            val news = sim.news.firstOrNull { it.slot == a.slot }
            val flash = news != null && news.good && sim.overTime < FLASH && (time * 8).toInt() % 2 == 0
            when {
                flash -> number(c, text, nx, ny, Tier.STAR, time)
                sim.rosters.zoneState(a.slot).active && a.player.zone != null -> electric(c, text, nx, ny, time)
                else -> number(c, text, nx, ny, a.player.tier, time)
            }
        }
    }

    /** In The Zone: bright gold that crackles. */
    private fun electric(c: Canvas, text: String, x: Int, y: Int, time: Float) {
        val w = PixelFont.width(text)
        fill(c, x - 2, y - 2, w + 4, 9, 0xD0FFD21E.toInt())
        PixelFont.draw(c, paint, text, x, y, OUTLINE, 1)
        val beat = (time * 14f).toInt()
        for (i in 0..3) {
            val along = (beat * 5 + i * 7).mod(w + 4)
            val px = x - 2 + along
            val py = if (i % 2 == 0) y - 3 - (beat + i) % 2 else y + 7 + (beat + i) % 2
            fill(c, px, py, 1, 1, if ((beat + i) % 3 == 0) 0xFF8FE9FF.toInt() else CREAM)
        }
    }

    /** "1/3" over X factors: briefly before the snap, and when it changes. */
    private fun trackers(c: Canvas, sim: PlaySim, camera: Float, time: Float, showAll: Boolean) {
        for (a in sim.actors) {
            val zone = a.player.zone ?: continue
            val news = sim.news.firstOrNull { it.slot == a.slot }
            val state = sim.rosters.zoneState(a.slot)
            val text = when {
                sim.phase == Phase.OVER -> if (news != null && sim.overTime < POP) news.text else continue
                sim.phase == Phase.PRE_SNAP && showAll && !state.active -> "${state.progress}/${zone.goal}"
                else -> continue
            }
            val color = if (news?.good == false) GREY else GOLD
            val rise = if (news != null) (sim.overTime * 6f).toInt().coerceAtMost(4) else 0
            PixelFont.centered(c, paint, text, sx(a.x, camera), screenY(a.y) - 24 - rise, color, 1)
        }
    }

    /** Regulars are faint white, stars glow, X factors are black on gold. */
    fun number(c: Canvas, text: String, x: Int, y: Int, tier: Tier, time: Float) {
        fun put(dx: Int, dy: Int, color: Int) = PixelFont.draw(c, paint, text, x + dx, y + dy, color, 1)
        fun glow(color: Int) { put(-1, 0, color); put(1, 0, color); put(0, -1, color); put(0, 1, color) }
        when (tier) {
            Tier.NORMAL -> { put(1, 1, 0x40000000); put(0, 0, 0x99FFFFFF.toInt()) }
            Tier.STAR -> { glow(0x80FFD21E.toInt()); put(0, 0, 0xEBFFFFFF.toInt()) }
            Tier.XFACTOR -> { glow(0xE6FFD21E.toInt()); put(0, 0, 0xFF000000.toInt()) }
        }
    }

    /** Red: hurt. Yellow: back but limited. Green: toughed it out. */
    fun cross(c: Canvas, x: Int, y: Int, health: Health) {
        val color = when (health) {
            Health.OUT -> RED
            Health.LIMITED -> FLAG_YELLOW
            Health.BACK -> GREEN
            Health.FINE -> return
        }
        fill(c, x - 2, y - 4, 5, 9, OUTLINE)
        fill(c, x - 4, y - 2, 9, 5, OUTLINE)
        fill(c, x - 1, y - 3, 3, 7, color)
        fill(c, x - 3, y - 1, 7, 3, color)
    }

    /** Hurt players watch from the sideline, and crosses mark anyone who has been hurt. */
    private fun injuries(c: Canvas, sim: PlaySim, offense: Team, defense: Team, camera: Float) {
        var benched = 0
        for (slot in sim.actors.indices) {
            // The man lying on the field isn't on the bench yet.
            if (sim.rosters.health(slot) != Health.OUT || sim.injury?.slot == slot) continue
            val x = sx(sim.los - 4f - benched++ * 3f, camera)
            val y = screenY(0f) - 1
            c.drawBitmap(Sprites.get(if (slot < 11) offense else defense, Pose.STAND, slot < 11),
                (x - Sprites.ANCHOR_X).toFloat(), (y - Sprites.ANCHOR_Y).toFloat(), sprites)
            cross(c, x, y - 24, Health.OUT)
        }
        for (a in sim.actors) {
            val health = when {
                a.hurt -> Health.OUT
                // A substitute is healthy.
                sim.rosters.health(a.slot) == Health.OUT || sim.injury?.slot == a.slot -> Health.FINE
                else -> sim.rosters.health(a.slot)
            }
            cross(c, sx(a.x, camera), screenY(a.y) - if (a.hurt) 18 else 26, health)
        }
    }

    private fun ring(c: Canvas, x: Int, y: Int, color: Int) {
        fill(c, x - 5, y - 4, 11, 1, color)
        fill(c, x - 5, y + 3, 11, 1, color)
        fill(c, x - 8, y - 2, 3, 1, color); fill(c, x - 8, y - 1, 1, 3, color); fill(c, x - 8, y + 1, 3, 1, color)
        fill(c, x + 6, y - 2, 3, 1, color); fill(c, x + 8, y - 1, 1, 3, color); fill(c, x + 6, y + 1, 3, 1, color)
    }

    /** aim is the target point in field coordinates while the player is dragging. */
    fun play(c: Canvas, sim: PlaySim, offense: Team, defense: Team, camera: Float,
             aim: Pair<Float, Float>?, time: Float, preview: Pair<Float, Float>? = null,
             tracker: Boolean = false) {
        val eligible = sim.phase == Phase.PRE_SNAP || sim.phase == Phase.DROPBACK || sim.phase == Phase.PASS
        if (eligible) for (r in sim.receivers) ring(c, sx(r.x, camera), screenY(r.y), CREAM)
        sim.carrier?.let { ring(c, sx(it.x, camera), screenY(it.y), GOLD) }

        if (sim.phase == Phase.PRE_SNAP) for (r in sim.receivers) {
            var fx = r.x
            var fy = r.y
            for ((tx, ty) in r.route) {
                val steps = (hypot(tx - fx, ty - fy) / 1.5f).toInt()
                for (i in 1..steps) {
                    val px = fx + (tx - fx) * i / steps
                    val py = fy + (ty - fy) * i / steps
                    fill(c, sx(px, camera), screenY(py), 2, 1, GOLD)
                }
                fx = tx; fy = ty
            }
        }

        for (a in sim.actors.sortedBy { it.y }) sprite(c, if (a.offense) offense else defense, a, sim, aim != null, camera, time)

        numbers(c, sim, camera, time)
        trackers(c, sim, camera, time, tracker)
        injuries(c, sim, offense, defense, camera)
        sim.flag?.let { flag(c, it, sim.flagAge, camera) }

        if (aim != null && sim.isBackward(aim.first)) {
            PixelFont.centered(c, paint, "SCRAMBLE", sx(sim.qb.x, camera), screenY(sim.qb.y) - 32, GOLD, 1)
        } else if (aim != null || preview != null) {
            val (tx, ty) = aim ?: preview!!
            val dist = hypot(tx - sim.qb.x, ty - sim.qb.y)
            val peak = sim.flightPeak(dist)
            // Only the first part of the arc gets brighter dots, so reading the landing spot takes skill.
            for (i in 1..14) {
                val p = i / 16f
                val x = sx(sim.qb.x + (tx - sim.qb.x) * p, camera)
                val h = peak * 4f * p * (1f - p)
                val y = screenY(sim.qb.y + (ty - sim.qb.y) * p) - Math.round(h * SCALE_Y * 1.6f) - 8
                fill(c, x - 1, y - 1, 3, 3, OUTLINE)
                fill(c, x, y, 1, 1, if (i < 9) CREAM else GREY)
            }
        }

        val to = sim.carrier
        if (sim.lateralTime > 0f && to != null) {
            val p = 1f - sim.lateralTime / PlaySim.LATERAL_SECONDS
            val x = sx(sim.lateralFrom.first + (to.x - sim.lateralFrom.first) * p, camera)
            val y = screenY(sim.lateralFrom.second + (to.y - sim.lateralFrom.second) * p)
            c.drawBitmap(Sprites.ball, (x - 4).toFloat(), (y - 12 - Math.round(sin(3.1416f * p) * 5f)).toFloat(), sprites)
        }
        if (sim.ball.inAir) {
            val x = sx(sim.ball.x, camera)
            val y = screenY(sim.ball.y)
            fill(c, x - 2, y - 1, 5, 2, 0x60000000)
            // Chest high at about the middle of a standing player.
            val lift = Math.round(sim.ball.height * SCALE_Y * 1.6f) + 4
            val tumbling = sim.ball.tipped && (sim.ball.spin * 2).toInt() % 2 == 1
            val art = if (tumbling) Sprites.ballUpright else Sprites.ball
            c.drawBitmap(art, (x - art.width / 2).toFloat(), (y - lift - art.height / 2).toFloat(), sprites)
        }
    }

    private fun disc(c: Canvas, cx: Int, cy: Int, r: Int, color: Int) {
        for (dy in -r..r) {
            val half = kotlin.math.sqrt((r * r - dy * dy).toFloat()).toInt()
            fill(c, cx - half, cy + dy, half * 2 + 1, 1, color)
        }
    }

    /** The skill move stick. [dx], [dy] is how far the thumb has pushed it. */
    fun joystick(c: Canvas, cx: Int, cy: Int, dx: Int, dy: Int, ready: Boolean, held: Float) {
        disc(c, cx, cy, JOY_RADIUS, 0x901D1922.toInt())
        disc(c, cx, cy, JOY_RADIUS - 2, 0x902C3E6B.toInt())
        // Arrow ticks for the three flicks.
        val tick = 0xC0F4F1E8.toInt()
        for (i in 0..2) {
            fill(c, cx - JOY_RADIUS + 4 + i, cy - i, 1, i * 2 + 1, tick)
            fill(c, cx + JOY_RADIUS - 4 - i, cy - i, 1, i * 2 + 1, tick)
            fill(c, cx - i, cy - JOY_RADIUS + 4 + i, i * 2 + 1, 1, tick)
            fill(c, cx - i, cy + JOY_RADIUS - 4 - i, i * 2 + 1, 1, tick)
        }
        disc(c, cx + dx, cy + dy, 9, OUTLINE)
        disc(c, cx + dx, cy + dy, 8, if (ready) GOLD else GREY)
        fill(c, cx + dx - 4, cy + dy - 5, 6, 1, 0x80FFFFFF.toInt())
        // Fills up while holding for a lateral.
        if (held > 0f) fill(c, cx + dx - 6, cy + dy - 1, Math.round(13 * held.coerceAtMost(1f)), 3, OUTLINE)
    }

    /** The yellow flag arcs in from the sideline and stays where it lands. */
    private fun flag(c: Canvas, f: Flag, age: Float, camera: Float) {
        val p = (age / 0.6f).coerceAtMost(1f)
        val x = sx(f.x + (1f - p) * 9f, camera)
        val y = screenY(f.y + (FIELD_WIDTH - f.y) * (1f - p)) - Math.round(120f * p * (1f - p))
        fill(c, x - 3, y - 3, 7, 5, OUTLINE)
        fill(c, x - 2, y - 2, 5, 3, FLAG_YELLOW)
        fill(c, x + 2, y - 1, 1, 1, CREAM)
        if (p < 1f) fill(c, x + 3, y - 3, 3, 2, FLAG_YELLOW)
    }

    /** The referee's explanation, shown a moment after the play. */
    fun referee(c: Canvas, line1: String, line2: String, line3: String) {
        val w = 250
        val left = (width - w) / 2
        panel(c, left, 74, w, 46, OUTLINE)
        fill(c, left + 2, 76, w - 4, 2, FLAG_YELLOW)
        c.drawBitmap(Sprites.get(REF, Pose.AIM, false), (left + 2).toFloat(), 80f, sprites)
        val mid = width / 2 + 14
        PixelFont.centered(c, paint, line1, mid, 82, FLAG_YELLOW, if (PixelFont.width(line1, 2) < w - 50) 2 else 1)
        PixelFont.centered(c, paint, line2, mid, 96, CREAM, 1)
        PixelFont.centered(c, paint, line3, mid, 108, GOLD, 1)
    }

    fun confetti(c: Canvas, time: Float) {
        val colors = intArrayOf(GOLD, CREAM, HOME.jersey, FLAG_YELLOW, RED)
        for (i in 0..90) {
            val x = ((i * 67) % width + sin(time * 3f + i) * 8f).toInt()
            val y = ((time * (40 + i % 7 * 9) + i * 41) % height).toInt()
            fill(c, x, y, 2, 2 + i % 2, colors[i % colors.size])
        }
    }

    private fun clockText(m: Match): String {
        if (m.isOvertime) return "OT"
        val s = kotlin.math.ceil(m.clock).toInt()
        return "Q${m.quarter} ${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    fun scoreboard(c: Canvas, m: Match, playerScore: Int = m.playerScore, cpuScore: Int = m.cpuScore,
                   time: String = clockText(m), right: String = "") {
        fill(c, 0, 0, width, 14, OUTLINE)
        fill(c, 2, 2, 4, 10, HOME.jersey)
        PixelFont.draw(c, paint, "${HOME.short} $playerScore", 9, 2, CREAM, 2)
        fill(c, 62, 2, 4, 10, AWAY.jersey)
        PixelFont.draw(c, paint, "${AWAY.short} $cpuScore", 69, 2, CREAM, 2)
        PixelFont.centered(c, paint, time, width / 2, 2, GOLD, 2)
        PixelFont.draw(c, paint, right, width - 22 - PixelFont.width(right, 2), 2, CREAM, 2)
    }

    fun kick(c: Canvas, kick: Kick, title: String) {
        fill(c, 0, 0, width, height, 0xFF9CC3EA.toInt())
        fill(c, 0, 90, width, height - 90, 0xFF4F8A4B.toInt())
        for (i in 0..5) fill(c, 0, 96 + i * i * 4 + i * 3, width, 1, 0x70F4F1E8)
        val cx = width / 2
        // Goalposts.
        fill(c, cx - 2, 70, 4, 34, GOLD)
        fill(c, cx - 36, 68, 73, 3, GOLD)
        fill(c, cx - 36, 24, 3, 46, GOLD)
        fill(c, cx + 34, 24, 3, 46, GOLD)

        val flying = kick.stage == Kick.Stage.FLIGHT || kick.stage == Kick.Stage.DONE
        if (flying) {
            val p = kick.flight
            val reach = (kick.power / kick.needed).coerceAtMost(1.15f)
            val endX = cx + kick.aim / kick.window * 34f
            val endY = 170f - 124f * reach
            val x = cx + (endX - cx) * p
            val y = 170f + (endY - 170f) * p - 40f * p * (1 - p)
            c.drawBitmap(Sprites.ball, x - 4, y - 3, sprites)
        } else {
            c.drawBitmap(Sprites.ball, (cx - 4).toFloat(), 166f, sprites)
        }
        val step = if (flying) (kick.flight * 8).toInt().coerceAtMost(2) else 0
        c.drawBitmap(Sprites.get(HOME, Pose.KICK, false, step), cx - 34f, 146f, sprites)

        // Aim arrow and power meter.
        val ax = cx + Math.round(kick.aim * 60)
        fill(c, cx - 62, 182, 125, 5, OUTLINE)
        val w = Math.round(kick.window * 60)
        fill(c, cx - w, 183, w * 2 + 1, 3, 0xFF93C46A.toInt())
        fill(c, ax - 1, 178, 3, 12, CREAM)
        val mx = width - 24
        fill(c, mx, 70, 10, 102, OUTLINE)
        val level = Math.round(kick.power * 100)
        fill(c, mx + 1, 171 - level, 8, level, if (kick.power >= kick.needed) 0xFF93C46A.toInt() else 0xFFC4483F.toInt())
        fill(c, mx - 3, 171 - Math.round(kick.needed * 100), 16, 1, CREAM)

        PixelFont.centered(c, paint, title, cx, 6, CREAM, 2)
        val hint = when (kick.stage) {
            Kick.Stage.AIM -> "TAP TO SET AIM"
            Kick.Stage.POWER -> "TAP TO SET POWER"
            else -> ""
        }
        PixelFont.centered(c, paint, hint, cx, 192, CREAM, 1)
        if (kick.stage == Kick.Stage.DONE)
            PixelFont.centered(c, paint, if (kick.good) "IT'S GOOD!" else "NO GOOD", cx, 110, GOLD, 4)
    }

    companion object {
        const val JOY_RADIUS = 24
        const val SCALE_X = 8f
        const val FLASH = 1.2f
        const val POP = 2.2f
        const val SCALE_Y = 2.85f
        const val FIELD_TOP = 45
    }
}
