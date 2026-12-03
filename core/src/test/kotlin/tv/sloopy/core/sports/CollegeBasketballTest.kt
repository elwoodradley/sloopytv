package tv.sloopy.core.sports

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollegeBasketballTest {
    @Test fun is_a_league_between_the_nba_and_the_nhl() {
        val i = Scores.LEAGUES.indexOf("mens-college-basketball")
        assertTrue(i > 0)
        assertEquals("nba", Scores.LEAGUES[i - 1])
        assertEquals("nhl", Scores.LEAGUES[i + 1])
        assertTrue("mens-college-basketball" in Scores.COLLEGE)
    }

    @Test fun names_and_package_word() {
        assertEquals("College basketball", Scores.leagueName("mens-college-basketball"))
        assertEquals("NCAAB", Scores.packageWord("mens-college-basketball"))
    }

    @Test fun college_rows_note_the_conference_record() {
        assertEquals("3-0 conf", Scores.noteLine("mens-college-basketball", mapOf("vsconf" to "3-0", "streak" to "W4")))
        assertEquals("W4", Scores.noteLine("mens-college-basketball", mapOf("streak" to "W4")))
        assertEquals("7-1", Scores.recordLine("mens-college-basketball", mapOf("overall" to "7-1", "wins" to "7", "losses" to "1")))
    }
}
