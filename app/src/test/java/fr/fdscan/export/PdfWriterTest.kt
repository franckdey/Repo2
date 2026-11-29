package fr.fdscan.export

import android.graphics.RectF
import fr.fdscan.data.OcrBlock
import fr.fdscan.data.OcrLine
import fr.fdscan.data.OcrPage
import fr.fdscan.data.OcrWord
import fr.fdscan.data.PageSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.InflaterInputStream

/** Le PDF est écrit octet par octet : on vérifie sa structure (en-tête, table xref, pages, couche de texte). */
@RunWith(RobolectricTestRunner::class)
class PdfWriterTest {

    @get:Rule val tmp = TemporaryFolder()

    /** Faux JPEG : le contenu n'est pas décodé par l'écrivain, seuls les octets comptent. */
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())

    private fun page(w: Int = 1000, h: Int = 1414, ocr: OcrPage? = null) = PdfPageInput(jpeg, w, h, ocr, grayscale = false)

    private fun write(size: PageSize, searchable: Boolean, pages: List<PdfPageInput>, title: String = "Scan"): ByteArray {
        val f = File(tmp.root, "t${System.nanoTime()}.pdf")
        PdfWriter(size, searchable).write(f, title, pages.size) { pages[it] }
        return f.readBytes()
    }

    private fun ByteArray.latin1() = toString(Charsets.ISO_8859_1)

    @Test fun enTeteEtFinDeFichier() {
        val s = write(PageSize.A4, false, listOf(page())).latin1()
        assertTrue(s.startsWith("%PDF-1.4\n"))
        assertTrue(s.endsWith("%%EOF\n"))
    }

    @Test fun tableXrefPointeSurChaqueObjet() {
        val bytes = write(PageSize.A4, false, listOf(page(), page(), page()))
        val s = bytes.latin1()
        val startxref = Regex("startxref\n(\\d+)\n%%EOF").find(s)!!.groupValues[1].toInt()
        assertTrue("startxref doit pointer sur « xref »", s.startsWith("xref\n", startxref))
        val count = Regex("xref\n0 (\\d+)\n").find(s, startxref)!!.groupValues[1].toInt()
        assertEquals("4 objets communs + 3 par page", 4 + 3 * 3 + 1, count)
        val offsets = Regex("(\\d{10}) 00000 n \n").findAll(s, startxref).map { it.groupValues[1].toInt() }.toList()
        assertEquals(count - 1, offsets.size)
        offsets.forEachIndexed { i, off ->
            assertTrue("objet ${i + 1} mal placé dans la table xref", s.startsWith("${i + 1} 0 obj\n", off))
        }
    }

    @Test fun nombreDePagesEtImageJpegIntacte() {
        val bytes = write(PageSize.A4, false, listOf(page(), page()))
        val s = bytes.latin1()
        assertTrue(s.contains("/Type /Pages /Count 2 /Kids [5 0 R 8 0 R ]"))
        assertEquals(2, Regex("/Type /Page ").findAll(s).count())
        assertTrue(s.contains("/Filter /DCTDecode /Length ${jpeg.size}"))
        assertTrue("le JPEG est recopié sans recompression", s.contains("stream\n" + jpeg.latin1() + "\nendstream"))
    }

    @Test fun formatA4PortraitEtPaysage() {
        assertTrue(write(PageSize.A4, false, listOf(page(1000, 1414))).latin1().contains("/MediaBox [0 0 595.28 841.89]"))
        assertTrue(write(PageSize.A4, false, listOf(page(1414, 1000))).latin1().contains("/MediaBox [0 0 841.89 595.28]"))
    }

    @Test fun formatLettre() {
        assertTrue(write(PageSize.LETTER, false, listOf(page(1000, 1300))).latin1().contains("/MediaBox [0 0 612.00 792.00]"))
    }

    @Test fun formatTailleDuDocument() {
        // Largeur fixe 595,28 pt, hauteur proportionnelle à l'image.
        assertTrue(write(PageSize.AUTO, false, listOf(page(1000, 2000))).latin1().contains("/MediaBox [0 0 595.28 1190.56]"))
    }

    @Test fun titreEchappe() {
        val s = write(PageSize.A4, false, listOf(page()), title = "Devis (v2) \\ été").latin1()
        assertTrue(s.contains("/Title (Devis \\(v2\\) \\\\ été)"))
    }

    // ---------- Couche de texte (PDF cherchable) ----------

    private fun ocr(vararg words: String): OcrPage {
        val list = words.mapIndexed { i, w -> OcrWord(w, RectF(0.1f + i * 0.2f, 0.1f, 0.25f + i * 0.2f, 0.13f), 0.95f) }
        return OcrPage(listOf(OcrBlock(listOf(OcrLine(words.joinToString(" "), RectF(0.1f, 0.1f, 0.9f, 0.13f), list, 0.95f)))))
    }

    private fun contentStream(pdf: ByteArray): String {
        val s = pdf.latin1()
        val m = Regex("<< /Length (\\d+) /Filter /FlateDecode >>\nstream\n").find(s)!!
        val start = m.range.last + 1
        val len = m.groupValues[1].toInt()
        return InflaterInputStream(pdf.copyOfRange(start, start + len).inputStream()).readBytes().latin1()
    }

    @Test fun texteInvisibleQuandCherchable() {
        val content = contentStream(write(PageSize.A4, true, listOf(page(ocr = ocr("Facture", "n°12")))))
        assertTrue("l'image est dessinée", content.contains("/Im0 Do"))
        assertTrue("mode de rendu 3 = texte invisible", content.contains("BT 3 Tr"))
        assertTrue(content.contains("(Facture ) Tj"))
        assertTrue(content.contains("(n°12 ) Tj"))
    }

    @Test fun pasDeTexteSiOptionDesactivee() {
        val content = contentStream(write(PageSize.A4, false, listOf(page(ocr = ocr("Facture")))))
        assertTrue(content.contains("/Im0 Do"))
        assertFalse(content.contains("Tj"))
    }

    @Test fun caracteresHorsWindows1252Remplaces() {
        val content = contentStream(write(PageSize.A4, true, listOf(page(ocr = ocr("€uro", "日本")))))
        assertTrue("l'euro existe en Windows-1252", content.contains("(\u0080uro ) Tj"))
        assertTrue(content.contains("(?? ) Tj"))
    }
}
