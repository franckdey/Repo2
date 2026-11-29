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
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Finds the sheet of paper in a photo and straightens it (perspective correction). */
object DocumentDetector {

    private const val WORK_SIDE = 800.0

    /** Part minimale du pourtour qui doit suivre un vrai bord ; en dessous, aucun recadrage n'est proposé. */
    const val MIN_SUPPORT = 0.35

    /**
     * Part du pourtour du quadrilatère [q] (déjà ordonné) qui passe à moins de 4 px d'un bord détecté.
     * [dist] : distance de chaque pixel au bord le plus proche, ligne par ligne, image de [w] × [h].
     */
    fun perimeterSupport(q: List<Point>, dist: FloatArray, w: Int, h: Int): Double {
        var on = 0; var total = 0
        for (i in 0 until 4) {
            val a = q[i]; val b = q[(i + 1) % 4]
            val n = max(1, hypot(b.x - a.x, b.y - a.y).toInt())
            for (k in 0 until n) {
                val t = k.toDouble() / n
                val x = (a.x + (b.x - a.x) * t).toInt().coerceIn(0, w - 1)
                val y = (a.y + (b.y - a.y) * t).toInt().coerceIn(0, h - 1)
                if (dist[y * w + x] <= 4f) on++
                total++
            }
        }
        return if (total == 0) 0.0 else on.toDouble() / total
    }

    /** Detects the document in [bmp]; returns corners in [bmp] pixel coordinates, or null. */
    fun detect(bmp: Bitmap): Quad? {
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        val q = detectInternal(gray, rgba)
        rgba.release()
        gray.release()
        return q?.let { pts -> Quad.fromList(pts.map { PointF((it.x * bmp.width).toFloat(), (it.y * bmp.height).toFloat()) }) }
    }

    /**
     * Detects the document on a grayscale frame (live preview).
     * Returns the four corners normalised to 0..1 (tl, tr, br, bl), or null.
     */
    fun detectGray(grayIn: Mat): List<Point>? = detectInternal(grayIn, null)

    /**
     * Plusieurs méthodes proposent des quadrilatères (contours à plusieurs sensibilités, seuil de luminosité,
     * couleur du papier quand l'image est en couleur) ; on garde celui dont le pourtour suit le mieux
     * les bords réellement visibles dans l'image, en favorisant les grandes feuilles.
     */
    private fun detectInternal(grayIn: Mat, rgbaIn: Mat?): List<Point>? {
        val scale = min(1.0, WORK_SIDE / max(grayIn.cols(), grayIn.rows()))
        val gray = Mat()
        if (scale < 1.0) Imgproc.resize(grayIn, gray, Size(), scale, scale, Imgproc.INTER_AREA) else grayIn.copyTo(gray)
        val w = gray.cols(); val h = gray.rows()
        val area = w.toDouble() * h
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        val small3 = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        val candidates = mutableListOf<List<Point>>()
        try {
            // Closing removes the printed text so that only the sheet outline remains.
            Imgproc.morphologyEx(gray, gray, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)

            // Carte des distances au bord détecté le plus proche, pour noter les candidats.
            val fine = Mat()
            Imgproc.Canny(gray, fine, 20.0, 60.0)
            Core.bitwise_not(fine, fine)
            val distMat = Mat()
            Imgproc.distanceTransform(fine, distMat, Imgproc.DIST_L2, 3)
            fine.release()
            val dist = FloatArray(w * h)
            distMat.get(0, 0, dist)
            distMat.release()

            // Contours : deux sensibilités, et des trous plus ou moins grands rebouchés
            // (bord dentelé, feuille claire sur fond clair).
            val edges = Mat(); val closed = Mat()
            for ((lo, hi) in listOf(40.0 to 120.0, 20.0 to 60.0)) {
                Imgproc.Canny(gray, edges, lo, hi)
                Imgproc.dilate(edges, edges, small3)
                for (k in intArrayOf(3, 9, 17)) {
                    val ck = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(k.toDouble(), k.toDouble()))
                    Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, ck)
                    ck.release()
                    findQuads(closed, area, candidates)
                }
            }
            edges.release(); closed.release()

