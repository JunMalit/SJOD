package io.github.pixelgridiron.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.pixelgridiron.R

/** Team colors used to recolor the shared player sprites. */
class Team(val name: String, val short: String, val helmet: Int, val helmetShade: Int,
           val jersey: Int, val jerseyShade: Int, val pants: Int)

/** helmet, jersey, pants for each club. */
private val COLORS = mapOf(
    "ARI" to Triple(0xF4F1E8, 0x97233F, 0xF4F1E8), "ATL" to Triple(0x1D1922, 0xA71930, 0xD2DAE3),
    "BAL" to Triple(0x1D1922, 0x241773, 0x9E7C0C), "BUF" to Triple(0xF4F1E8, 0x00338D, 0xC60C30),
    "CAR" to Triple(0xA5ACAF, 0x0085CA, 0x101820), "CHI" to Triple(0x0B162A, 0x0B162A, 0xC83803),
    "CIN" to Triple(0xFB4F14, 0x1D1922, 0xFB4F14), "CLE" to Triple(0xFF3C00, 0x4B2E20, 0xF4F1E8),
    "DAL" to Triple(0xA5ACAF, 0x003594, 0x869397), "DEN" to Triple(0x002244, 0xFB4F14, 0xF4F1E8),
    "DET" to Triple(0xB0B7BC, 0x0076B6, 0xB0B7BC), "GB" to Triple(0xFFB612, 0x203731, 0xFFB612),
    "HOU" to Triple(0x03202F, 0x03202F, 0xA71930), "IND" to Triple(0xF4F1E8, 0x002C5F, 0xF4F1E8),
    "JAX" to Triple(0x101820, 0x006778, 0xD7A22A), "KC" to Triple(0xE31837, 0xE31837, 0xF4F1E8),
    "LAC" to Triple(0xFFC20E, 0x0080C6, 0xFFC20E), "LAR" to Triple(0x003594, 0x003594, 0xFFD100),
    "LV" to Triple(0xA5ACAF, 0x1D1922, 0xA5ACAF), "MIA" to Triple(0xF4F1E8, 0x008E97, 0xFC4C02),
    "MIN" to Triple(0x4F2683, 0x4F2683, 0xFFC62F), "NE" to Triple(0xB0B7BC, 0x002244, 0xC60C30),
    "NO" to Triple(0xD3BC8D, 0x101820, 0xD3BC8D), "NYG" to Triple(0x0B2265, 0x0B2265, 0xA71930),
    "NYJ" to Triple(0x125740, 0x125740, 0xF4F1E8), "PHI" to Triple(0x004C54, 0x004C54, 0xA5ACAF),
    "PIT" to Triple(0x1D1922, 0x2A2A30, 0xFFB612), "SEA" to Triple(0x002244, 0x002244, 0x69BE28),
    "SF" to Triple(0xB3995D, 0xAA0000, 0xB3995D), "TB" to Triple(0x665C55, 0xD50A0A, 0x665C55),
    "TEN" to Triple(0x0C2340, 0x4B92DB, 0x0C2340), "WAS" to Triple(0x5A1414, 0x5A1414, 0xFFB612),
)

private fun shade(c: Int) = (c and 0xFEFEFE ushr 1) or 0xFF000000.toInt()

/** A club's uniform. [white] is the road version, for when the jerseys would be hard to tell apart. */
fun uniform(abbr: String, white: Boolean = false): Team {
    val (h, j, p) = COLORS[abbr] ?: COLORS.getValue("KC")
    val solid = 0xFF000000.toInt()
    val jersey = if (white) 0xFFF4F1E8.toInt() else solid or j
    return Team(abbr, abbr, solid or h, shade(h), jersey, if (white) solid or j else shade(j), solid or p)
}

/** True when two home jerseys look too much alike. */
fun clash(a: String, b: String): Boolean {
    val x = uniform(a).jersey
    val y = uniform(b).jersey
    fun gap(shift: Int) = kotlin.math.abs((x shr shift and 255) - (y shr shift and 255))
    return gap(16) + gap(8) + gap(0) < 130
}

var HOME = uniform("KC")
var AWAY = uniform("SF", true)

val REF = Team("REFEREES", "REF", 0xFF1D1922.toInt(), 0xFF1D1922.toInt(),
    0xFFF4F1E8.toInt(), 0xFF1D1922.toInt(), 0xFFF4F1E8.toInt())

/** first = frame index in res/drawable-nodpi/players.png, count = animation frames. */
enum class Pose(val first: Int, val count: Int = 1) {
    STAND(0), CROUCH(1), STAND_BALL(2), RUN(3, 6), RUN_BALL(9, 6), AIM(15), THROW(16),
    DOWN(17), DOWN_BALL(18), DIVE(19), KICK(20, 3)
}

