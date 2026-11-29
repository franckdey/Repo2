package fr.fdscan.ocr

import android.graphics.Bitmap
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import fr.fdscan.data.OcrBlock
import fr.fdscan.data.OcrLine
import fr.fdscan.data.OcrPage
import fr.fdscan.data.OcrWord
import fr.fdscan.imaging.ImageIo
import kotlinx.coroutines.tasks.await

/** On-device OCR (ML Kit, works offline) and content-based orientation detection. */
object OcrEngine {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun recognize(bmp: Bitmap): OcrPage {
        val text = recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
        return convert(text, bmp.width.toFloat(), bmp.height.toFloat())
    }

    /**
     * Finds how the page must be rotated (0, 90, 180 or 270° clockwise) so that its text reads upright.
     * The phone's own orientation is deliberately ignored: only the content counts.
     * Returns the rotation and the OCR of the upright page, or rotation 0 when the page has no readable text.
     */
    suspend fun detectOrientation(page: Bitmap): Pair<Int, OcrPage?> {
        val small = ImageIo.fitInside(page.copy(Bitmap.Config.ARGB_8888, false), 1400)
        var bestRotation = 0
        var bestScore = 0.0
        var bestOcr: OcrPage? = null
        // Start with the likeliest candidates and stop early when the result is unambiguous.
        for (rotation in intArrayOf(0, 90, 270, 180)) {
            val rotated = ImageIo.rotate(small, rotation, recycleSource = false)
            val ocr = runCatching { recognize(rotated) }.getOrNull()
            if (rotated != small) rotated.recycle()
            val score = ocr?.let(::score) ?: 0.0
            if (score > bestScore) { bestScore = score; bestRotation = rotation; bestOcr = ocr }
            if (rotation == 0 && score > 40 && (ocr?.let(::meanConfidence) ?: 0f) > 0.85f) break
        }
        small.recycle()
        return if (bestScore < 4.0) 0 to null else bestRotation to bestOcr
    }

    /** Upright text gives many confident, letter-rich words; sideways or upside-down text gives noise. */
    private fun score(p: OcrPage): Double = p.lines.sumOf { line ->
        line.words.sumOf { w ->
            val letters = w.text.count { it.isLetterOrDigit() }
            if (letters >= 2 && w.confidence > 0.35f) (w.confidence * w.confidence * letters).toDouble() else 0.0
        }
    }

    fun meanConfidence(p: OcrPage): Float {
        val words = p.lines.flatMap { it.words }
        return if (words.isEmpty()) 0f else words.map { it.confidence }.average().toFloat()
    }

    private fun convert(text: Text, w: Float, h: Float): OcrPage {
        fun norm(r: android.graphics.Rect?): RectF =
            if (r == null) RectF() else RectF(r.left / w, r.top / h, r.right / w, r.bottom / h)
        val blocks = text.textBlocks.map { b ->
            OcrBlock(b.lines.map { l ->
                val words = l.elements.map { e -> OcrWord(e.text, norm(e.boundingBox), e.confidence) }
                OcrLine(l.text, norm(l.boundingBox), words, l.confidence)
            })
        }
        return OcrPage(blocks)
    }
}
