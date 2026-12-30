package io.github.pixelgridiron.engine

import kotlin.random.Random

enum class NewsKind(val label: String) {
    INJURY("INJURY"), RETURN("RETURN"), TRADE("TRADE"), SIGNING("SIGNING"), DRAMA("DRAMA"),
    STAR("BIG GAME"), GROWTH("BREAKOUT"), COMEBACK("UNRETIRED"), GAME("FINAL"), DRAFT("DRAFT"), RETIRE("RETIRED")
}

/** One card on the headlines page. Lines are kept short enough for the pixel font. */
class Headline(val kind: NewsKind, val title: String, val body: String, val ours: Boolean = false) {
    var year = 1
    var week = 0
}

/**
 * News from around the league. Odds are per week, so rare things stay rare:
 * an unretirement shows up about once in eight seasons.
 */
object LeagueWire {
    private class Man(val team: String, val number: Int, val role: Role) {
        override fun toString() = "$team $role #$number"
    }

    private fun man(not: String, rng: Random): Man {
        val t = League.teams.filter { it.abbr != not }.random(rng)
        val i = rng.nextInt(22)
        return Man(t.abbr, if (i < 11) t.offense[i] else t.defense[i - 11], Rosters.SLOTS[i])
    }

    fun week(us: String, week: Int, rng: Random): List<Headline> {
        val out = mutableListOf<Headline>()
        if (rng.nextFloat() < 0.45f) {
            val m = man(us, rng)
            val time = listOf("OUT 2 WEEKS", "OUT 4 TO 6 WEEKS", "WEEK TO WEEK", "WEEK TO WEEK",
                "DONE FOR THE YEAR").random(rng)
            out += Headline(NewsKind.INJURY, "$m GOES DOWN", "${m.team} SAYS HE IS $time.")
        }
        // The deadline passes after week nine.
        if (week < 9 && rng.nextFloat() < 0.06f) {
            val m = man(us, rng)
            val to = League.teams.map { it.abbr }.filter { it != us && it != m.team }.random(rng)
            val price = listOf("A 5TH ROUND PICK", "A 3RD ROUND PICK", "A 4TH AND A BACKUP", "A 2ND ROUND PICK").random(rng)
            out += Headline(NewsKind.TRADE, "${m.team} SENDS ${m.role} #${m.number} TO $to", "THE PRICE: $price.")
        }
        if (rng.nextFloat() < 0.12f) {
            val m = man(us, rng)
            out += Headline(NewsKind.SIGNING, "${m.team} SIGNS A VETERAN ${m.role}",
                listOf("A ONE YEAR PROVE IT DEAL.", "DEPTH FOR THE STRETCH RUN.", "HE WAS COACHING HIGH SCHOOL.").random(rng))
        }
        if (rng.nextFloat() < 0.06f) {
            val m = man(us, rng)
            val (title, body) = listOf(
                "$m SKIPS A MEETING" to "COACH CALLS IT AN INTERNAL MATTER.",
                "$m POSTS AT 3 AM" to "THE POST IS GONE. THE SCREENSHOTS ARE NOT.",
                "$m WANTS THE BALL MORE" to "HE MENTIONED IT SEVEN TIMES.",
                "$m FINED FOR CELEBRATION" to "HE SAYS IT WAS WORTH EVERY PENNY.",
                "$m OPENS A HOT SAUCE LINE" to "TEAMMATES REPORT IT IS NOT GOOD.",
            ).random(rng)
            out += Headline(NewsKind.DRAMA, title, body)
        }
        if (rng.nextFloat() < 0.007f) {
            val m = man(us, rng)
            out += Headline(NewsKind.COMEBACK, "A RETIRED ${m.role} IS BACK WITH ${m.team}",
                "HE SAYS THE COUCH WAS TOO COMFORTABLE.")
        }
        return out
    }
}
