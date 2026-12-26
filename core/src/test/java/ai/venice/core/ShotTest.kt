package ai.venice.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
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

class TubeShot : VeniceActivity() { override val isMusic = false }
class MusicShot : VeniceActivity() { override val isMusic = true }

/** Draws the screens to PNG files in ../shots so the look can be checked without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w392dp-h830dp-xhdpi")
class ShotTest {
    private var screen: View? = null

    private fun settle(seconds: Int) = repeat(seconds * 10) {
        screen?.let { it.draw(Canvas(Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888))) }
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    }

    private fun shot(a: VeniceActivity, name: String) {
        val v: View = a.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("../shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun tap(a: VeniceActivity, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, x, y, 0))
        settle(1)
    }

    /** Middle of tab i in the floating bar, where the selected tab is wider. */
    private fun tab(a: VeniceActivity, i: Int, selected: Int) {
        val d = a.resources.displayMetrics.density
        val w = a.window.decorView.width / d
        val weights = if (a.isMusic) MutableList(3) { 1f } else MutableList(4) { 1f }
        val slot = if (!a.isMusic && i >= 2) i + 1 else i
        weights[if (!a.isMusic && selected >= 2) selected + 1 else selected] = 1.7f
        val x = 28 + (w - 56) * (weights.take(slot).sum() + weights[slot] / 2) / weights.sum()
        tap(a, x * d, a.window.decorView.height - 44 * d)
    }

    private fun seed() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, PlaybackService::class.java))
        org.robolectric.shadows.ShadowLog.stream = System.out
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(app).logger(coil.util.DebugLogger()).build())
        Store.init(app); Yt.init()
        val songs = runBlocking { Yt.search("queen", "music_songs").items }
        songs.take(5).reversed().forEach { Store.addHistory(it) }
    }

    private fun run(a: VeniceActivity, prefix: String) {
        screen = a.window.decorView
        settle(12)
        shot(a, "$prefix-inicio")
        tab(a, 2, 0); settle(6); shot(a, "$prefix-biblioteca")
        tab(a, 1, 2); settle(6); shot(a, "$prefix-centro")
    }

    @Test fun homeStays() {
        seed()
        val a = Robolectric.buildActivity(MusicShot::class.java).setup().get()
        screen = a.window.decorView
        settle(12)
        val d = a.resources.displayMetrics.density
        val w = a.window.decorView.width.toFloat()
        // Scroll the home, open the search and come back
        val t = SystemClock.uptimeMillis()
        a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, w / 2, 600 * d, 0))
        for (i in 1..10) a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + i * 30L, MotionEvent.ACTION_MOVE, w / 2, (600 - i * 30) * d, 0))
        a.window.decorView.dispatchTouchEvent(MotionEvent.obtain(t, t + 600, MotionEvent.ACTION_UP, w / 2, 300 * d, 0))
        settle(8); shot(a, "home-before")
        tap(a, w - 77 * d, 31 * d); settle(4); shot(a, "home-away")
        a.onBackPressedDispatcher.onBackPressed(); settle(3); shot(a, "home-after")
    }

    @Test fun tube() {
        seed()
        // Video addresses are blocked from this computer, so the video page is drawn with stand-in details
        val items = Store.list("history")
        items.forEach {
            Yt.cache[it.url] = System.currentTimeMillis() to Details(it, "Descripción", emptyList(), "", "", null, "",
                emptyList(), items.drop(1), likes = 420_000, subscribers = 11_200_000)
        }
        val a = Robolectric.buildActivity(TubeShot::class.java).setup().get()
        screen = a.window.decorView
        settle(12)
        shot(a, "tube-inicio")
        val w = a.window.decorView.width.toFloat()
        val h = a.window.decorView.height.toFloat()
        tab(a, 1, 0); settle(10); shot(a, "tube-shorts")
        tab(a, 2, 1); settle(6); shot(a, "tube-tu")
        // The first picture of the history, whose stand-in details are ready
        tap(a, w / 5, 230 * a.resources.displayMetrics.density); settle(8); shot(a, "tube-video")
    }

    @Test fun music() { seed(); run(Robolectric.buildActivity(MusicShot::class.java).setup().get(), "music") }
}
