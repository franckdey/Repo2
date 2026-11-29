package fr.fdscan.ocr

import android.graphics.Bitmap
import fr.fdscan.data.ContentKind
import fr.fdscan.data.OcrPage
import fr.fdscan.data.OcrWord
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Ruled grid lines found on the page, normalised 0..1. */
data class Grid(val columns: List<Float>, val rows: List<Float>) {
    val isTable get() = columns.size >= 3 && rows.size >= 3
}

data class PageAnalysis(val kind: ContentKind, val grid: Grid, val meanConfidence: Float)

/** Tells handwriting from print and plain text from tables, then rebuilds tables cell by cell. */
object ContentAnalyzer {

    fun analyze(page: Bitmap, ocr: OcrPage?): PageAnalysis {
        val grid = runCatching { detectGrid(page) }.getOrDefault(Grid(emptyList(), emptyList()))
        if (ocr == null || ocr.wordCount < 3) return PageAnalysis(ContentKind.NO_TEXT, grid, 0f)
        val conf = OcrEngine.meanConfidence(ocr)
        val handwritten = isHandwritten(ocr, conf)
        val table = grid.isTable || hasTextColumns(ocr)
        val kind = when {
            handwritten && table -> ContentKind.HANDWRITTEN_TABLE
            handwritten -> ContentKind.HANDWRITTEN_TEXT
            table -> ContentKind.PRINTED_TABLE
            else -> ContentKind.PRINTED_TEXT
        }
        return PageAnalysis(kind, grid, conf)
    }

    /**
     * Printed text is recognised with very high confidence and regular line heights.
     * Handwriting gives lower confidence and irregular heights/baselines.
     */
    private fun isHandwritten(ocr: OcrPage, meanConf: Float): Boolean {
        val heights = ocr.lines.map { it.box.height() }.filter { it > 0f }
        val cv = if (heights.size >= 3) {
            val m = heights.average()
            sqrt(heights.sumOf { (it - m) * (it - m) } / heights.size) / m
        } else 0.0
        val lowConfShare = ocr.lines.flatMap { it.words }.count { it.confidence < 0.6f }.toFloat() / max(1, ocr.wordCount)
        return meanConf < 0.72f || (meanConf < 0.82f && (cv > 0.35 || lowConfShare > 0.3f))
    }

