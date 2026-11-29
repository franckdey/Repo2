package fr.fdscan.imaging

import android.graphics.Bitmap
import fr.fdscan.data.PageFilter
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/** Scanner-style image filters. All work at full resolution to keep the output sharp. */
object Filters {

    fun apply(src: Bitmap, filter: PageFilter): Bitmap {
        if (filter == PageFilter.ORIGINAL) return src.copy(Bitmap.Config.ARGB_8888, false)
        val rgba = Mat()
        Utils.bitmapToMat(src, rgba)
        val result = when (filter) {
            PageFilter.ENHANCED -> enhancedColor(rgba)
            PageFilter.GRAY -> gray(rgba)
            PageFilter.BW -> blackWhite(rgba)
            PageFilter.ORIGINAL -> rgba.clone()
        }
        rgba.release()
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(result, out)
        result.release()
        return out
    }

    /** Estimates the paper background (lighting) by blurring a small copy where text disappears. */
    private fun background(channel: Mat): Mat {
        val small = Mat()
        val f = 512.0 / max(channel.cols(), channel.rows())
        Imgproc.resize(channel, small, Size(), f, f, Imgproc.INTER_AREA)
        val k = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(9.0, 9.0))
        Imgproc.dilate(small, small, k) // removes dark ink
        Imgproc.medianBlur(small, small, 21)
        val bg = Mat()
        Imgproc.resize(small, bg, channel.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
        small.release(); k.release()
        return bg
    }

    /** Divides each pixel by the local background: removes shadows and makes paper white. */
    private fun normalize(channel: Mat): Mat {
        val bg = background(channel)
        val out = Mat()
        Core.divide(channel, bg, out, 255.0)
        bg.release()
        return out
    }

    private fun sharpen(m: Mat, amount: Double = 0.6) {
        val blur = Mat()
        Imgproc.GaussianBlur(m, blur, Size(0.0, 0.0), 1.4)
        Core.addWeighted(m, 1.0 + amount, blur, -amount, 0.0, m)
        blur.release()
    }

    private fun enhancedColor(rgba: Mat): Mat {
        val rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val channels = ArrayList<Mat>()
        Core.split(rgb, channels)
        val norm = channels.map { c -> normalize(c).also { c.release() } }
        val merged = Mat()
        Core.merge(norm, merged)
        norm.forEach { it.release() }
        // Slightly deeper ink, livelier colours.
        merged.convertTo(merged, -1, 1.12, -14.0)
        val hsv = Mat()
        Imgproc.cvtColor(merged, hsv, Imgproc.COLOR_RGB2HSV)
        val hsvCh = ArrayList<Mat>()
        Core.split(hsv, hsvCh)
        hsvCh[1].convertTo(hsvCh[1], -1, 1.25, 0.0)
        Core.merge(hsvCh, hsv)
        hsvCh.forEach { it.release() }
        Imgproc.cvtColor(hsv, merged, Imgproc.COLOR_HSV2RGB)
        hsv.release()
        sharpen(merged)
        val out = Mat()
        Imgproc.cvtColor(merged, out, Imgproc.COLOR_RGB2RGBA)
        merged.release(); rgb.release()
        return out
    }

    private fun gray(rgba: Mat): Mat {
        val g = Mat()
        Imgproc.cvtColor(rgba, g, Imgproc.COLOR_RGBA2GRAY)
        val n = normalize(g)
        g.release()
        n.convertTo(n, -1, 1.15, -18.0)
        sharpen(n, 0.5)
        val out = Mat()
        Imgproc.cvtColor(n, out, Imgproc.COLOR_GRAY2RGBA)
        n.release()
        return out
    }

    private fun blackWhite(rgba: Mat): Mat {
        val g = Mat()
        Imgproc.cvtColor(rgba, g, Imgproc.COLOR_RGBA2GRAY)
        val n = normalize(g)
        g.release()
        var block = (max(n.cols(), n.rows()) / 45) or 1
        if (block < 15) block = 15
        val bw = Mat(n.size(), CvType.CV_8UC1)
        Imgproc.adaptiveThreshold(n, bw, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, block, 14.0)
        n.release()
        val out = Mat()
        Imgproc.cvtColor(bw, out, Imgproc.COLOR_GRAY2RGBA)
        bw.release()
        return out
    }
}
