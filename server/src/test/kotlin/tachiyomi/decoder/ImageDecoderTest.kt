package tachiyomi.decoder

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ImageDecoderTest {
    @Test
    fun `decodes tiles into an Android canvas and releases the backing image`() {
        val original = BufferedImage(6, 4, BufferedImage.TYPE_INT_RGB)
        original.setRGB(3, 2, 0x123456)
        val bytes = ByteArrayOutputStream()
        ImageIO.write(original, "png", bytes)
        val decoder = assertNotNull(ImageDecoder.newInstance(bytes.toByteArray().inputStream()))
        assertEquals(6, decoder.width)
        assertEquals(4, decoder.height)
        assertEquals(3, decoder.decode(sampleSize = 2).width)
        val tile = decoder.decode(Rect(2, 1, 4, 3))
        val result = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        Canvas(result).drawBitmap(tile, null, Rect(0, 0, 2, 2), null)
        assertEquals(0xff123456.toInt(), result.image.getRGB(1, 1))
        decoder.recycle()
        assertFailsWith<IllegalStateException> { decoder.decode() }
        assertNull(ImageDecoder.newInstance(byteArrayOf(1, 2).inputStream()))
    }
}
