package ai.venice.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/** Keeps the app alive while something is downloading. */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val b = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("dl", "Descargas", NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, "dl")
        } else @Suppress("DEPRECATION") Notification.Builder(this)
        startForeground(7, b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Descargando…").build())
        return START_NOT_STICKY
    }
}

object Downloads {
    /** url -> percent, for the items in progress. */
    val progress = mutableStateMapOf<String, Int>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = Mutex()

    fun isDownloaded(url: String) = Store.list("downloads").any { it.url == url }

    fun start(context: Context, item: Item, video: Boolean) {
        val c = context.applicationContext
        if (item.url in progress) return
        if (isDownloaded(item.url)) return toast(c, "Ya está descargado")
        progress[item.url] = 0
        toast(c, "Descargando: ${item.title}")
        scope.launch {
            runCatching { c.startForegroundService(c) }
            queue.withLock {
                try {
                    val saved = withContext(Dispatchers.IO) { fetch(c, item, video) }
                    Store.save("downloads", listOf(saved) + Store.list("downloads"))
                    toast(c, "Descargado: ${item.title}")
                } catch (e: Exception) {
                    toast(c, "No se pudo descargar: ${e.message}")
                } finally {
                    progress.remove(item.url)
                    if (progress.isEmpty()) c.stopService(Intent(c, DownloadService::class.java))
                }
            }
        }
    }

    private fun Context.startForegroundService(c: Context) {
        val i = Intent(c, DownloadService::class.java)
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
    }

    private fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_SHORT).show()

    fun delete(c: Context, item: Item) {
        runCatching {
            val uri = Uri.parse(item.local)
            if (uri.scheme == "file") File(uri.path!!).delete() else c.contentResolver.delete(uri, null, null)
        }
        Store.save("downloads", Store.list("downloads").filter { it.url != item.url })
    }

    private suspend fun fetch(c: Context, item: Item, video: Boolean): Item {
        val d = Yt.details(item.url)
        val dir = File(c.cacheDir, "dl").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "out")
        val ext: String
        if (video) {
            val v = d.videos.filter { it.mp4 && it.height <= Store.quality }.maxByOrNull { it.height }
            if (v != null && d.m4aUrl.isNotEmpty()) {
                val vf = File(dir, "v"); val af = File(dir, "a")
                download(v.url, vf, item.url, 0, 80)
                download(d.m4aUrl, af, item.url, 80, 98)
                mux(vf, af, out)
            } else {
                val m = d.muxed?.takeIf { it.mp4 } ?: error("No hay formato MP4")
                download(m.url, out, item.url, 0, 100)
            }
            ext = "mp4"
        } else {
            download(d.m4aUrl.ifEmpty { error("No hay formato M4A") }, out, item.url, 0, 100)
            ext = "m4a"
        }
        val name = item.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80) + " [" + Yt.videoId(item.url) + "]." + ext
        val uri = publish(c, out, name, video)
        dir.deleteRecursively()
        return item.copy(local = uri.toString())
    }

    private fun download(url: String, file: File, key: String, from: Int, to: Int) {
        val total = Uri.parse(url).getQueryParameter("clen")?.toLong()
        var done = 0L
        file.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val req = okhttp3.Request.Builder().url(url).header("User-Agent", BROWSER_UA)
                if (total != null) req.header("Range", "bytes=$done-${minOf(total, done + 10_000_000) - 1}")
                http.newCall(req.build()).execute().use { r ->
                    if (!r.isSuccessful) error("Error ${r.code}")
                    val size = total ?: r.body!!.contentLength()
                    val input = r.body!!.byteStream()
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (size > 0) {
                            val p = from + ((to - from) * done / size).toInt()
                            if (progress[key] != p) progress[key] = p
                        }
                    }
                }
                if (total == null || done >= total) break
            }
        }
    }

    /** Joins a picture-only MP4 and an M4A without re-encoding. */
    private fun mux(video: File, audio: File, out: File) {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val inputs = listOf(video, audio).map { f ->
            val ex = MediaExtractor().apply { setDataSource(f.path) }
            ex.selectTrack(0)
            val format = ex.getTrackFormat(0)
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            Triple(ex, muxer.addTrack(format), maxOf(size, 4 * 1024 * 1024))
        }
        muxer.start()
        for ((ex, track, size) in inputs) {
            val buffer = ByteBuffer.allocate(size)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val n = ex.readSampleData(buffer, 0)
                if (n < 0) break
                info.set(0, n, ex.sampleTime,
                    if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(track, buffer, info)
                ex.advance()
            }
            ex.release()
        }
        muxer.stop()
        muxer.release()
    }

    private fun publish(c: Context, file: File, name: String, video: Boolean): Uri {
        val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        if (Build.VERSION.SDK_INT < 29) {
            val target = File(c.getExternalFilesDir(folder), name)
            file.copyTo(target, overwrite = true)
            return Uri.fromFile(target)
        }
        val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "audio/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Venice")
        }
        val uri = c.contentResolver.insert(collection, values) ?: error("No se pudo crear el archivo")
        c.contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        return uri
    }
}
