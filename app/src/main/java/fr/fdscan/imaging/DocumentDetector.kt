package fr.fdscan.imaging

import android.graphics.Bitmap
import android.graphics.PointF
import fr.fdscan.data.Quad
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** Finds the sheet of paper in a photo and straightens it (perspective correction). */
object DocumentDetector {

    private const val WORK_SIDE = 800.0

    /** Detects the document in [bmp]; returns corners in [bmp] pixel coordinates, or null. */
    fun detect(bmp: Bitmap): Quad? {
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        val q = detectGray(gray)
        gray.release()
        return q?.let { pts -> Quad.fromList(pts.map { PointF((it.x * bmp.width).toFloat(), (it.y * bmp.height).toFloat()) }) }
    }

    /**
     * Detects the document on a grayscale frame.
     * Returns the four corners normalised to 0..1 (tl, tr, br, bl), or null.
     */
    fun detectGray(grayIn: Mat): List<Point>? {
        val scale = WORK_SIDE / max(grayIn.cols(), grayIn.rows())
        val gray = Mat()
        if (scale < 1.0) Imgproc.resize(grayIn, gray, Size(), scale, scale, Imgproc.INTER_AREA) else grayIn.copyTo(gray)
        val w = gray.cols().toDouble()
        val h = gray.rows().toDouble()
        try {
            // Closing removes the printed text so that only the sheet outline remains.
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
            Imgproc.morphologyEx(gray, gray, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)

            val candidates = mutableListOf<List<Point>>()
            // Two edge strategies: Canny for contrasted backgrounds, Otsu for light pages on dark desks.
            val edges = Mat()
            Imgproc.Canny(gray, edges, 40.0, 120.0)
            Imgproc.dilate(edges, edges, Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0)))
            findQuads(edges, w * h, candidates)
            edges.release()

            if (candidates.isEmpty()) {
                val bin = Mat()
                Imgproc.threshold(gray, bin, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
                findQuads(bin, w * h, candidates)
                bin.release()
            }
            kernel.release()
            val best = candidates.maxByOrNull { polyArea(it) } ?: return null
            return order(best).map { Point(it.x / w, it.y / h) }
        } finally {
            gray.release()
        }
    }

    private fun findQuads(binary: Mat, imageArea: Double, out: MutableList<List<Point>>) {
        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(binary, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        hierarchy.release()
        val sorted = contours.sortedByDescending { Imgproc.contourArea(it) }.take(8)
        for (c in sorted) {
            val area = Imgproc.contourArea(c)
            if (area < imageArea * 0.12) break
            val c2f = MatOfPoint2f(*c.toArray())
            val peri = Imgproc.arcLength(c2f, true)
            var found: List<Point>? = null
            for (eps in doubleArrayOf(0.02, 0.03, 0.045, 0.06)) {
                val approx = MatOfPoint2f()
                Imgproc.approxPolyDP(c2f, approx, eps * peri, true)
                val pts = approx.toArray()
                approx.release()
                if (pts.size == 4 && Imgproc.isContourConvex(MatOfPoint(*pts))) { found = pts.toList(); break }
            }
            if (found == null) {
                // Fallback on the convex hull: copes with a folded corner or a finger on the edge.
                val hullIdx = MatOfInt()
                Imgproc.convexHull(c, hullIdx)
                val all = c.toArray()
                val hull = MatOfPoint2f(*hullIdx.toArray().map { all[it] }.toTypedArray())
                hullIdx.release()
                val hp = Imgproc.arcLength(hull, true)
                for (eps in doubleArrayOf(0.02, 0.04, 0.06)) {
                    val approx = MatOfPoint2f()
                    Imgproc.approxPolyDP(hull, approx, eps * hp, true)
                    val pts = approx.toArray()
                    approx.release()
                    if (pts.size == 4) { found = pts.toList(); break }
                }
                hull.release()
            }
            c2f.release()
            if (found != null && polyArea(found) > imageArea * 0.12) out += found
        }
        contours.forEach { it.release() }
    }

    private fun polyArea(p: List<Point>): Double {
        var s = 0.0
        for (i in p.indices) {
            val a = p[i]; val b = p[(i + 1) % p.size]
            s += a.x * b.y - b.x * a.y
        }
        return kotlin.math.abs(s) / 2
    }

    /** Orders four points as top-left, top-right, bottom-right, bottom-left. */
    fun order(p: List<Point>): List<Point> {
        val tl = p.minBy { it.x + it.y }
        val br = p.maxBy { it.x + it.y }
        val tr = p.minBy { it.y - it.x }
        val bl = p.maxBy { it.y - it.x }
        val set = setOf(tl, tr, br, bl)
        if (set.size == 4) return listOf(tl, tr, br, bl)
        // Degenerate case (rotated ~45°): sort by angle around the centre.
        val cx = p.sumOf { it.x } / 4; val cy = p.sumOf { it.y } / 4
        val s = p.sortedBy { kotlin.math.atan2(it.y - cy, it.x - cx) } // starts roughly at top-left
        return s
    }

    /** Crops and straightens [src] using [quad] (in [src] coordinates). */
    fun warp(src: Bitmap, quad: Quad): Bitmap {
        val q = quad.points()
        val wTop = dist(q[0], q[1]); val wBottom = dist(q[3], q[2])
        val hLeft = dist(q[0], q[3]); val hRight = dist(q[1], q[2])
        val outW = max(wTop, wBottom).roundToInt().coerceAtLeast(10)
        val outH = max(hLeft, hRight).roundToInt().coerceAtLeast(10)

        val srcMat = Mat()
        Utils.bitmapToMat(src, srcMat)
        val from = MatOfPoint2f(*q.map { Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray())
        val to = MatOfPoint2f(
            Point(0.0, 0.0), Point(outW - 1.0, 0.0),
            Point(outW - 1.0, outH - 1.0), Point(0.0, outH - 1.0),
        )
        val m = Imgproc.getPerspectiveTransform(from, to)
        val dst = Mat(outH, outW, CvType.CV_8UC4)
        Imgproc.warpPerspective(srcMat, dst, m, Size(outW.toDouble(), outH.toDouble()), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(dst, out)
        srcMat.release(); dst.release(); m.release(); from.release(); to.release()
        return out
    }

    private fun dist(a: PointF, b: PointF) = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
}