    /** Detects long horizontal and vertical rulings with morphological filtering. */
    fun detectGrid(page: Bitmap): Grid {
        val rgba = Mat()
        Utils.bitmapToMat(page, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        val f = 1600.0 / max(gray.cols(), gray.rows())
        if (f < 1) Imgproc.resize(gray, gray, Size(), f, f, Imgproc.INTER_AREA)
        val w = gray.cols(); val h = gray.rows()
        val bin = Mat()
        Imgproc.adaptiveThreshold(gray, bin, 255.0, Imgproc.ADAPTIVE_THRESH_MEAN_C, Imgproc.THRESH_BINARY_INV, 25, 12.0)
        gray.release()

        fun lines(kernel: Size, horizontal: Boolean): List<Float> {
            val m = Mat()
            val k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, kernel)
            Imgproc.morphologyEx(bin, m, Imgproc.MORPH_OPEN, k)
            Imgproc.dilate(m, m, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
            val contours = ArrayList<MatOfPoint>()
            Imgproc.findContours(m, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val pos = contours.mapNotNull { c ->
                val r = Imgproc.boundingRect(c)
                c.release()
                if (horizontal && r.width > w * 0.25) (r.y + r.height / 2f) / h
                else if (!horizontal && r.height > h * 0.08) (r.x + r.width / 2f) / w
                else null
            }
            m.release(); k.release()
            return merge(pos.sorted(), 0.012f)
        }

        val rows = lines(Size(w / 20.0, 1.0), horizontal = true)
        val cols = lines(Size(1.0, h / 30.0), horizontal = false)
        bin.release()
        return Grid(cols, rows)
    }

    private fun merge(sorted: List<Float>, tol: Float): List<Float> {
        val out = mutableListOf<MutableList<Float>>()
        for (v in sorted) {
            if (out.isNotEmpty() && v - out.last().last() < tol) out.last() += v else out += mutableListOf(v)
        }
        return out.map { it.average().toFloat() }
    }

    /** Tables without rulings: several rows with words split into aligned columns. */
    private fun hasTextColumns(ocr: OcrPage): Boolean {
        val rows = buildRows(ocr)
        val multi = rows.filter { splitCells(it).size >= 2 }
        if (multi.size < 3 || multi.size < rows.size * 0.5) return false
        val lefts = multi.flatMap { r -> splitCells(r).drop(1).map { it.first().box.left } }.sorted()
        val clusters = clusterPositions(lefts, 0.03f)
        // At least one inner column edge shared by most multi-cell rows.
        return clusters.any { c -> lefts.count { abs(it - c) < 0.03f } >= multi.size * 0.6 }
    }

    private fun buildRows(ocr: OcrPage): List<List<OcrWord>> {
        val words = ocr.lines.flatMap { it.words }.filter { it.box.height() > 0f }.sortedBy { it.box.centerY() }
        val rows = mutableListOf<MutableList<OcrWord>>()
        for (wd in words) {
            val row = rows.lastOrNull()
            if (row != null) {
                val top = row.minOf { it.box.top }; val bottom = row.maxOf { it.box.bottom }
                val overlap = min(bottom, wd.box.bottom) - max(top, wd.box.top)
                if (overlap > 0.5f * min(bottom - top, wd.box.height())) { row += wd; continue }
            }
            rows += mutableListOf(wd)
        }
        return rows.map { r -> r.sortedBy { it.box.left } }
    }

    private fun splitCells(row: List<OcrWord>): List<List<OcrWord>> {
        if (row.isEmpty()) return emptyList()
        val hMed = row.map { it.box.height() }.sorted()[row.size / 2]
        val cells = mutableListOf(mutableListOf(row.first()))
        for (i in 1 until row.size) {
            val gap = row[i].box.left - row[i - 1].box.right
            if (gap > hMed * 1.6f) cells += mutableListOf(row[i]) else cells.last() += row[i]
        }
        return cells
    }

    private fun clusterPositions(sorted: List<Float>, tol: Float): List<Float> = merge(sorted, tol)

    /** Rebuilds a table (rows × columns of text) from the OCR, using rulings when present. */
    fun buildTable(ocr: OcrPage, grid: Grid): List<List<String>> {
        val rows = buildRows(ocr)
        if (rows.isEmpty()) return emptyList()
        val useGrid = grid.columns.size >= 2
        val columnEdges: List<Float> = if (useGrid) grid.columns else {
            val lefts = rows.flatMap { r -> splitCells(r).map { it.first().box.left } }.sorted()
            clusterPositions(lefts, 0.03f)
        }
        fun columnOf(x: Float): Int = if (useGrid) {
            // index of the interval between vertical rulings
            columnEdges.indexOfLast { it <= x }.coerceAtLeast(0)
        } else {
            columnEdges.indices.minBy { abs(columnEdges[it] - x) }
        }
        val nCols = max(1, columnEdges.size)
        val table = rows.map { r ->
            val cells = Array(nCols) { StringBuilder() }
            val groups = if (useGrid) r.map { listOf(it) } else splitCells(r)
            for (g in groups) {
                val x = if (useGrid) g.first().box.centerX() else g.first().box.left
                val c = columnOf(x).coerceIn(0, nCols - 1)
                val text = g.joinToString(" ") { it.text }
                if (cells[c].isNotEmpty()) cells[c].append(' ')
                cells[c].append(text)
            }
            cells.map { it.toString() }
        }
        // Drop columns that stay empty everywhere.
        val keep = (0 until nCols).filter { c -> table.any { it[c].isNotBlank() } }
        return table.map { row -> keep.map { row[it] } }
    }
}
