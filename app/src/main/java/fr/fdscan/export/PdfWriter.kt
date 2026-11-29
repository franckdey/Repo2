package fr.fdscan.export

import fr.fdscan.data.OcrPage
import fr.fdscan.data.PageSize
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.max

class PdfPageInput(val jpeg: ByteArray, val width: Int, val height: Int, val ocr: OcrPage?, val grayscale: Boolean)

/**
 * Minimal PDF writer: pages hold the scan as an untouched JPEG (no re-compression, so no quality loss)
 * plus an optional invisible OCR text layer, which makes the PDF searchable and its text selectable.
 */
class PdfWriter(private val pageSize: PageSize, private val searchable: Boolean) {

    private class Counting(out: OutputStream) : OutputStream() {
        private val o = BufferedOutputStream(out, 1 shl 16)
        var count = 0L
        override fun write(b: Int) { o.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { o.write(b, off, len); count += len }
        override fun flush() = o.flush()
        override fun close() = o.close()
    }

    private val win1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    fun write(file: File, title: String, pageCount: Int, page: (Int) -> PdfPageInput) {
        FileOutputStream(file).use { fos ->
            val out = Counting(fos)
            val offsets = HashMap<Int, Long>()
            fun obj(n: Int, body: () -> Unit) {
                offsets[n] = out.count
                out.write("$n 0 obj\n".toByteArray())
                body()
                out.write("\nendobj\n".toByteArray())
            }
            fun str(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

            out.write("%PDF-1.4\n%âãÏÓ\n".toByteArray(Charsets.ISO_8859_1))
            val pageObj = { i: Int -> 5 + i * 3 }
            obj(1) { str("<< /Type /Catalog /Pages 2 0 R >>") }
            obj(2) {
                str("<< /Type /Pages /Count $pageCount /Kids [")
                for (i in 0 until pageCount) str("${pageObj(i)} 0 R ")
                str("] >>")
            }
            obj(3) { str("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>") }
            obj(4) {
                val date = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())
                str("<< /Title "); out.write(pdfString(title)); str(" /Producer (FD Scan) /Creator (FD Scan) /CreationDate (D:$date) >>")
            }

            for (i in 0 until pageCount) {
                val p = page(i)
                val (pw, ph, rect) = layout(p.width, p.height)
                val content = buildContent(p, rect)
                val po = pageObj(i); val io = po + 1; val co = po + 2
                obj(po) {
                    str("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pw)} ${f(ph)}] ")
                    str("/Resources << /XObject << /Im0 $io 0 R >> /Font << /F1 3 0 R >> >> /Contents $co 0 R >>")
                }
                obj(io) {
                    val cs = "/DeviceRGB" // Android always encodes 3-channel JPEGs
                    str("<< /Type /XObject /Subtype /Image /Width ${p.width} /Height ${p.height} /ColorSpace $cs ")
                    str("/BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpeg.size} >>\nstream\n")
                    out.write(p.jpeg)
                    str("\nendstream")
                }
                obj(co) {
                    str("<< /Length ${content.size} /Filter /FlateDecode >>\nstream\n")
                    out.write(content)
                    str("\nendstream")
                }
            }

            val maxObj = pageObj(pageCount - 1) + 2
            val xref = out.count
            str("xref\n0 ${maxObj + 1}\n0000000000 65535 f \n")
            for (n in 1..maxObj) str(String.format(Locale.US, "%010d 00000 n \n", offsets[n] ?: 0L))
            str("trailer\n<< /Size ${maxObj + 1} /Root 1 0 R /Info 4 0 R >>\nstartxref\n$xref\n%%EOF\n")
            out.flush()
        }
    }

    private data class Rect(val x: Float, val y: Float, val w: Float, val h: Float)

    /** Page size in points and where the image sits on it. */
    private fun layout(iw: Int, ih: Int): Triple<Float, Float, Rect> {
        val portrait = ih >= iw
        val (sw, sh) = when (pageSize) {
            PageSize.A4 -> 595.28f to 841.89f
            PageSize.LETTER -> 612f to 792f
            PageSize.AUTO -> {
                val base = 595.28f
                return if (portrait) {
                    val h = base * ih / iw; Triple(base, h, Rect(0f, 0f, base, h))
                } else {
                    val w = base * iw / ih; Triple(w, base, Rect(0f, 0f, w, base))
                }
            }
        }
        val pw = if (portrait) sw else sh
        val ph = if (portrait) sh else sw
        val s = minOf(pw / iw, ph / ih)
        val w = iw * s; val h = ih * s
        return Triple(pw, ph, Rect((pw - w) / 2, (ph - h) / 2, w, h))
    }

    private fun buildContent(p: PdfPageInput, r: Rect): ByteArray {
        val sb = StringBuilder()
        sb.append("q ${f(r.w)} 0 0 ${f(r.h)} ${f(r.x)} ${f(r.y)} cm /Im0 Do Q\n")
        val raw = ByteArrayOutputStream()
        raw.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        val ocr = p.ocr
        if (searchable && ocr != null && !ocr.isEmpty) {
            raw.write("BT 3 Tr\n".toByteArray())
            for (line in ocr.lines) for (w in line.words) {
                if (w.text.isBlank() || w.box.width() <= 0f || w.box.height() <= 0f) continue
                val bx = r.x + w.box.left * r.w
                val bw = w.box.width() * r.w
                val bh = w.box.height() * r.h
                val by = r.y + (1f - w.box.bottom) * r.h // PDF origin is bottom-left
                val size = max(1f, bh * 0.92f)
                val natural = Helvetica.width(w.text) * size
                val tz = if (natural > 0) (bw / natural * 100f).coerceIn(10f, 1000f) else 100f
                raw.write("/F1 ${f(size)} Tf ${f(tz)} Tz 1 0 0 1 ${f(bx)} ${f(by + bh * 0.18f)} Tm ".toByteArray())
                raw.write(pdfString(w.text + " "))
                raw.write(" Tj\n".toByteArray())
            }
            raw.write("ET\n".toByteArray())
        }
        val bos = ByteArrayOutputStream()
        DeflaterOutputStream(bos, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(raw.toByteArray()) }
        return bos.toByteArray()
    }

    private fun pdfString(s: String): ByteArray {
        val bytes = s.map { ch -> if (win1252.newEncoder().canEncode(ch)) ch else '?' }.joinToString("").toByteArray(win1252)
        val o = ByteArrayOutputStream()
        o.write('('.code)
        for (b in bytes) {
            val c = b.toInt() and 0xff
            when (c) {
                '('.code, ')'.code, '\\'.code -> { o.write('\\'.code); o.write(c) }
                in 0..31 -> o.write(' '.code)
                else -> o.write(c)
            }
        }
        o.write(')'.code)
        return o.toByteArray()
    }

    private fun f(v: Float) = String.format(Locale.US, "%.2f", v)
}

/** Glyph widths of the standard Helvetica font (per 1000 em), ASCII range. */
private object Helvetica {
    private val w = intArrayOf(
        278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
        1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
        333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
        556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
    )

    fun width(s: String): Float = s.sumOf { c ->
        val i = c.code - 32
        (if (i in w.indices) w[i] else 556).toDouble()
    }.toFloat() / 1000f + 0.278f // + trailing space
}
