package fr.fdscan.data

import android.graphics.PointF
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ModelsTest {

    @Test fun quadPageEntiere() {
        val q = Quad.full(100, 200)
        assertEquals(listOf(0f to 0f, 100f to 0f, 100f to 200f, 0f to 200f), q.points().map { it.x to it.y })
    }

    @Test fun quadMisALechelle() {
        val q = Quad.full(100, 200).scaled(0.5f, 2f)
        assertEquals(listOf(0f to 0f, 50f to 0f, 50f to 400f, 0f to 400f), q.points().map { it.x to it.y })
    }

    @Test fun quadDepuisUneListe() {
        val pts = listOf(PointF(1f, 2f), PointF(3f, 4f), PointF(5f, 6f), PointF(7f, 8f))
        assertEquals(pts, Quad.fromList(pts).points())
    }

    @Test fun rotationTotaleModulo360() {
        fun page(auto: Int, user: Int) = ScanPage(
            original = File("o.jpg"), originalWidth = 10, originalHeight = 10, quad = Quad.full(10, 10),
            autoRotation = auto, userRotation = user, filter = PageFilter.ORIGINAL, warped = File("w.jpg"),
        )
        assertEquals(0, page(0, 0).rotation)
        assertEquals(90, page(270, 180).rotation)
        assertEquals(0, page(180, 180).rotation)
        assertEquals(270, page(0, 270).rotation)
    }

    @Test fun idDePageUnique() {
        fun page() = ScanPage(
            original = File("o.jpg"), originalWidth = 1, originalHeight = 1, quad = Quad.full(1, 1),
            autoRotation = 0, filter = PageFilter.ORIGINAL, warped = File("w.jpg"),
        )
        assertTrue(page().id != page().id)
    }

    private fun word(t: String) = OcrWord(t, RectF(0f, 0f, 0.1f, 0.1f), 0.9f)
    private fun line(vararg w: String) = OcrLine(w.joinToString(" "), RectF(), w.map(::word), 0.9f)

    @Test fun texteOcr() {
        val p = OcrPage(listOf(
            OcrBlock(listOf(line("Bonjour", "Marie"), line("Ligne", "deux"))),
            OcrBlock(listOf(line("Fin"))),
        ))
        assertEquals("Bonjour Marie\nLigne deux\n\nFin", p.plainText)
        assertEquals(5, p.wordCount)
        assertEquals(3, p.lines.size)
        assertFalse(p.isEmpty)
        assertTrue(OcrPage(emptyList()).isEmpty)
    }
}
