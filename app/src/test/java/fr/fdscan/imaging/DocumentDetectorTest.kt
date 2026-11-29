package fr.fdscan.imaging

import org.junit.Assert.assertEquals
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
}
