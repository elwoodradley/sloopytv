package tv.sloopy.desktop

import android.content.Context
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.test.*
import kotlinx.coroutines.*
import tv.sloopy.data.*
import tv.sloopy.data.db.SloopyDb

class GuideRefreshTest {
    private val now = Instant.now().epochSecond
    private val format = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(ZoneOffset.UTC)
    private fun timestamp(time: Long) = format.format(Instant.ofEpochSecond(time))
    private fun xml(title: String) = """
        <tv><channel id="station"><display-name>Station</display-name></channel>
        <programme channel="station" start="${timestamp(now - 600)}" stop="${timestamp(now + 600)}">
        <title>$title</title></programme></tv>
    """.trimIndent()

    @Volatile private var feed = xml("Original")
    private fun fixture(test: suspend (Catalog, ProviderRecord) -> Unit) = runBlocking {
        val root = kotlin.io.path.createTempDirectory("desktop-epg").toFile()
        val ctx = Context(root, root)
        val db = SloopyDb.open(ctx)
        val catalog = Catalog(db, ProviderStore(Vault(ctx)), Prefs(ctx))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { request ->
            val body = if (request.requestURI.path.endsWith("player_api.php")) {
                """{"epg_listings":[{"title":"TG9jYWw=","start_timestamp":${now - 60},"stop_timestamp":${now + 600}}]}"""
            } else feed
            val bytes = body.toByteArray()
            request.sendResponseHeaders(200, bytes.size.toLong())
            request.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val provider = ProviderRecord(root.name, ProviderKind.XTREAM, "Fixture", "http://127.0.0.1:${server.address.port}", "test", "test")
            test(catalog, provider)
        } finally {
            server.stop(0)
            db.close()
            root.deleteRecursively()
        }
    }

    @org.junit.Test(timeout = 15000)
    fun fallbackWritesChannelWithoutGuideId() = fixture { catalog, p ->
        val channels = Demo.channels().take(6).map { it.copy(providerId = p.id, epgId = null) }
        val keys = channels.map(::channelEpgKey)
        coroutineScope {
            channels.map { async { catalog.fetchChannelEpg(p, it) } }.awaitAll().forEach { assertEquals(1, it) }
        }
        assertEquals(6, catalog.nowPlaying(p.id, keys, now).size)
        assertEquals(6, catalog.programmesManyDirect(p.id, keys, now, now + 3600).size)
        assertEquals("Local", catalog.nowAndNext(p.id, keys.first(), now).single().title)
        assertEquals(1, catalog.fetchChannelEpg(p, channels.first()))
        assertEquals(6, catalog.programmeCount(p.id))
    }

    @Test fun missingPlaylistGuideDoesNotLeaveAnImportRunning() = fixture { catalog, p ->
        assertEquals(0, catalog.refreshEpg(p.copy(kind = ProviderKind.M3U), force = true))
        assertIs<RefreshState.Failed>(catalog.refresh.value)
    }

    @Test fun refreshPublishesNewListingsAndFinishes() = fixture { catalog, p ->
        assertEquals(1, catalog.refreshEpg(p, force = true))
        assertEquals("Original", catalog.nowAndNext(p.id, "station", now).single().title)
        feed = xml("Updated")
        assertEquals(1, catalog.refreshEpg(p, force = true))
        assertEquals("Updated", catalog.nowAndNext(p.id, "station", now).single().title)
        assertIs<RefreshState.Done>(catalog.refresh.value)
        feed = "<tv/>"
        assertFailsWith<java.io.IOException> { catalog.refreshEpg(p, force = true) }
        assertIs<RefreshState.Failed>(catalog.refresh.value)
        assertEquals("Updated", catalog.nowAndNext(p.id, "station", now).single().title)
        feed = xml("Restored")
        assertEquals(1, catalog.refreshEpg(p, force = true))
        assertEquals("Restored", catalog.nowAndNext(p.id, "station", now).single().title)
        assertIs<RefreshState.Done>(catalog.refresh.value)
    }
}
