package tv.sloopy.record

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.Request
import tv.sloopy.SloopyApp
import tv.sloopy.TLog
import tv.sloopy.core.model.StreamContainer
import tv.sloopy.data.AndroidHttp
import tv.sloopy.data.ProviderKind
import java.io.File
import java.io.OutputStream

/**
 * Recording on the desktop: the same job as Android's RecordService (copy the channel's
 * transport stream to a file until the programme ends), run in the app's own process. Booked
 * recordings wait on a timer and are re-armed at every launch; they run while SloopyTV is open.
 * Each recording is its own connection to the provider.
 */
object Recorder {
    const val LEAD_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Long, Job>()
    private val timers = HashMap<Long, Job>()

    /** Default folder: ~/Videos/SloopyTV (the XDG videos folder when set). */
    fun defaultFolder(): File {
        val videos = runCatching {
            val p = ProcessBuilder("xdg-user-dir", "VIDEOS").redirectErrorStream(true).start()
            p.inputStream.bufferedReader().readText().trim().takeIf { p.waitFor() == 0 && it.isNotBlank() && it != System.getProperty("user.home") }
        }.getOrNull()
        return File(videos ?: (System.getProperty("user.home") + "/Videos"), "SloopyTV")
    }

    fun hasPending(): Boolean = synchronized(jobs) { jobs.values.any { it.isActive } || timers.values.any { it.isActive } }

    fun start(context: Context, id: Long) = synchronized(jobs) {
        if (jobs[id]?.isActive == true) return@synchronized
        timers.remove(id)?.cancel()
        val job = scope.launch { record(context, id) }
        jobs[id] = job
        job.invokeOnCompletion { synchronized(jobs) { jobs.remove(id, job) } }
    }

    fun stop(context: Context, id: Long) = synchronized(jobs) { jobs[id]?.cancel(); Unit }

    fun schedule(context: Context, id: Long, startEpoch: Long) = synchronized(jobs) {
        timers.remove(id)?.cancel()
        timers[id] = scope.launch {
            delay((startEpoch * 1000 - LEAD_MS - System.currentTimeMillis()).coerceAtLeast(0))
            synchronized(jobs) {
                if (timers.remove(id, coroutineContext[Job])) start(context, id)
            }
        }
    }

    fun unschedule(context: Context, id: Long) = synchronized(jobs) { timers.remove(id)?.cancel(); Unit }

    /** Arms every booked recording still ahead (the desktop has no alarm service to remember them). */
    fun rearm(context: Context) = scope.launch {
        val g = SloopyApp.graph(context)
        val now = System.currentTimeMillis() / 1000
        for (p in g.providers.providers.value) {
            for (r in g.db.recordings().all(p.id).first()) {
                if (r.status != "scheduled") continue
                when {
                    r.stopEpoch <= now -> g.db.recordings().upsert(r.copy(status = "failed", error = "SloopyTV was closed when it was due"))
                    else -> schedule(context, r.id, r.startEpoch)
                }
            }
        }
    }

    fun describeFolder(folder: String?): String {
        if (folder.isNullOrBlank()) return defaultFolder().path
        Smb.parse(folder)?.let { return "Network share " + Smb.describe(it) }
        return Uri.parse(folder).path ?: folder
    }

    fun openOutput(context: Context, folder: String?, name: String): Pair<Uri, OutputStream> {
        if (Smb.isSmb(folder)) { val (url, out) = Smb.openOutput(context, folder!!, name); return Uri.parse(url) to out }
        val base = if (!folder.isNullOrBlank() && folder.startsWith("file:")) File(Uri.parse(folder).path ?: "") else defaultFolder()
        base.mkdirs()
        val f = File(base, name)
        return Uri.fromFile(f) to f.outputStream()
    }

    fun delete(context: Context, uri: String?) {
        if (uri.isNullOrBlank()) return
        val u = Uri.parse(uri)
        runCatching {
            when (u.scheme) {
                "smb" -> Smb.delete(context, uri)
                else -> u.path?.let { File(it).delete() }
            }
        }
    }

    fun fileName(channel: String, title: String, startEpoch: Long): String {
        val t = java.time.Instant.ofEpochSecond(startEpoch).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm"))
        fun clean(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().take(60)
        return "${clean(channel)} - ${clean(title)} - $t.ts"
    }

    private suspend fun record(context: Context, id: Long) {
        val g = SloopyApp.graph(context)
        val dao = g.db.recordings()
        val r = dao.get(id) ?: return
        val provider = g.providers.get(r.providerId)
        val channel = runCatching { g.db.channels().byId(r.providerId, r.channelId) }.getOrNull()
        if (provider == null || channel == null) { dao.upsert(r.copy(status = "failed", error = "Channel is no longer in the list")); return }
        val url = channel.directUrl ?: if (provider.kind == ProviderKind.XTREAM) provider.xtream().liveUrl(channel.id, StreamContainer.TS) else null
        if (url == null) { dao.upsert(r.copy(status = "failed", error = "No stream for this channel")); return }
        if (url.contains(".m3u8", ignoreCase = true)) { dao.upsert(r.copy(status = "failed", error = "This channel is an HLS playlist; only transport streams can be recorded")); return }
        val folder = g.prefs.recordFolder.first()
        var bytes = 0L
        var uri: Uri? = null
        try {
            val (u, out) = openOutput(context, folder, fileName(channel.name, r.title, r.startEpoch))
            uri = u
            dao.upsert(r.copy(status = "recording", uri = u.toString()))
            out.use { sink ->
                AndroidHttp.client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("The provider answered HTTP ${resp.code}")
                    val input = resp.body?.byteStream() ?: throw java.io.IOException("Empty stream")
                    val buf = ByteArray(256 * 1024)
                    var lastWrite = System.currentTimeMillis()
                    while (System.currentTimeMillis() / 1000 < r.stopEpoch) {
                        kotlinx.coroutines.yield()
                        val n = input.read(buf); if (n < 0) break
                        sink.write(buf, 0, n); bytes += n
                        val now = System.currentTimeMillis()
                        if (now - lastWrite > 5_000) { lastWrite = now; dao.upsert(r.copy(status = "recording", uri = u.toString(), bytes = bytes)) }
                    }
                }
            }
            if (bytes == 0L) throw java.io.IOException("The stream ended without sending any video")
            val partial = System.currentTimeMillis() / 1000 < r.stopEpoch - 5
            dao.upsert(r.copy(status = "done", uri = u.toString(), bytes = bytes,
                error = if (partial) "Partial recording. The stream ended early." else null))
        } catch (e: kotlinx.coroutines.CancellationException) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                dao.upsert(r.copy(status = if (bytes > 0) "done" else "failed", uri = uri?.toString(), bytes = bytes, error = if (bytes > 0) null else "Stopped"))
            }
        } catch (e: Exception) {
            TLog.w { "recording failed: ${TLog.userMessage(e)}" }
            dao.upsert(r.copy(status = if (bytes > 0) "done" else "failed", uri = uri?.toString(), bytes = bytes, error = TLog.userMessage(e)))
        }
    }
}
