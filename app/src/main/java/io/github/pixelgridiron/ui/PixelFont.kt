package io.github.pixelgridiron.ui

import android.graphics.Canvas
import android.graphics.Paint

/** A tiny 3x5 pixel font, so text stays crisp without shipping a font file. */
object PixelFont {
    // Five rows per glyph, each row is 3 bits written as a digit 0..7.
    private val glyphs: Map<Char, String> = mapOf(
        'A' to "25755", 'B' to "65656", 'C' to "34443", 'D' to "65556", 'E' to "74647",
        'F' to "74644", 'G' to "34553", 'H' to "55755", 'I' to "72227", 'J' to "11152",
        'K' to "55655", 'L' to "44447", 'N' to "65555", 'O' to "25552",
        'P' to "65644", 'Q' to "25563", 'R' to "65655", 'S' to "34216", 'T' to "72222",
        'U' to "55557", 'V' to "55552", 'X' to "55255", 'Y' to "55222",
        'Z' to "71247", '0' to "75557", '1' to "26227", '2' to "71747", '3' to "71317",
        '4' to "55711", '5' to "74717", '6' to "74757", '7' to "71122", '8' to "75757",
        '9' to "75717", '-' to "00700", ':' to "02020", '.' to "00002", '!' to "22202",
        '?' to "61202", ',' to "00024", '&' to "25256", '+' to "02720", '/' to "11244", '\'' to "22000",
        ',' to "00024", '<' to "12421", '>' to "42124", '%' to "51245", '(' to "24442", ')' to "21112",
        '"' to "55000",
    )

    // M and W need five columns to be readable.
    private val wide: Map<Char, IntArray> = mapOf(
        'M' to intArrayOf(17, 27, 21, 17, 17),
        'W' to intArrayOf(17, 17, 21, 27, 17),
        '#' to intArrayOf(10, 31, 10, 31, 10),
        '~' to intArrayOf(0, 9, 22, 0, 0),
    )

    private fun columns(ch: Char) = if (ch in wide) 5 else 3

    fun width(text: String, scale: Int = 1) =
        (text.uppercase().sumOf { columns(it) + 1 } - 1) * scale

    fun draw(c: Canvas, p: Paint, text: String, x: Int, y: Int, color: Int, scale: Int = 1) {
        p.color = color
        var cx = x
        for (ch in text.uppercase()) {
            val cols = columns(ch)
            val rows = wide[ch] ?: glyphs[ch]?.let { g -> IntArray(5) { g[it] - '0' } }
            rows?.forEachIndexed { row, bits ->
                for (col in 0 until cols) {
                    if (bits and (1 shl (cols - 1 - col)) != 0) {
                        val px = (cx + col * scale).toFloat()
                        val py = (y + row * scale).toFloat()
                        c.drawRect(px, py, px + scale, py + scale, p)
                    }
                }
            }
            cx += (cols + 1) * scale
        }
    }

    fun centered(c: Canvas, p: Paint, text: String, cx: Int, y: Int, color: Int, scale: Int = 1) {
        val x = cx - width(text, scale) / 2
        draw(c, p, text, x + scale, y + scale, 0xFF1D1922.toInt(), scale)
        draw(c, p, text, x, y, color, scale)
    }
}
