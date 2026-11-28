package tv.sloopy.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AudioPickTest {
    private fun t(id: String, lang: String? = "eng", ch: Int = 2, br: Int = 0, label: String? = null, desc: Boolean = false, comm: Boolean = false, main: Boolean = false, ok: Boolean = true) =
        AudioCandidate(id, ok, lang, label, ch, br, desc, comm, main)

    @Test fun most_channels_wins_in_the_same_language() {
        val b = AudioPick.best(listOf(t("stereo", ch = 2, br = 256_000), t("surround", ch = 6, br = 192_000)), "en")
        assertEquals("surround", b?.id)
    }

    @Test fun description_track_never_wins_by_default() {
        val b = AudioPick.best(listOf(t("ad", ch = 6, desc = true), t("main", ch = 2)), "en")
        assertEquals("main", b?.id)
    }

    @Test fun commentary_by_label_loses() {
        val b = AudioPick.best(listOf(t("c", ch = 6, label = "Commentary"), t("m", ch = 2, label = "English")), "en")
        assertEquals("m", b?.id)
    }

    @Test fun box_language_beats_channels() {
        val b = AudioPick.best(listOf(t("spa51", lang = "spa", ch = 6), t("eng20", lang = "eng", ch = 2)), "en")
        assertEquals("eng20", b?.id)
    }

    @Test fun spanish_box_gets_spanish() {
        val b = AudioPick.best(listOf(t("eng", lang = "eng", ch = 6), t("spa", lang = "spa", ch = 2)), "es")
        assertEquals("spa", b?.id)
    }

    @Test fun undetermined_language_is_neutral_not_foreign() {
        val b = AudioPick.best(listOf(t("und51", lang = "und", ch = 6), t("eng20", lang = "eng", ch = 2)), "en")
        assertEquals("eng20", b?.id, "a named match beats undetermined")
        val c = AudioPick.best(listOf(t("und51", lang = "und", ch = 6), t("fra20", lang = "fra", ch = 2)), "en")
        assertEquals("und51", c?.id, "undetermined beats another language")
    }

    @Test fun unsupported_tracks_are_skipped_when_any_is_playable() {
        val b = AudioPick.best(listOf(t("eac3", ch = 6, ok = false), t("aac", ch = 2)), "en")
        assertEquals("aac", b?.id)
    }

    @Test fun stream_order_breaks_a_full_tie() {
        val b = AudioPick.best(listOf(t("first"), t("second")), "en")
        assertEquals("first", b?.id)
    }

    @Test fun language_codes_normalise() {
        assertEquals("en", AudioPick.norm("eng"))
        assertEquals("en", AudioPick.norm("en-US"))
        assertEquals("es", AudioPick.norm("spa"))
        assertNull(AudioPick.norm("und"))
        assertNull(AudioPick.norm(null))
        assertEquals(2, AudioPick.languageScore("eng", "en"))
        assertEquals(0, AudioPick.languageScore("fra", "en"))
    }

    @Test fun empty_list_gives_nothing() { assertNull(AudioPick.best(emptyList(), "en")) }
}
