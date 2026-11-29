package fr.fdscan.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Fichiers Word et Excel écrits à la main : ils doivent rester des fichiers Office valides. */
class OfficeWritersTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun entries(f: File): Map<String, String> = ZipFile(f).use { z ->
        z.entries().toList().associate { e -> e.name to z.getInputStream(e).readBytes().toString(Charsets.UTF_8) }
    }

    /** Échoue si le XML est mal formé (un caractère non échappé suffit à rendre le fichier illisible par Word). */
    private fun parse(xml: String): Document = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(xml.byteInputStream())

    // ---------- Word ----------

    @Test fun docx_contientLesPartiesObligatoires() {
        val f = tmp.newFile("a.docx")
        DocxWriter.write(f, "Titre", listOf(OfficePage.Paragraphs(listOf("Bonjour"))), null)
        val e = entries(f)
        for (name in listOf("[Content_Types].xml", "_rels/.rels", "word/_rels/document.xml.rels", "word/styles.xml", "word/document.xml")) {
            assertTrue("partie manquante : $name", name in e)
            parse(e.getValue(name))
        }
    }

    @Test fun docx_echappeLesCaracteresSpeciaux() {
        val f = tmp.newFile("b.docx")
        DocxWriter.write(f, "R&D <test> \"x\"", listOf(OfficePage.Paragraphs(listOf("a\u0001b", "ligne 1\nligne 2"))), "note")
        val doc = entries(f).getValue("word/document.xml")
        parse(doc)
        assertTrue(doc.contains("R&amp;D &lt;test&gt; &quot;x&quot;"))
        assertFalse("caractère de contrôle laissé dans le XML", doc.contains('\u0001'))
        assertTrue("un retour à la ligne devient un <w:br/>", doc.contains("ligne 1</w:t></w:r><w:r><w:br/></w:r>"))
    }

    @Test fun docx_tableauEtSautsDePage() {
        val f = tmp.newFile("c.docx")
        val pages = listOf(
            OfficePage.Paragraphs(listOf("Page 1")),
            OfficePage.Table(listOf(listOf("Nom", "Prix"), listOf("Pain"))),
        )
        DocxWriter.write(f, "T", pages, null)
        val xml = parse(entries(f).getValue("word/document.xml"))
        val ns = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        assertEquals(1, xml.getElementsByTagNameNS(ns, "tbl").length)
        assertEquals(2, xml.getElementsByTagNameNS(ns, "tr").length)
        // Ligne incomplète complétée : 2 lignes × 2 colonnes.
        assertEquals(4, xml.getElementsByTagNameNS(ns, "tc").length)
        val breaks = (0 until xml.getElementsByTagNameNS(ns, "br").length)
            .count { xml.getElementsByTagNameNS(ns, "br").item(it).attributes.getNamedItemNS(ns, "type")?.nodeValue == "page" }
        assertEquals("un saut de page entre deux pages", 1, breaks)
    }

    // ---------- Excel ----------

    private fun sheetXml(rows: List<List<String>>): String {
        val f = tmp.newFile()
        XlsxWriter.write(f, listOf("Feuille" to rows))
        return entries(f).getValue("xl/worksheets/sheet1.xml").also { parse(it) }
    }

    private fun cell(xml: String, ref: String): String =
        Regex("<c r=\"$ref\"[^>]*>.*?</c>").find(xml)?.value ?: error("cellule $ref absente")

    @Test fun xlsx_uneFeuilleParPage() {
        val f = tmp.newFile("d.xlsx")
        XlsxWriter.write(f, listOf("Page 1" to listOf(listOf("a")), "Page 2" to listOf(listOf("b"))))
        val e = entries(f)
        for (name in listOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels",
            "xl/styles.xml", "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml")) {
            assertTrue("partie manquante : $name", name in e)
            parse(e.getValue(name))
        }
        val types = e.getValue("[Content_Types].xml")
        assertTrue(types.contains("/xl/worksheets/sheet2.xml"))
    }

    @Test fun xlsx_nombresFrancaisStockesCommeNombres() {
        val xml = sheetXml(listOf(
            listOf("Article", "Prix", "Quantité", "Total", "Tél", "Décimal"),
            listOf("Pain", "1,20", "1 234", "12 €", "0612345678", "12.5"),
        ))
        assertEquals("<c r=\"B2\" s=\"1\"><v>1.20</v></c>", cell(xml, "B2"))
        assertEquals("<c r=\"C2\" s=\"1\"><v>1234</v></c>", cell(xml, "C2"))
        assertEquals("<c r=\"D2\" s=\"1\"><v>12</v></c>", cell(xml, "D2"))
        assertTrue("un numéro de téléphone reste du texte", cell(xml, "E2").contains("inlineStr"))
        assertEquals("<c r=\"F2\" s=\"1\"><v>12.5</v></c>", cell(xml, "F2"))
        assertTrue("le texte reste du texte", cell(xml, "A2").contains("<t xml:space=\"preserve\">Pain</t>"))
    }

    @Test fun xlsx_enTeteToujoursTexteEtEnGras() {
        val xml = sheetXml(listOf(listOf("2024", "Total"), listOf("1", "2")))
        val a1 = cell(xml, "A1")
        assertTrue(a1.contains("inlineStr"))
        assertTrue("style gras de l'en-tête", a1.contains("s=\"2\""))
    }

    @Test fun xlsx_lettresDeColonneAuDelaDeZ() {
        val row = (1..28).map { "c$it" }
        val xml = sheetXml(listOf(row, row))
        assertTrue(xml.contains("<c r=\"Z1\""))
        assertTrue(xml.contains("<c r=\"AA1\""))
        assertTrue(xml.contains("<c r=\"AB2\""))
    }

    @Test fun xlsx_nomsDeFeuilleValides() {
        val f = tmp.newFile("e.xlsx")
        XlsxWriter.write(f, listOf("Factures 2024/03 [copie]" to emptyList(), "   " to emptyList(), "x".repeat(40) to emptyList()))
        val wb = entries(f).getValue("xl/workbook.xml")
        val names = Regex("<sheet name=\"([^\"]*)\"").findAll(wb).map { it.groupValues[1] }.toList()
        assertEquals(3, names.size)
        assertFalse(names[0].contains('/') || names[0].contains('[') || names[0].contains(']'))
        assertEquals("Page 2", names[1])
        assertEquals("Excel limite les noms à 31 caractères", 31, names[2].length)
    }

    @Test fun xlsx_echappeLeTexte() {
        val xml = sheetXml(listOf(listOf("A&B"), listOf("<x>")))
        assertTrue(xml.contains("A&amp;B"))
        assertTrue(xml.contains("&lt;x&gt;"))
    }
}