            // Feuille claire sur bureau sombre.
            val bin = Mat()
            Imgproc.threshold(gray, bin, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
            findQuads(bin, area, candidates)
            bin.release()

            // Couleur du papier (au centre de l'image) : sépare un papier beige de la peau, du bois…
            if (rgbaIn != null) paperColourMask(rgbaIn, w, h, kernel)?.let { m -> findQuads(m, area, candidates); m.release() }

            var best: List<Point>? = null
            var bestScore = 0.0
            for (c in candidates) {
                val q = order(c)
                val sup = perimeterSupport(q, dist, w, h)
                if (sup < MIN_SUPPORT) continue
                val s = sup * kotlin.math.sqrt(polyArea(q) / area)
                if (s > bestScore) { bestScore = s; best = q }
            }
            return best?.map { Point(it.x / w, it.y / h) }
        } finally {
            gray.release(); kernel.release(); small3.release()
        }
    }

    /** Masque des pixels de la couleur du centre de l'image (supposé être le papier), trous bouchés. */
    private fun paperColourMask(rgbaIn: Mat, w: Int, h: Int, kernel: Mat): Mat? {
        val rgb = Mat()
        Imgproc.cvtColor(rgbaIn, rgb, Imgproc.COLOR_RGBA2RGB)
        if (rgb.cols() != w || rgb.rows() != h) Imgproc.resize(rgb, rgb, Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.morphologyEx(rgb, rgb, Imgproc.MORPH_CLOSE, kernel, Point(-1.0, -1.0), 2)
        Imgproc.GaussianBlur(rgb, rgb, Size(5.0, 5.0), 0.0)
        val lab = Mat()
        Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab)
        rgb.release()
        lab.convertTo(lab, CvType.CV_32FC3)
        val labData = FloatArray(w * h * 3)
        lab.get(0, 0, labData)
        lab.release()

        val cx = w / 2; val cy = h / 2; val r = min(w, h) / 8
        val ref = FloatArray(3) { ch ->
            val v = ArrayList<Float>()
            for (y in cy - r until cy + r) for (x in cx - r until cx + r) v += labData[(y * w + x) * 3 + ch]
            v.sort(); v[v.size / 2]
        }
        val dist = ByteArray(w * h)
        for (i in 0 until w * h) {
            val dl = (labData[i * 3] - ref[0]) * 0.6f
            val da = (labData[i * 3 + 1] - ref[1]) * 1.6f
            val db = (labData[i * 3 + 2] - ref[2]) * 1.6f
            dist[i] = min(255, (2 * kotlin.math.sqrt(dl * dl + da * da + db * db)).toInt()).toByte()
        }
        val d8 = Mat(h, w, CvType.CV_8UC1)
        d8.put(0, 0, dist)
        val mask = Mat()
        Imgproc.threshold(d8, mask, 0.0, 255.0, Imgproc.THRESH_BINARY_INV + Imgproc.THRESH_OTSU)
        d8.release()
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, kernel)

        // Seule la zone qui contient le centre, remplie.
        val labels = Mat()
        Imgproc.connectedComponents(mask, labels)
        val c = labels.get(cy, cx)[0]
        if (c == 0.0) { labels.release(); mask.release(); return null }
        Core.compare(labels, Scalar(c), mask, Core.CMP_EQ)
        labels.release()
        val contours = ArrayList<MatOfPoint>()
        val hier = Mat()
        Imgproc.findContours(mask, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        hier.release()
        mask.setTo(Scalar(0.0))
        Imgproc.drawContours(mask, contours, -1, Scalar(255.0), -1)
        contours.forEach { it.release() }
        return mask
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

    fun polyArea(p: List<Point>): Double {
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
