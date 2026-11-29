package fr.fdscan.ocr

import android.graphics.Bitmap
import android.graphics.RectF
import fr.fdscan.data.ContentKind
import fr.fdscan.data.OcrBlock
import fr.fdscan.data.OcrLine
import fr.fdscan.data.OcrPage
import fr.fdscan.data.OcrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Reconnaissance texte / tableau et reconstruction des tableaux à partir des mots lus.
 * (OpenCV n'est pas chargé sur la JVM : la détection des traits échoue proprement et donne une grille vide.)
 */
@RunWith(RobolectricTestRunner::class)
class ContentAnalyzerTest {

    private val h = 0.03f

    private fun w(text: String, left: Float, right: Float, top: Float, conf: Float = 0.95f) =
        OcrWord(text, RectF(left, top, right, top + h), conf)

    private fun page(vararg rows: List<OcrWord>) =
        OcrPage(listOf(OcrBlock(rows.map { r -> OcrLine(r.joinToString(" ") { it.text }, RectF(), r, r.map { it.confidence }.average().toFloat()) })))

    /** Tableau sans traits : deux colonnes alignées. */
    private val tableau = page(
        listOf(w("Article", 0.10f, 0.25f, 0.10f), w("Prix", 0.60f, 0.70f, 0.10f)),
        listOf(w("Pain", 0.10f, 0.18f, 0.20f), w("complet", 0.19f, 0.30f, 0.20f), w("1,20", 0.60f, 0.68f, 0.20f)),
        listOf(w("Lait", 0.10f, 0.18f, 0.30f), w("0,95", 0.60f, 0.68f, 0.30f)),
    )

    @Test fun tableauSansTraits() {
        val t = ContentAnalyzer.buildTable(tableau, Grid(emptyList(), emptyList()))
        assertEquals(listOf(
            listOf("Article", "Prix"),
            listOf("Pain complet", "1,20"),
            listOf("Lait", "0,95"),
        ), t)
    }

    @Test fun tableauAvecTraitsEtColonneVideSupprimee() {
        val grid = Grid(columns = listOf(0.05f, 0.5f, 0.95f), rows = listOf(0.05f, 0.15f, 0.25f, 0.35f))
        val t = ContentAnalyzer.buildTable(tableau, grid)
        assertEquals(listOf(
            listOf("Article", "Prix"),
            listOf("Pain complet", "1,20"),
            listOf("Lait", "0,95"),
        ), t)
    }

    @Test fun tableauVide() {
        assertTrue(ContentAnalyzer.buildTable(OcrPage(emptyList()), Grid(emptyList(), emptyList())).isEmpty())
    }

    @Test fun grilleEstUnTableauAPartirDe3x3() {
        assertTrue(Grid(listOf(0f, 0.5f, 1f), listOf(0f, 0.5f, 1f)).isTable)
        assertFalse(Grid(listOf(0f, 1f), listOf(0f, 0.5f, 1f)).isTable)
    }

    private val bitmap: Bitmap get() = Bitmap.createBitmap(100, 140, Bitmap.Config.ARGB_8888)

    @Test fun pasDeTexte() {
        assertEquals(ContentKind.NO_TEXT, ContentAnalyzer.analyze(bitmap, null).kind)
        assertEquals(ContentKind.NO_TEXT, ContentAnalyzer.analyze(bitmap, page(listOf(w("Seul", 0.1f, 0.2f, 0.1f)))).kind)
    }

    private fun texte(conf: Float) = page(
        listOf(w("Bonjour", 0.1f, 0.3f, 0.10f, conf), w("à", 0.31f, 0.33f, 0.10f, conf), w("tous", 0.34f, 0.45f, 0.10f, conf)),
        listOf(w("voici", 0.1f, 0.25f, 0.15f, conf), w("le", 0.26f, 0.3f, 0.15f, conf), w("document", 0.31f, 0.5f, 0.15f, conf)),
        listOf(w("à", 0.1f, 0.12f, 0.20f, conf), w("signer", 0.13f, 0.3f, 0.20f, conf)),
    )

    @Test fun texteImprime() {
        assertEquals(ContentKind.PRINTED_TEXT, ContentAnalyzer.analyze(bitmap, texte(0.95f)).kind)
    }

    @Test fun texteManuscrit() {
        assertEquals(ContentKind.HANDWRITTEN_TEXT, ContentAnalyzer.analyze(bitmap, texte(0.5f)).kind)
    }

    @Test fun tableauImprime() {
        assertEquals(ContentKind.PRINTED_TABLE, ContentAnalyzer.analyze(bitmap, tableau).kind)
    }

    @Test fun confianceMoyenne() {
        val p = page(listOf(w("a", 0f, 0.1f, 0f, 0.5f), w("b", 0.2f, 0.3f, 0f, 1f)))
        assertEquals(0.75f, OcrEngine.meanConfidence(p), 0.0001f)
        assertEquals(0f, OcrEngine.meanConfidence(OcrPage(emptyList())), 0f)
    }
}
