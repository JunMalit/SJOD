package io.github.pixelgridiron.engine

enum class NewsKind(val label: String) {
    INJURY("INJURY"), RETURN("RETURN"), TRADE("TRADE"), SIGNING("SIGNING"), DRAMA("DRAMA"),
    STAR("BIG GAME"), GROWTH("BREAKOUT"), COMEBACK("UNRETIRED"), GAME("FINAL"), DRAFT("DRAFT"), RETIRE("RETIRED")
}

/** One card on the headlines page. Lines are kept short enough for the pixel font. */
class Headline(val kind: NewsKind, val title: String, val body: String, val ours: Boolean = false) {
    var year = 1
    var week = 0
}

