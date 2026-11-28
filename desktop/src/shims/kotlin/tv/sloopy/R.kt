package tv.sloopy

/** The Android resource ids the shared source refers to, mapped to classpath files. */
object R {
    object font {
        const val big_shoulders_display = 0
        const val instrument_sans = 1
        const val geist_mono = 2
        val paths = listOf("font/big_shoulders_display.ttf", "font/instrument_sans.ttf", "font/geist_mono.ttf")
    }
    object drawable {
        const val stone_toad_mark = 0
        val paths = listOf("drawable/stone_toad_mark.png")
    }
}
