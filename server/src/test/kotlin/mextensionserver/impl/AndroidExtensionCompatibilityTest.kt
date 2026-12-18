package mextensionserver.impl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.os.LocaleList
import android.text.Html
import android.text.SpannableString
import android.text.util.Linkify
import androidx.preference.Preference
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AndroidExtensionCompatibilityTest {
    @Test
    fun `extension preference screens can register an action alongside settings`() {
        val action = Preference(null)
        action.setOnPreferenceClickListener { it === action }
        assertTrue(action.onPreferenceClickListener.onPreferenceClick(action))
    }

    @Test
    fun `locales and linked preference summaries are available to extensions`() {
        val locales = LocaleList.getDefault()
        assertEquals(1, locales.size())
        assertEquals(Locale.getDefault(), locales.get(0))
        val summary = SpannableString("https://example.org")
        Linkify.addLinks(summary, 1)
        assertEquals("https://example.org", summary.toString())
    }

    @Test
    fun `HTML with flags yields usable plain text`() {
        val text = Html.fromHtml("<b>A &amp; B</b>", 63)
        assertEquals("A & B", text.toString())
        assertEquals(5, text.length)
        assertEquals('&', text[2])
    }

    @Test
    fun `canvas restores clips and positions tiles using the supplied matrix`() {
        val pixels = intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt())
        val tile = Bitmap.createBitmap(pixels, 2, 1, Bitmap.Config.ARGB_8888)
        val target = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.save()
        canvas.clipRect(0f, 0f, 1f, 1f)
        canvas.drawBitmap(tile, 0f, 0f, null)
        canvas.restore()
        val matrix = Matrix()
        matrix.postTranslate(1f, 1f)
        canvas.drawBitmap(tile, matrix, null)
        assertEquals(pixels[0], target.getPixel(0, 0))
        assertEquals(0, target.getPixel(1, 0))
        assertEquals(pixels[1], target.getPixel(2, 1))
    }

    @Test
    fun `color matrix swaps red and blue without changing the source`() {
        val src = Bitmap.createBitmap(intArrayOf(0xff123456.toInt()), 1, 1, Bitmap.Config.ARGB_8888)
        val dst = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val swap =
            FloatArray(20).apply {
                this[2] = 1f
                this[6] = 1f
                this[10] = 1f
                this[18] = 1f
            }
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(swap)) }
        Canvas(dst).drawBitmap(src, Matrix(), paint)
        assertEquals(0xff563412.toInt(), dst.getPixel(0, 0))
        assertEquals(0xff123456.toInt(), src.getPixel(0, 0))
    }

    @Test
    fun `mutable image decoding honors offsets and native pixel channels`() {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(byteArrayOf(0x12, 0x34, 0x56, -1)))
        val output = ByteArrayOutputStream()
        output.write(5)
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        val data = output.toByteArray()
        val options = BitmapFactory.Options().apply { inMutable = true }
        val decoded = BitmapFactory.decodeByteArray(data, 1, data.size - 1, options)
        assertEquals(0xff123456.toInt(), decoded.getPixel(0, 0))
        val rect = Rect().apply { set(0, 1, 4, 6) }
        assertEquals(3.5f, rect.exactCenterY())
        val half = Bitmap.createBitmap(1, 1, Bitmap.Config.RGBA_F16)
        val raw = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder())
        raw
            .putShort(0x3c00)
            .putShort(0)
            .putShort(0)
            .putShort(0x3c00)
            .flip()
        half.copyPixelsFromBuffer(raw)
        assertEquals(0xffff0000.toInt(), half.getPixel(0, 0))
    }
}
