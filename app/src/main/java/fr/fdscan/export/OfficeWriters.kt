package fr.fdscan.export

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun esc(s: String) = buildString {
    for (c in s) when (c) {
        '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
        '"' -> append("&quot;")
        else -> if (c.code < 0x20 && c != '\t') append(' ') else append(c)
    }
}

private fun ZipOutputStream.entry(name: String, content: String) {
    putNextEntry(ZipEntry(name))
    write(content.toByteArray(Charsets.UTF_8))
    closeEntry()
}

/** Content of one scanned page for office export. */
sealed class OfficePage {
    data class Paragraphs(val paragraphs: List<String>) : OfficePage()
    data class Table(val rows: List<List<String>>) : OfficePage()
}

/** Writes a Word (.docx) file without any heavy library. */
object DocxWriter {
    fun write(file: File, title: String, pages: List<OfficePage>, note: String?) {
        val body = StringBuilder()
        body.append(par(title, bold = true, size = 32))
        if (note != null) body.append(par(note, italic = true, size = 18, color = "777777"))
        pages.forEachIndexed { i, page ->
            if (i > 0) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>")
            when (page) {
                is OfficePage.Paragraphs -> page.paragraphs.forEach { body.append(multiline(it)) }
                is OfficePage.Table -> body.append(table(page.rows)).append("<w:p/>")
            }
        }
        val document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>"""
        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/><w:sz w:val="22"/><w:lang w:val="fr-FR"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="table" w:styleId="Grid"><w:name w:val="Table Grid"/><w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4" w:color="999999"/><w:left w:val="single" w:sz="4" w:color="999999"/><w:bottom w:val="single" w:sz="4" w:color="999999"/><w:right w:val="single" w:sz="4" w:color="999999"/><w:insideH w:val="single" w:sz="4" w:color="999999"/><w:insideV w:val="single" w:sz="4" w:color="999999"/></w:tblBorders></w:tblPr></w:style></w:styles>"""
        ZipOutputStream(FileOutputStream(file)).use { z ->
            z.entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>""")
            z.entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            z.entry("word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            z.entry("word/styles.xml", styles)
            z.entry("word/document.xml", document)
        }
    }

    private fun run(text: String, bold: Boolean, italic: Boolean, size: Int?, color: String?): String {
        val rpr = buildString {
            if (bold) append("<w:b/>"); if (italic) append("<w:i/>")
            if (color != null) append("<w:color w:val=\"$color\"/>")
            if (size != null) append("<w:sz w:val=\"$size\"/>")
        }
        return "<w:r>${if (rpr.isNotEmpty()) "<w:rPr>$rpr</w:rPr>" else ""}<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r>"
    }

    private fun par(text: String, bold: Boolean = false, italic: Boolean = false, size: Int? = null, color: String? = null) =
        "<w:p>${run(text, bold, italic, size, color)}</w:p>"

    private fun multiline(text: String): String {
        val lines = text.split("\n")
        return "<w:p>" + lines.mapIndexed { i, l -> (if (i > 0) "<w:r><w:br/></w:r>" else "") + run(l, false, false, null, null) }.joinToString("") + "</w:p>"
    }

    private fun table(rows: List<List<String>>): String {
        val cols = rows.maxOfOrNull { it.size } ?: 0
        if (cols == 0) return ""
        val sb = StringBuilder("<w:tbl><w:tblPr><w:tblStyle w:val=\"Grid\"/><w:tblW w:w=\"5000\" w:type=\"pct\"/></w:tblPr><w:tblGrid>")
        repeat(cols) { sb.append("<w:gridCol/>") }
        sb.append("</w:tblGrid>")
        rows.forEachIndexed { r, row ->
            sb.append("<w:tr>")
            for (c in 0 until cols) sb.append("<w:tc><w:p>${run(row.getOrElse(c) { "" }, r == 0, false, null, null)}</w:p></w:tc>")
            sb.append("</w:tr>")
        }
        return sb.append("</w:tbl>").toString()
    }
}

/** Writes an Excel (.xlsx) workbook, one sheet per page; numbers are stored as real numbers. */
object XlsxWriter {
    fun write(file: File, sheets: List<Pair<String, List<List<String>>>>) {
        ZipOutputStream(FileOutputStream(file)).use { z ->
            val overrides = sheets.indices.joinToString("") {
                "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
            }
            z.entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>$overrides</Types>""")
            z.entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            val sheetTags = sheets.mapIndexed { i, s -> "<sheet name=\"${esc(sheetName(s.first, i))}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("")
            z.entry("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>$sheetTags</sheets></workbook>""")
            val rels = sheets.indices.joinToString("") {
                "<Relationship Id=\"rId${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>"
            } + "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
            z.entry("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$rels</Relationships>""")
            z.entry("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FFBBBBBB"/></left><right style="thin"><color rgb="FFBBBBBB"/></right><top style="thin"><color rgb="FFBBBBBB"/></top><bottom style="thin"><color rgb="FFBBBBBB"/></bottom><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1"/><xf numFmtId="0" fontId="1" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1"/></cellXfs></styleSheet>""")
            sheets.forEachIndexed { i, (_, rows) -> z.entry("xl/worksheets/sheet${i + 1}.xml", sheet(rows)) }
        }
    }

    private fun sheetName(n: String, i: Int) = n.replace(Regex("[\\[\\]:*?/\\\\]"), " ").take(31).ifBlank { "Page ${i + 1}" }

    private fun col(i: Int): String {
        var n = i + 1; val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }
        return sb.toString()
    }

    private val numberRe = Regex("^-?(\\d{1,3}([ \\u00A0\\u202F.]\\d{3})+|\\d+)(,\\d+)?$|^-?\\d+\\.\\d+$")

    private fun asNumber(s: String): String? {
        val t = s.trim().removeSuffix("€").removeSuffix(" ").trim()
        if (t.isEmpty() || !numberRe.matches(t)) return null
        if (t.length > 1 && t.startsWith("0") && !t.startsWith("0,") && !t.startsWith("0.")) return null // phone numbers, codes
        val normalized = if (t.contains(',')) t.replace(Regex("[ .\\u00A0\\u202F]"), "").replace(',', '.')
        else if (Regex("^-?\\d+\\.\\d+$").matches(t)) t else t.replace(Regex("[ .\\u00A0\\u202F]"), "")
        return normalized.toDoubleOrNull()?.let { normalized }
    }

    private fun sheet(rows: List<List<String>>): String {
        val cols = rows.maxOfOrNull { it.size } ?: 0
        val widths = (0 until cols).map { c -> (rows.maxOfOrNull { it.getOrElse(c) { "" }.length } ?: 8).coerceIn(8, 60) + 2 }
        val sb = StringBuilder("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        if (cols > 0) {
            sb.append("<cols>")
            widths.forEachIndexed { i, w -> sb.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>") }
            sb.append("</cols>")
        }
        sb.append("<sheetData>")
        rows.forEachIndexed { r, row ->
            sb.append("<row r=\"${r + 1}\">")
            for (c in 0 until cols) {
                val v = row.getOrElse(c) { "" }
                val ref = "${col(c)}${r + 1}"
                val style = if (r == 0) 2 else 1
                val num = asNumber(v)
                if (num != null && r > 0) sb.append("<c r=\"$ref\" s=\"$style\"><v>$num</v></c>")
                else sb.append("<c r=\"$ref\" s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>")
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }
}
