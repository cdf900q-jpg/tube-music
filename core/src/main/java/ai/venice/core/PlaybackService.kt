@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package ai.venice.core

import android.app.PendingIntent
import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException
import kotlin.concurrent.thread

private const val CHUNK = 10L * 1024 * 1024

/** YouTube slows down long requests, so files are asked for in pieces. */
private class ChunkedDataSource(private val upstream: DataSource) : DataSource {
    private lateinit var spec: DataSpec
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var chunkLeft = 0L
    private var chunked = false

    override fun addTransferListener(listener: TransferListener) = upstream.addTransferListener(listener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        chunked = dataSpec.uri.host?.endsWith("googlevideo.com") == true && dataSpec.uri.getQueryParameter("clen") != null
        if (!chunked) return upstream.open(dataSpec)
        val total = dataSpec.uri.getQueryParameter("clen")!!.toLong()
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else total - position
        openChunk()
        return remaining
    }

    private fun openChunk() {
        chunkLeft = minOf(CHUNK, remaining)
        upstream.open(spec.buildUpon().setPosition(position).setLength(chunkLeft).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!chunked) return upstream.read(buffer, offset, length)
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        if (chunkLeft <= 0) { upstream.close(); openChunk() }
        val n = upstream.read(buffer, offset, minOf(length.toLong(), chunkLeft).toInt())
        if (n == C.RESULT_END_OF_INPUT) throw IOException("Respuesta incompleta")
        position += n; remaining -= n; chunkLeft -= n
        return n
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() = upstream.close()
}

/** Plays videos whose picture and sound come in separate files. */
private class VeniceSourceFactory(private val base: DefaultMediaSourceFactory) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = apply { base.setDrmSessionManagerProvider(p) }
    override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = apply { base.setLoadErrorHandlingPolicy(p) }
    override fun getSupportedTypes() = base.supportedTypes
    override fun createMediaSource(item: MediaItem): MediaSource {
        val audio = item.mediaMetadata.extras?.getString("audioUrl")
        val video = base.createMediaSource(item)
        return if (audio.isNullOrEmpty()) video
        else MergingMediaSource(video, base.createMediaSource(MediaItem.fromUri(audio)))
    }
}

/** A queue entry. Without streamUrl the address is looked up when its turn comes. */
fun Item.toMediaItem(streamUrl: String = "", extra: Bundle = Bundle()): MediaItem {
    val uri = when {
        local.isNotEmpty() -> local
        streamUrl.isNotEmpty() -> streamUrl
        else -> "venice://audio?u=" + Uri.encode(url)
    }
    extra.putString("item", json().toString())
    return MediaItem.Builder()
        .setMediaId(url)
        .setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(Uri.parse(uri)).build())
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(author)
                .setArtworkUri(thumb.takeIf { it.isNotEmpty() }?.let { Uri.parse(sharp(it)) })
                .setExtras(extra).build()
        )
        .build()
}

fun MediaItem.toItem(): Item? =
    mediaMetadata.extras?.getString("item")?.let { Item.from(org.json.JSONObject(it)) }

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private var equalizer: Equalizer? = null
    private val main = Handler(Looper.getMainLooper())
    private var sponsors = emptyList<Pair<Double, Double>>()
    private var extending = false
    private var retried = ""

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "eq") applyEqualizer()
    }

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        val web = DefaultHttpDataSource.Factory().setUserAgent(BROWSER_UA).setAllowCrossProtocolRedirects(true)
        val chunked = DataSource.Factory { ChunkedDataSource(web.createDataSource()) }
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, chunked)) { spec ->
            if (spec.uri.scheme != "venice") spec
            else {
                val url = spec.uri.getQueryParameter("u")!!
                val d = try { Yt.detailsBlocking(url) } catch (e: Exception) { throw IOException(e.message, e) }
                if (d.audioUrl.isEmpty()) throw IOException("Sin audio disponible")
                spec.withUri(Uri.parse(d.audioUrl))
            }
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(VeniceSourceFactory(DefaultMediaSourceFactory(resolving)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(listener)
        val open = packageManager.getLaunchIntentForPackage(packageName)
        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { m ->
                        m.requestMetadata.mediaUri?.let { m.buildUpon().setUri(it).build() } ?: m
                    }.toMutableList()
                )
            })
            .apply {
                if (open != null) setSessionActivity(
                    PendingIntent.getActivity(this@PlaybackService, 0, open, PendingIntent.FLAG_IMMUTABLE)
                )
            }
            .build()
        Store.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        applyEqualizer()
        main.post(tick)
    }

    private fun applyEqualizer() {
        val preset = Store.equalizer
        runCatching {
            if (preset < 0) { equalizer?.enabled = false; return }
            val id = player.audioSessionId
            if (id == C.AUDIO_SESSION_ID_UNSET) return
            val eq = equalizer ?: Equalizer(0, id).also { equalizer = it }
            eq.usePreset(preset.toShort())
            eq.enabled = true
        }
    }

    private val listener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            equalizer?.release(); equalizer = null; applyEqualizer()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            sponsors = emptyList()
            val item = mediaItem?.toItem() ?: return
            Store.addHistory(item)
            val video = mediaItem.mediaMetadata.extras?.getBoolean("video") == true
            if (video && Store.sponsorBlock && item.local.isEmpty()) thread {
                val found = runCatching { Yt.sponsors(Yt.videoId(item.url)) }.getOrDefault(emptyList())
                main.post { if (player.currentMediaItem?.mediaId == item.url) sponsors = found }
            }
            if (!video) extendQueue(item)
        }

        // An address can expire mid-way: look it up again once.
        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId ?: return
            if (retried == id) return
            retried = id
            Yt.forget(id)
            player.prepare()
        }
    }

    /** Endless radio: when the last song starts, add similar ones. */
    private fun extendQueue(item: Item) {
        if (!Store.autoplay || extending || item.local.isNotEmpty()) return
        if (player.currentMediaItemIndex < player.mediaItemCount - 1 || player.repeatMode != Player.REPEAT_MODE_OFF) return
        extending = true
        thread {
            val related = runCatching { Yt.detailsBlocking(item.url).related }.getOrDefault(emptyList())
            main.post {
                extending = false
                if (session == null) return@post
                val have = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
                player.addMediaItems(related.filter { it.kind == Kind.VIDEO && it.url !in have && it.duration in 60..900 }
                    .take(10).map { it.toMediaItem() })
            }
        }
    }

    private var ticks = 0
    private val tick = object : Runnable {
        override fun run() {
            val sleep = Store.sleepAt
            if (sleep > 0 && System.currentTimeMillis() >= sleep) {
                player.pause()
                Store.sleepAt = 0
            }
            if (player.isPlaying) {
                val seconds = player.currentPosition / 1000.0
                sponsors.firstOrNull { seconds >= it.first && seconds < it.second - 1 }
                    ?.let { player.seekTo((it.second * 1000).toLong()) }
                val m = player.currentMediaItem
                if (++ticks % 10 == 0 && m?.mediaMetadata?.extras?.getBoolean("video") == true && player.duration > 0) {
                    val p = player.currentPosition
                    Store.setPosition(m.mediaId, if (p > 10_000 && p < player.duration - 15_000) p else 0)
                }
            }
            main.postDelayed(this, 500)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        Store.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        equalizer?.release()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }
}
