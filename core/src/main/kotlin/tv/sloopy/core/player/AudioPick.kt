package tv.sloopy.core.player

/** One audio track as the player reports it, reduced to what the choice needs. */
data class AudioCandidate(
    val id: String,
    val supported: Boolean,
    /** ISO 639 code as the stream gives it ("en", "eng", "spa", "und", null). */
    val language: String?,
    val label: String?,
    val channels: Int,
    val bitrate: Int,
    /** Marked as audio description (for blind viewers) or commentary in the stream. */
    val description: Boolean = false,
    val commentary: Boolean = false,
    /** Marked as the main programme sound. */
    val main: Boolean = false,
)

/**
 * Which audio track to play when the viewer has not picked one. The player library's own
 * choice is usually right, but a stream can carry an audio-description or commentary track
 * ahead of the main one, or a stereo copy ahead of the 5.1, and the viewer's first clue is a
 * narrator or a quiet centre speaker. The order here: playable → not a side track → the box's
 * language (undetermined counts as neutral) → main flag → most channels → highest bitrate → the
 * stream's own order.
 */
object AudioPick {
    private val SIDE_WORDS = listOf("descri", "comment", "narrat", "visually impaired")

    private val THREE_TO_TWO = mapOf(
        "eng" to "en", "spa" to "es", "fra" to "fr", "fre" to "fr", "deu" to "de", "ger" to "de", "ita" to "it",
        "por" to "pt", "nld" to "nl", "dut" to "nl", "rus" to "ru", "ara" to "ar", "hin" to "hi", "jpn" to "ja",
        "kor" to "ko", "zho" to "zh", "chi" to "zh", "pol" to "pl", "tur" to "tr", "swe" to "sv", "nor" to "no",
        "dan" to "da", "fin" to "fi", "ell" to "el", "gre" to "el", "heb" to "he", "ces" to "cs", "cze" to "cs",
        "hun" to "hu", "ron" to "ro", "rum" to "ro", "ukr" to "uk", "vie" to "vi", "tha" to "th", "ind" to "id",
        "fil" to "tl", "tgl" to "tl", "cat" to "ca", "hrv" to "hr", "srp" to "sr", "slk" to "sk", "slv" to "sl",
        "bul" to "bg", "fas" to "fa", "per" to "fa", "urd" to "ur", "ben" to "bn", "tam" to "ta", "pan" to "pa",
    )

    /** "eng" → "en", "en-US" → "en", "und" / blank → null. */
    fun norm(lang: String?): String? {
        val l = lang?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        if (l.isEmpty() || l == "und" || l == "mul" || l == "zxx") return null
        return THREE_TO_TWO[l] ?: l
    }

    fun isSide(c: AudioCandidate): Boolean =
        c.description || c.commentary || (c.label?.lowercase()?.let { l -> SIDE_WORDS.any { it in l } } ?: false)

    /** 2 = the box's language, 1 = no language given, 0 = another language. */
    fun languageScore(trackLanguage: String?, boxLanguage: String?): Int {
        val t = norm(trackLanguage) ?: return 1
        val b = norm(boxLanguage) ?: return 1
        return if (t == b) 2 else 0
    }

    fun best(tracks: List<AudioCandidate>, boxLanguage: String?): AudioCandidate? {
        val pool = tracks.filter { it.supported }.ifEmpty { tracks }
        val order = compareBy<AudioCandidate>(
            { !isSide(it) },
            { languageScore(it.language, boxLanguage) },
            { it.main },
            { it.channels },
            { it.bitrate },
        )
        // maxWith keeps the first of equals, so the stream's own order breaks the last tie.
        return pool.maxWithOrNull(order)
    }
}
