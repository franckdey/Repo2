package fr.fdscan.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencv.core.Point

/** Les coins détectés doivent toujours sortir dans l'ordre haut-gauche, haut-droit, bas-droit, bas-gauche. */
class DocumentDetectorTest {

    private val tl = Point(10.0, 12.0)
    private val tr = Point(90.0, 8.0)
    private val br = Point(95.0, 130.0)
    private val bl = Point(5.0, 125.0)

    @Test fun ordreQuelleQueSoitLentree() {
        val attendu = listOf(tl, tr, br, bl)
        for (entree in listOf(listOf(br, tl, bl, tr), listOf(bl, br, tr, tl), listOf(tr, bl, tl, br))) {
            assertEquals(attendu, DocumentDetector.order(entree))
        }
    }

    @Test fun feuilleTourneeA45Degres() {
        // Cas dégénéré : les sommes x+y ne départagent plus les coins, on doit quand même obtenir 4 points distincts.
        val losange = listOf(Point(50.0, 0.0), Point(100.0, 50.0), Point(50.0, 100.0), Point(0.0, 50.0))
        val r = DocumentDetector.order(losange.reversed())
        assertEquals(4, r.toSet().size)
        assertEquals(losange.toSet(), r.toSet())
    }

    /** Carte de distances d'une image 100 × 80 dont le seul bord visible est le rectangle (10,10)-(90,70). */
    private fun carteRectangle(): FloatArray {
        val w = 100; val h = 80
        return FloatArray(w * h) { i ->
            val x = i % w; val y = i / w
            val dx = minOf(kotlin.math.abs(x - 10), kotlin.math.abs(x - 90)).toFloat()
            val dy = minOf(kotlin.math.abs(y - 10), kotlin.math.abs(y - 70)).toFloat()
            val surV = if (y in 10..70) dx else Float.MAX_VALUE
            val surH = if (x in 10..90) dy else Float.MAX_VALUE
            minOf(surV, surH)
        }
    }

    @Test fun quadrilatereSurLeBordEstSoutenu() {
        val q = listOf(Point(10.0, 10.0), Point(90.0, 10.0), Point(90.0, 70.0), Point(10.0, 70.0))
        assertEquals(1.0, DocumentDetector.perimeterSupport(q, carteRectangle(), 100, 80), 1e-9)
    }

    @Test fun quadrilatereAuHasardEstRejete() {
        // Le cadre entier de l'image ne suit aucun bord : il ne doit pas être retenu.
        val q = listOf(Point(0.0, 0.0), Point(99.0, 0.0), Point(99.0, 79.0), Point(0.0, 79.0))
        val s = DocumentDetector.perimeterSupport(q, carteRectangle(), 100, 80)
        assertTrue("soutien $s", s < DocumentDetector.MIN_SUPPORT)
    }

    @Test fun surfaceDuQuadrilatere() {
        val q = listOf(Point(10.0, 10.0), Point(90.0, 10.0), Point(90.0, 70.0), Point(10.0, 70.0))
        assertEquals(4800.0, DocumentDetector.polyArea(q), 1e-9)
    }
}
