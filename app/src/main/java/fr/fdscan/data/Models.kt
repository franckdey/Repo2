package fr.fdscan.data

import android.graphics.PointF
import android.graphics.RectF
import java.io.File
import java.util.UUID

/** Quadrilateral with corners in pixel coordinates (top-left, top-right, bottom-right, bottom-left). */
data class Quad(val tl: PointF, val tr: PointF, val br: PointF, val bl: PointF) {
    fun points() = listOf(tl, tr, br, bl)

    fun scaled(sx: Float, sy: Float) = Quad(
        PointF(tl.x * sx, tl.y * sy), PointF(tr.x * sx, tr.y * sy),
        PointF(br.x * sx, br.y * sy), PointF(bl.x * sx, bl.y * sy),
    )

    companion object {
        fun full(w: Int, h: Int) = Quad(
            PointF(0f, 0f), PointF(w.toFloat(), 0f),
            PointF(w.toFloat(), h.toFloat()), PointF(0f, h.toFloat()),
        )

        fun fromList(p: List<PointF>) = Quad(p[0], p[1], p[2], p[3])
    }
}

enum class PageFilter(val label: String) {
    ORIGINAL("Original"),
    ENHANCED("Couleur +"),
    GRAY("Gris"),
    BW("Noir & blanc"),
}

/** A recognised word, its box normalised to the oriented page (0..1). */
data class OcrWord(val text: String, val box: RectF, val confidence: Float)

data class OcrLine(val text: String, val box: RectF, val words: List<OcrWord>, val confidence: Float)

data class OcrBlock(val lines: List<OcrLine>)

data class OcrPage(val blocks: List<OcrBlock>) {
    val lines: List<OcrLine> get() = blocks.flatMap { it.lines }
    val plainText: String get() = blocks.joinToString("\n\n") { b -> b.lines.joinToString("\n") { it.text } }
    val wordCount: Int get() = lines.sumOf { it.words.size }
    val isEmpty: Boolean get() = wordCount == 0
}

data class ScanPage(
    val id: String = UUID.randomUUID().toString(),
    /** Original photo, EXIF orientation already applied. */
    val original: File,
    val originalWidth: Int,
    val originalHeight: Int,
    /** Document corners in [original] pixel coordinates. */
    val quad: Quad,
    /** Rotation found from the page content (0/90/180/270). */
    val autoRotation: Int,
    /** Extra rotation chosen by the user. */
    val userRotation: Int = 0,
    val filter: PageFilter,
    /** Cropped, straightened and oriented page, not yet filtered. */
    val warped: File,
    val ocr: OcrPage? = null,
    /** Increments whenever the visible page changes, to refresh thumbnails. */
    val revision: Int = 0,
) {
    val rotation: Int get() = (autoRotation + userRotation) % 360
}

enum class ContentKind { PRINTED_TEXT, HANDWRITTEN_TEXT, HANDWRITTEN_TABLE, PRINTED_TABLE, NO_TEXT }
