package io.github.pixelgridiron.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.pixelgridiron.R

/** Team colors used to recolor the shared player sprites. */
class Team(val name: String, val short: String, val helmet: Int, val helmetShade: Int,
           val jersey: Int, val jerseyShade: Int, val pants: Int)

val HOME = Team("COMETS", "COM", 0xFFD39B3A.toInt(), 0xFF8A5A24.toInt(),
    0xFF4F74B8.toInt(), 0xFF2C3E6B.toInt(), 0xFFD2DAE3.toInt())
val AWAY = Team("BADGERS", "BAD", 0xFFD2DAE3.toInt(), 0xFF93A0B0.toInt(),
    0xFFC4483F.toInt(), 0xFF8F2F3D.toInt(), 0xFF443A50.toInt())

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
