package dev.echo.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class IdleStandbyViewTest {
    @Test fun closingCanvasCancelsArtworkAndRestoresClockAccessibility() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val host = android.widget.FrameLayout(instrumentation.targetContext)
            val clock = IdleStandbyView(host.context)
            host.addView(clock)
            val page = EchoCanvas(host, night = true)
            try {
                page.open("<div>Canvas</div>")
                clock.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                val artwork = page.launchArtwork { kotlinx.coroutines.awaitCancellation() }
                assertTrue(artwork.isActive)
                page.close()
                assertTrue(artwork.isCancelled)
                assertEquals(1, host.childCount)
                assertSame(clock, host.getChildAt(0))
                assertEquals(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, clock.importantForAccessibility)
            } finally {
                page.close()
            }
        }
    }

    @Test fun wideMuralPreservesAllFourCornersAndFitsNonSquareArt() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = IdleStandbyView(instrumentation.targetContext)
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.BLUE)
            val paint = android.graphics.Paint().apply { color = Color.YELLOW }
            val art = Canvas(bitmap)
            for (x in listOf(0f, 90f)) for (y in listOf(0f, 90f)) art.drawRect(x, y, x+10, y+10, paint)
            val output = Bitmap.createBitmap(856, 396, Bitmap.Config.ARGB_8888)
            view.layout(0, 0, 856, 396)
            fun render(cover: Bitmap) {
                view.render(IdleStyle.MURAL, false, cover, "Track", "Artist", IdleSource.FAVORITES)
                view.draw(Canvas(output))
            }
            render(bitmap)
            for (x in listOf(475, 840)) for (y in listOf(15, 380)) assertEquals(Color.YELLOW, output.getPixel(x, y))
            render(Bitmap.createScaledBitmap(bitmap, 100, 50, false))
            assertEquals(Color.YELLOW, output.getPixel(475, 110))
            assertNotEquals(Color.BLUE, output.getPixel(650, 50))
        }
    }

    @Test fun wallpaperHasClockButNoMusicCaptionAndClearsWhenLocked() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = IdleStandbyView(instrumentation.targetContext)
            val cover = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            for ((w, h) in listOf(360 to 740, 740 to 360)) {
                view.layout(0, 0, w, h)
                val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                view.render(IdleStyle.WALLPAPER, false, cover, "Private", "Singer", IdleSource.FAVORITES)
                view.draw(Canvas(output))
                // Clock glyphs drift over the center. Detect the green fixture across the frame,
                // not the absolute brightness of a pixel that can also contain clock ink.
                val pixels = IntArray(w * h)
                fun greenPixels(): Int {
                    output.getPixels(pixels, 0, w, 0, 0, w, h)
                    return pixels.count { Color.green(it) > maxOf(Color.red(it), Color.blue(it)) + 20 }
                }
                assertTrue(greenPixels() > w * h / 4)
                val caption = view.contentDescription
                assertTrue(caption.isNotBlank())
                assertFalse(caption.contains("Private"))
                view.render(IdleStyle.CLOCK, false, null, "", "", IdleSource.FAVORITES)
                view.draw(Canvas(output))
                assertEquals(caption, view.contentDescription)
                assertEquals(0, greenPixels())
            }
        }
    }

    @Test fun bothPrivacyCutsDrawOnlyTheClockAndDropCaption() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val view = IdleStandbyView(instrumentation.targetContext)
            val cover = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            for ((w, h) in listOf(360 to 740, 740 to 360)) {
                view.layout(0, 0, w, h)
                val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                fun draw(style: IdleStyle, art: Bitmap?): Int {
                    view.render(style, false, art, "Private", "Singer", IdleSource.FAVORITES)
                    view.draw(Canvas(output))
                    return output.getPixel(if (w > h) w - h / 2 else w / 2, (h * .48f).toInt())
                }
                for (privacy in listOf(IdleStyle.CLOCK, IdleStyle.SLEEVE)) {
                    assertEquals(Color.RED, draw(IdleStyle.MURAL, cover))
                    assertTrue(view.contentDescription.contains("Private"))
                    assertNotEquals(Color.RED, draw(privacy, if (privacy == IdleStyle.CLOCK) cover else null))
                    assertFalse(view.contentDescription.contains("Private"))
                    assertFalse(cover.isRecycled)
                }
            }
        }
    }
}
