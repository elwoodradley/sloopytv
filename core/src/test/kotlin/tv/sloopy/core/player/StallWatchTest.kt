package tv.sloopy.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import tv.sloopy.core.player.StallWatch.Verdict

class StallWatchTest {
    private fun w() = StallWatch(bufferingMs = 10_000, frozenMs = 8_000)

    @Test fun buffering_for_the_period_is_a_stall_once_per_period() {
        val w = w()
        assertEquals(Verdict.OK, w.tick(0, buffering = true, playing = false, rendered = null))
        assertEquals(Verdict.OK, w.tick(8_000, true, false, null))
        assertEquals(Verdict.BUFFERING, w.tick(10_000, true, false, null))
        assertEquals(Verdict.OK, w.tick(12_000, true, false, null), "the clock restarts after a verdict")
        assertEquals(Verdict.BUFFERING, w.tick(20_000, true, false, null))
    }

    @Test fun a_break_in_buffering_restarts_the_clock() {
        val w = w()
        w.tick(0, true, false, null)
        w.tick(6_000, false, true, 10)
        assertEquals(Verdict.OK, w.tick(8_000, true, false, null))
        assertEquals(Verdict.OK, w.tick(16_000, true, false, null))
        assertEquals(Verdict.BUFFERING, w.tick(18_000, true, false, null))
    }

    @Test fun frames_that_stop_while_playing_are_a_frozen_picture() {
        val w = w()
        assertEquals(Verdict.OK, w.tick(0, false, true, 100))
        assertEquals(Verdict.OK, w.tick(2_000, false, true, 150))
        assertEquals(Verdict.OK, w.tick(4_000, false, true, 150))
        assertEquals(Verdict.OK, w.tick(8_000, false, true, 150))
        assertEquals(Verdict.FROZEN, w.tick(10_000, false, true, 150))
        assertEquals(Verdict.OK, w.tick(12_000, false, true, 150), "one verdict per period")
    }

    @Test fun moving_frames_are_fine_and_audio_only_is_never_frozen() {
        val w = w()
        for (t in 0..60_000L step 2_000) assertEquals(Verdict.OK, w.tick(t, false, true, t / 40))
        val r = w()
        for (t in 0..60_000L step 2_000) assertEquals(Verdict.OK, r.tick(t, false, true, null))
    }

    @Test fun a_paused_player_is_not_frozen() {
        val w = w()
        w.tick(0, false, true, 100)
        for (t in 2_000..30_000L step 2_000) assertEquals(Verdict.OK, w.tick(t, false, false, 100))
    }

    @Test fun reset_forgets_the_old_stream() {
        val w = w()
        w.tick(0, true, false, null)
        w.tick(8_000, true, false, null)
        w.reset()
        assertEquals(Verdict.OK, w.tick(10_000, true, false, null))
        assertEquals(Verdict.OK, w.tick(18_000, true, false, null))
        assertEquals(Verdict.BUFFERING, w.tick(20_000, true, false, null))
    }
}
