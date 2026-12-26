package ai.venice.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Walks the television screens with the arrows of a remote and draws them to ../shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvShotTest {
    private var screen: View? = null

    private fun settle(seconds: Int) = repeat(seconds * 10) {
        screen?.let { it.draw(Canvas(Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888))) }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    }

    private fun shot(a: VeniceActivity, name: String) {
        val v = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("../shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun press(a: VeniceActivity, vararg codes: Int) = codes.forEach {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, it))
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, it))
        settle(1)
    }

    private fun seed() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, PlaybackService::class.java))
        Store.init(app); Yt.init()
        val found = runBlocking { Yt.search("queen", "music_songs").items }
        found.take(5).reversed().forEach { Store.addHistory(it) }
        Store.list("history").forEach {
            Yt.cache[it.url] = System.currentTimeMillis() to Details(it, "", emptyList(), "", "", null, "",
                emptyList(), found.drop(5), likes = 420_000, subscribers = 11_200_000)
        }
    }

    private fun start(a: VeniceActivity) {
        check(a.isTv)
        screen = a.window.decorView
        // A television has no touch screen: without this nothing can take the focus
        val root = View::class.java.getMethod("getViewRootImpl").invoke(a.window.decorView)!!
        root.javaClass.getDeclaredMethod("ensureTouchMode", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(root, false)
        settle(14)
    }

    @Test fun tube() {
        seed()
        val a = Robolectric.buildActivity(TubeShot::class.java).setup().visible().windowFocusChanged(true).get()
        start(a)
        shot(a, "tv-tube-inicio")
        press(a, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT)
        shot(a, "tv-tube-mover")
        press(a, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT)
        shot(a, "tv-tube-menu")
        press(a, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER); settle(3)
        shot(a, "tv-tube-buscar")
        // Back home, then open the first video
        press(a, KeyEvent.KEYCODE_BACK); settle(3)
        press(a, KeyEvent.KEYCODE_DPAD_CENTER); settle(6)
        shot(a, "tv-tube-video")
    }

    @Test fun music() {
        seed()
        val a = Robolectric.buildActivity(MusicShot::class.java).setup().visible().windowFocusChanged(true).get()
        start(a)
        shot(a, "tv-music-inicio")
        press(a, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER); settle(8)
        shot(a, "tv-music-explorar")
    }
}
