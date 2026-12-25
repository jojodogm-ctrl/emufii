package eu.emufii.video

import android.app.Presentation
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class VideoEffectTest {
    @Test
    fun rendersScanlinesOnTheGpu() {
        assumeTrue(VideoSettings.supportsEffects)
        val effect = VideoEffect(VideoSettings(VideoScaling.Adaptive, VideoFilter.Scanlines, 100))
            .renderEffect(64f, 64f, 4, 4)
        assertNotNull(effect)
        val reader = ImageReader.newInstance(64, 64, PixelFormat.RGBA_8888, 2)
        val worker = HandlerThread("video-test").apply { start() }
        val renderer = HardwareRenderer()
        try {
            val available = CountDownLatch(1)
            reader.setOnImageAvailableListener({ available.countDown() }, Handler(worker.looper))
            val node = RenderNode("white-frame").apply {
                setPosition(0, 0, 64, 64)
                beginRecording().drawColor(Color.WHITE)
                endRecording()
                setRenderEffect(effect)
            }
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            assertTrue("No rendered frame", available.await(5, TimeUnit.SECONDS))
            requireNotNull(reader.acquireLatestImage()).use { image ->
                val plane = image.planes[0]
                fun red(y: Int) = plane.buffer.get(y * plane.rowStride + 8 * plane.pixelStride).toInt() and 255
                assertTrue("Scanline should darken the white frame", red(4) - red(15) >= 20)
            }
        } finally {
            renderer.destroy()
            reader.close()
            worker.quitSafely()
        }
    }

    @Test
    fun filtersFramesPostedToTheGameSurface() {
        assumeTrue(VideoSettings.supportsEffects)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val size = 160
        val reader = ImageReader.newInstance(size, size, PixelFormat.RGBA_8888, 3)
        val worker = HandlerThread("game-surface-test").apply { start() }
        val display = requireNotNull(context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
            "GameVideoTest", size, size, 160, reader.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION,
        ))
        lateinit var game: GameVideoSurface
        var presentation: Presentation? = null
        try {
            val available = Semaphore(0)
            reader.setOnImageAvailableListener({ available.release() }, Handler(worker.looper))
            val ready = CountDownLatch(1)
            instrumentation.runOnMainSync {
                val window = Presentation(context, display.display, android.R.style.Theme_Material_NoActionBar_Fullscreen)
                presentation = window
                game = GameVideoSurface(window.context, video = VideoSettings(filter = VideoFilter.Scanlines, filterStrength = 100))
                game.setBufferSize(8, 8)
                game.listen(object : GameVideoSurface.Listener {
                    override fun created(surface: Surface) = ready.countDown()
                })
                window.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
                window.setContentView(game)
                window.show()
                window.window?.setLayout(-1, -1)
            }
            assertTrue("Game surface did not start", ready.await(5, TimeUnit.SECONDS))
            assertTrue(game.hasEffects)
            assertTrue(game.drawPixels { it.drawColor(Color.WHITE) })
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            var filtered = false
            while (!filtered && System.nanoTime() < deadline) {
                if (!available.tryAcquire(200, TimeUnit.MILLISECONDS)) continue
                reader.acquireLatestImage()?.use { image ->
                    val plane = image.planes[0]
                    val rows = (size / 4 until size * 3 / 4).map { y ->
                        plane.buffer.get(y * plane.rowStride + size / 2 * plane.pixelStride).toInt() and 255
                    }
                    filtered = rows.max() >= 230 && rows.any { it in 125..205 }
                }
            }
            assertTrue("The posted game frame should contain visible scanlines", filtered)
        } finally {
            instrumentation.runOnMainSync { presentation?.dismiss() }
            display.release()
            reader.close()
            worker.quitSafely()
        }
    }

    @Test
    fun consoleSettingsInheritAndOverrideTheGlobalProfile() {
        val store = VideoPreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        val original = store.read()
        val global = VideoSettings(filter = VideoFilter.Lcd, border = VideoBorder.Black)
        val custom = VideoSettings(scaling = VideoScaling.Pixel, border = VideoBorder.Cabinet)
        try {
            store.inherit("DS")
            store.inherit("N64")
            store.save(global)
            assertEquals(global, store.read("DS"))
            store.save(custom, "DS")
            assertEquals(custom, store.read("DS"))
            assertEquals(global, store.read("N64"))
            store.inherit("DS")
            assertEquals(global, store.read("DS"))
        } finally {
            store.inherit("DS")
            store.save(original)
        }
    }

    @Test
    fun aGameCanInheritVideoAndDisableFrameGenerationIndependently() {
        val store = VideoPreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        val console = "test-frame-console"
        val game = "test-frame-game"
        val renamed = "renamed-frame-game"
        val global = store.frameGenerationOverride()
        val parent = VideoSettings(scaling = VideoScaling.Pixel)
        val custom = VideoSettings(filter = VideoFilter.Crt, border = VideoBorder.Graphite)
        try {
            store.saveFrameGeneration(null)
            assertEquals(FrameGeneration.Off, store.frameGeneration(console, game))
            store.saveFrameGeneration(FrameGeneration.X2)
            assertEquals(FrameGeneration.X2, store.frameGeneration(console, game))
            store.saveFrameGeneration(FrameGeneration.Off, console)
            assertEquals(FrameGeneration.Off, store.frameGeneration(console, game))
            store.saveFrameGeneration(null, console)
            assertEquals(FrameGeneration.X2, store.frameGeneration(console, game))

            store.save(parent, console)
            assertEquals(parent, store.read(console, game))
            store.save(custom, console, game)
            store.saveFrameGeneration(FrameGeneration.Off, console, game)
            assertEquals(custom, store.read(console, game))
            assertEquals(parent, store.read(console, "other"))
            store.adoptGame(console, game, renamed)
            assertEquals(custom, store.read(console, renamed))
            assertEquals(FrameGeneration.Off, store.frameGeneration(console, renamed))
            assertEquals(FrameGeneration.Off, store.frameGeneration(console, game))

            val changed = parent.copy(border = VideoBorder.Black)
            store.save(changed, console)
            store.inherit(console, game)
            assertEquals(changed, store.read(console, game))
            assertEquals(FrameGeneration.Off, store.frameGeneration(console, game))
            store.saveFrameGeneration(null, console, game)
            assertEquals(FrameGeneration.X2, store.frameGeneration(console, game))
        } finally {
            store.inherit(console, game)
            store.inherit(console, renamed)
            store.inherit(console)
            store.saveFrameGeneration(null, console, game)
            store.saveFrameGeneration(null, console, renamed)
            store.saveFrameGeneration(null, console)
            store.saveFrameGeneration(global)
        }
    }
}