/**
 * Player sprites from JordanTRS's sheet, one 34x34 cell per frame.
 * The sheet's placeholder colors are swapped for team colors at runtime.
 */
object Sprites {
    const val CELL = 34
    /** Pixel inside a cell that sits on the actor's field position. */
    const val ANCHOR_X = 17
    const val ANCHOR_Y = 25

    private lateinit var atlas: Bitmap
    private data class Key(val team: Team, val frame: Int, val mirrored: Boolean, val skin: Int, val cleat: Int)
    private val cache = HashMap<Key, Bitmap>()

    /** Skin and its shadow. */
    private val SKINS = intArrayOf(
        0xFFF1C7A5.toInt(), 0xFFB98670.toInt(), 0xFFE0AC85.toInt(), 0xFFA8745A.toInt(),
        0xFFC98A6B.toInt(), 0xFF8A5A45.toInt(), 0xFFA56D4B.toInt(), 0xFF744832.toInt(),
        0xFF83533A.toInt(), 0xFF573526.toInt(), 0xFF5E3A2A.toInt(), 0xFF3D251B.toInt(),
    )
    /** Black, white, red, gold, volt and ice. */
    private val CLEATS = intArrayOf(
        0xFF1D1922.toInt(), 0xFFF4F1E8.toInt(), 0xFFE0453A.toInt(),
        0xFFF0B63C.toInt(), 0xFFB6F23C.toInt(), 0xFF5FD8F2.toInt(),
    )

    fun load(res: Resources) {
        atlas = BitmapFactory.decodeResource(res, R.drawable.players,
            BitmapFactory.Options().apply { inScaled = false })
        cache.clear()
    }

    private fun darken(c: Int) = (c and 0xFEFEFE ushr 1) or 0xFF000000.toInt()

    /** Sprites face right; mirrored = true faces left. */
    fun get(team: Team, pose: Pose, mirrored: Boolean, step: Int = 0, skin: Int = 2, cleat: Int = 0): Bitmap {
        val frame = pose.first + step % pose.count
        return cache.getOrPut(Key(team, frame, mirrored, skin, cleat)) {
            val pixels = IntArray(CELL * CELL)
            atlas.getPixels(pixels, 0, CELL, frame * CELL, 0, CELL, CELL)
            val out = IntArray(CELL * CELL)
            for (i in pixels.indices) {
                val x = i % CELL
                val y = i / CELL
                out[y * CELL + if (mirrored) CELL - 1 - x else x] = when (pixels[i]) {
                    0xFFFF0000.toInt() -> team.helmet
                    0xFF800000.toInt() -> team.helmetShade
                    0xFF8080FF.toInt() -> team.jersey
                    0xFF00FF00.toInt() -> team.jersey
                    0xFF007F00.toInt(), 0xFF008000.toInt() -> team.jerseyShade
                    0xFFFF00FF.toInt() -> team.pants
                    0xFF800080.toInt() -> darken(team.pants)
                    0xFF0000FF.toInt() -> SKINS[skin * 2]
                    0xFF000080.toInt() -> SKINS[skin * 2 + 1]
                    0xFFFFFF00.toInt() -> CLEATS[cleat]
                    else -> pixels[i]
                }
            }
            Bitmap.createBitmap(out, CELL, CELL, Bitmap.Config.ARGB_8888)
        }
    }

    /** The ball on end, for the tumble after it gets knocked around. */
    val ballUpright: Bitmap by lazy {
        val pixels = IntArray(ball.width * ball.height)
        ball.getPixels(pixels, 0, ball.width, 0, 0, ball.width, ball.height)
        val out = IntArray(pixels.size)
        for (y in 0 until ball.height) for (x in 0 until ball.width)
            out[x * ball.height + (ball.height - 1 - y)] = pixels[y * ball.width + x]
        Bitmap.createBitmap(out, ball.height, ball.width, Bitmap.Config.ARGB_8888)
    }

    val ball: Bitmap by lazy {
        val art = listOf("..OOOOO..", ".OLLLLLO.", "OLLWWWLLO", "OLWLWLWLO", "OllLLLllO", ".OlllllO.", "..OOOOO..")
        val pixels = IntArray(9 * 7)
        art.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                pixels[y * 9 + x] = when (c) {
                    'O' -> 0xFF1D1922.toInt()
                    'L' -> 0xFF6B4532.toInt()
                    'l' -> 0xFF3E2A22.toInt()
                    'W' -> 0xFFF4F1E8.toInt()
                    else -> 0
                }
            }
        }
        Bitmap.createBitmap(pixels, 9, 7, Bitmap.Config.ARGB_8888)
    }
}
