package tv.sloopy.desktop

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*
import org.junit.Assume.assumeTrue
import tv.sloopy.data.Demo
import tv.sloopy.player.MpvPlayer

class DesktopTest {
    @Test fun guideClicksUseScrolledTimelineOnlyAfterChannelColumn() {
        val start = 10000L
        // At 2x density, a 300 dp channel column spans 600 pixels.
        assertNull(guideEpoch(599.9f, 600, 900, start, .5f))
        assertEquals(start + 1800, guideEpoch(600f, 600, 900, start, .5f))
        assertEquals(start + 3600, guideEpoch(1500f, 600, 900, start, .5f))
    }

    @Test fun searchStaysInsideSelectedGroup() {
        val visible = Demo.channels().take(2)
        assertSame(visible, filterChannels(visible, " "))
        assertEquals(visible.take(1), filterChannels(visible, " aPpLe "))
        assertEquals(visible.takeLast(1), filterChannels(visible, visible.last().number.toString()))
        assertTrue(filterChannels(visible, "Sintel").isEmpty())
    }

    @Test fun decodeLocalVideo() {
        val fixture = System.getenv("SLOOPY_VIDEO_FIXTURE")?.let(::File)
        assumeTrue("Set SLOOPY_VIDEO_FIXTURE to run native playback", fixture?.isFile == true)
        val playing = CountDownLatch(1)
        val player = MpvPlayer("SloopyTV Test") {
            if (it is MpvPlayer.Update.Props && it.playing && it.width > 0 && it.positionMs > 0) playing.countDown()
        }
        try {
            assertNull(player.unavailable)
            player.setViewSize(this, 640, 360)
            player.load(fixture!!.toURI().toString())
            assertTrue(playing.await(10, TimeUnit.SECONDS), "Playback failed")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (player.withFront { it == null } && System.nanoTime() < deadline) Thread.sleep(25)
            assertTrue(player.withFront { it != null }, "No decoded frame")
        } finally {
            player.release()
        }
    }
}
