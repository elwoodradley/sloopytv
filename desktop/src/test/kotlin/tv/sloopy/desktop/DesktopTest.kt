package tv.sloopy.desktop

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*
import org.junit.Assume.assumeTrue
import tv.sloopy.data.Demo
import tv.sloopy.player.MpvPlayer
import tv.sloopy.player.cacheTarget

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

    @Test fun rewindStaysInsideTheCurrentRange() {
        val state = """{"seekable-ranges":[{"start":0,"end":10},{"start":15.5,"end":40}]}"""
        assertEquals(15500L, cacheTarget(state, 18.0, -10))
        assertEquals(20000L, cacheTarget(state, 30.0, -10))
        assertEquals(39000L, cacheTarget(state, 30.0, null))
        assertEquals(39500L, cacheTarget(state, 39.5, null))
        assertNull(cacheTarget(state, 12.0, -10))
        assertNull(cacheTarget(state, 0.0, -10))
        assertNull(cacheTarget("{}", 2.0, -10))
        assertNull(cacheTarget("unavailable", 2.0, null))
    }

    @Test fun guideClipsBothEdgesAndSkipsOffscreenShows() {
        assertEquals(Slot(0f, 40f), visibleSlot(100, 130, 100, 2f, 20f, 100f))
        assertEquals(Slot(40f, 60f), visibleSlot(130, 180, 100, 2f, 20f, 100f))
        assertNull(visibleSlot(160, 180, 100, 2f, 20f, 100f))
        assertNull(visibleSlot(60, 100, 100, 2f, 20f, 100f))
    }

    @Test fun savedLayoutSurvivesPartialUpdatesAndInvalidValues() {
        val file = kotlin.io.path.createTempFile().toFile()
        try {
            LayoutStore(file).save(mapOf("channels" to "false", "navWidth" to "220"))
            LayoutStore(file).save(mapOf("rewind" to "bad"))
            val layout = LayoutStore(file)
            assertFalse(layout.flag("channels", true))
            assertEquals(220, layout.int("navWidth", 180))
            assertEquals(50, layout.int("rewind", 50))
        } finally { file.delete() }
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
            val waitForBuffer = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            while (player.currentPosition < 1500 && System.nanoTime() < waitForBuffer) Thread.sleep(25)
            val before = player.currentPosition
            assertTrue(before >= 1500)
            assertTrue(player.jumpInCache(-10), "No seekable range")
            val waitForSeek = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (player.currentPosition >= before - 500 && System.nanoTime() < waitForSeek) Thread.sleep(25)
            assertTrue(player.currentPosition < before - 500, "Position did not move backwards")
        } finally {
            player.release()
        }
    }
}
