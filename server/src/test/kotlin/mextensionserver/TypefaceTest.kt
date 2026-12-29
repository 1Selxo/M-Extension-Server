package mextensionserver

import android.graphics.Typeface
import java.awt.Font
import java.awt.font.TextAttribute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TypefaceTest {
    @Test
    fun `supplementary characters stay together in a font that can draw them`() {
        val typeface = Typeface.DEFAULT
        val text = typeface.createWithFallback("A😀😀B").iterator
        text.setIndex(1)
        val emoji = text.getAttribute(TextAttribute.FONT) as Font
        assertTrue(emoji.canDisplay(0x1F600))
        assertEquals(1, text.getRunStart(TextAttribute.FONT))
        assertEquals(5, text.getRunLimit(TextAttribute.FONT))
        text.setIndex(5)
        assertSame(typeface.font, text.getAttribute(TextAttribute.FONT))
    }

    @Test
    fun `empty text has no font range`() {
        assertEquals(
            0,
            Typeface.DEFAULT
                .createWithFallback("")
                .iterator.endIndex,
        )
    }
}
