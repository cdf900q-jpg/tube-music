package ai.venice.core

import android.Manifest
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

abstract class VeniceActivity : ComponentActivity() {
    abstract val isMusic: Boolean

    var player by mutableStateOf<MediaController?>(null)
        private set
    var inPip by mutableStateOf(false)
        private set
    var fullscreen by mutableStateOf(false)
    /** True while the video screen is showing. */
    var watching = false

    private var future: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Yt.init()
        if (Build.VERSION.SDK_INT >= 33 && !isTv) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        setContent { App(this) }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        future = f
        f.addListener({ player = runCatching { if (f.isCancelled) null else f.get() }.getOrNull() }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        super.onStop()
        if (isTv && !isMusic) player?.pause()
        future?.let { MediaController.releaseFuture(it) }
        player = null
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!isMusic && watching && player?.isPlaying == true && Build.VERSION.SDK_INT >= 26) enterPip()
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) runCatching {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }
}
