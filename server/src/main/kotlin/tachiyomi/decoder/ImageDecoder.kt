package tachiyomi.decoder

import android.graphics.Bitmap
import android.graphics.Rect
import java.awt.image.BufferedImage
import java.io.IOException
import java.io.InputStream
import javax.imageio.ImageIO

/** Region decoder for APKs that assemble page tiles using Android graphics. */
class ImageDecoder private constructor(
    private var image: BufferedImage?,
) {
    val width = checkNotNull(image).width
    val height = checkNotNull(image).height

    fun decode(
        region: Rect = Rect(0, 0, width, height),
        sampleSize: Int = 1,
    ): Bitmap {
        val source = checkNotNull(image) { "ImageDecoder has been recycled" }
        require(sampleSize > 0)
        require(region.left in 0 until region.right && region.right <= width)
        require(region.top in 0 until region.bottom && region.bottom <= height)
        val w = (region.right - region.left - 1) / sampleSize + 1
        val h = (region.bottom - region.top - 1) / sampleSize + 1
        val result = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val graphics = result.createGraphics()
        try {
            graphics.drawImage(source, 0, 0, w, h, region.left, region.top, region.right, region.bottom, null)
        } finally {
            graphics.dispose()
        }
        return Bitmap(result)
    }

    fun recycle() {
        image?.flush()
        image = null
    }

    companion object {
        // ImageIO uses the embedded color profile. Keep original coordinates
        // for extension-supplied tile rectangles, including the outer border.
        @Suppress("UNUSED_PARAMETER")
        fun newInstance(
            stream: InputStream,
            cropBorders: Boolean = false,
            displayProfile: ByteArray? = null,
        ): ImageDecoder? =
            try {
                ImageIO.read(stream)?.let(::ImageDecoder)
            } catch (_: IOException) {
                null
            }
    }
}
