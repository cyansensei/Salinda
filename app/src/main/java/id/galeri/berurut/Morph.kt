package id.galeri.berurut

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Medan gerak: perpindahan (u, v) dalam piksel resolusi kecil (w x h). */
class Flow(val u: FloatArray, val v: FloatArray, val w: Int, val h: Int)

/** Hasil hitungan untuk satu pasangan gambar. [similar] false berarti terlalu berbeda, pakai pudar. */
class PairFlow(val similar: Boolean, val f01: Flow?, val f10: Flow?)

/** Data satu transisi Menyatu yang sedang tampil. */
class MorphData(val from: ImageBitmap, val to: ImageBitmap, val toIndex: Int, val pf: PairFlow)

private class Level(val a: FloatArray, val w: Int, val h: Int)

/**
 * Penengah gambar mirip: mengukur ke mana tiap bagian gambar berpindah (Lucas-Kanade berpiramida),
 * lalu membuat bingkai di antaranya dengan menggeser bagian-bagian itu.
 */
object Morph {
    private const val FW = 320
    /** Batas selisih rata-rata (0-255). Di atas ini gambar dianggap tidak mirip. */
    private const val SIM = 38f

    fun compute(a: Bitmap, b: Bitmap, viewW: Int, viewH: Int, crop: Boolean): PairFlow {
        val fh = max(16, (FW.toFloat() * viewH / viewW).roundToInt())
        val ga = gray(a, fh, crop)
        val gb = gray(b, fh, crop)
        var s = 0f
        for (i in ga.indices) s += abs(ga[i] - gb[i])
        if (s / ga.size > SIM) return PairFlow(false, null, null)
        val pa = pyramid(ga, FW, fh)
        val pb = pyramid(gb, FW, fh)
        // I0(p) ~ I1(p + f01) dan I1(p) ~ I0(p + f10)
        return PairFlow(true, estimate(pa, pb, FW, fh), estimate(pb, pa, FW, fh))
    }

    /** Gambar diletakkan seperti di layar (utuh atau terpotong), lalu diubah ke abu-abu kecil. */
    private fun gray(src: Bitmap, fh: Int, crop: Boolean): FloatArray {
        var base = src
        while (base.width >= FW * 4 && base.height >= fh * 4) {
            val half = Bitmap.createScaledBitmap(base, base.width / 2, base.height / 2, true)
            if (base !== src) base.recycle()
            base = half
        }
        val small = Bitmap.createBitmap(FW, fh, Bitmap.Config.ARGB_8888)
        val c = Canvas(small)
        c.drawColor(Color.BLACK)
        val sx = FW.toFloat() / base.width
        val sy = fh.toFloat() / base.height
        val s = if (crop) max(sx, sy) else min(sx, sy)
        val w = base.width * s
        val h = base.height * s
        val l = (FW - w) / 2f
        val t = (fh - h) / 2f
        c.drawBitmap(base, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
        if (base !== src) base.recycle()
        val px = IntArray(FW * fh)
        small.getPixels(px, 0, FW, 0, 0, FW, fh)
        small.recycle()
        val g = FloatArray(FW * fh)
        for (i in px.indices) {
            val p = px[i]
            g[i] = 0.299f * ((p shr 16) and 255) + 0.587f * ((p shr 8) and 255) + 0.114f * (p and 255)
        }
        return avg(g, FW, fh, 1)
    }

    /** Jumlah jendela persegi berjari-jari r (tepi dipotong). */
    private fun box(src: FloatArray, w: Int, h: Int, r: Int, dst: FloatArray, tmp: FloatArray) {
        for (y in 0 until h) {
            var s = 0f
            for (x in 0..min(r, w - 1)) s += src[y * w + x]
            for (x in 0 until w) {
                tmp[y * w + x] = s
                if (x + r + 1 < w) s += src[y * w + x + r + 1]
                if (x - r >= 0) s -= src[y * w + x - r]
            }
        }
        for (x in 0 until w) {
            var s = 0f
            for (y in 0..min(r, h - 1)) s += tmp[y * w + x]
            for (y in 0 until h) {
                dst[y * w + x] = s
                if (y + r + 1 < h) s += tmp[(y + r + 1) * w + x]
                if (y - r >= 0) s -= tmp[(y - r) * w + x]
            }
        }
    }

    private fun avg(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val dst = FloatArray(w * h)
        val tmp = FloatArray(w * h)
        box(src, w, h, r, dst, tmp)
        for (y in 0 until h) {
            val cy = min(y + r, h - 1) - max(y - r, 0) + 1
            for (x in 0 until w) {
                val cx = min(x + r, w - 1) - max(x - r, 0) + 1
                dst[y * w + x] /= (cx * cy).toFloat()
            }
        }
        return dst
    }

    private fun down(a: FloatArray, w: Int, h: Int): Level {
        val nw = w shr 1
        val nh = h shr 1
        val o = FloatArray(nw * nh)
        for (y in 0 until nh) for (x in 0 until nw) {
            val i = 2 * y * w + 2 * x
            o[y * nw + x] = (a[i] + a[i + 1] + a[i + w] + a[i + w + 1]) / 4f
        }
        return Level(o, nw, nh)
    }

    private fun pyramid(g: FloatArray, w: Int, h: Int): List<Level> {
        val l = ArrayList<Level>()
        l.add(Level(g, w, h))
        for (k in 0 until 4) {
            val p = l[k]
            l.add(down(p.a, p.w, p.h))
        }
        return l
    }

    fun sample(a: FloatArray, w: Int, h: Int, xIn: Float, yIn: Float): Float {
        val x = xIn.coerceIn(0f, w - 1.001f)
        val y = yIn.coerceIn(0f, h - 1.001f)
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fx = x - x0
        val fy = y - y0
        val i = y0 * w + x0
        return (a[i] * (1 - fx) + a[i + 1] * fx) * (1 - fy) + (a[i + w] * (1 - fx) + a[i + w + 1] * fx) * fy
    }

    /** Cari aliran (u, v) sehingga ref(p) ~ tgt(p + (u, v)), dari resolusi kasar ke halus. */
    private fun estimate(R: List<Level>, T: List<Level>, fw: Int, fh: Int): Flow {
        val rad = 4
        val lam = 200f
        var u = FloatArray(0)
        var v = FloatArray(0)
        var pw = 0
        var ph = 0
        for (l in R.size - 1 downTo 0) {
            val w = R[l].w
            val h = R[l].h
            val n = w * h
            val ref = R[l].a
            val tg = T[l].a
            val nu = FloatArray(n)
            val nv = FloatArray(n)
            if (pw > 0) {
                for (y in 0 until h) {
                    val sy = min(y shr 1, ph - 1)
                    for (x in 0 until w) {
                        val sx = min(x shr 1, pw - 1)
                        nu[y * w + x] = u[sy * pw + sx] * 2f
                        nv[y * w + x] = v[sy * pw + sx] * 2f
                    }
                }
            }
            u = nu
            v = nv
            pw = w
            ph = h
            val wa = FloatArray(n)
            val ixx = FloatArray(n)
            val ixy = FloatArray(n)
            val iyy = FloatArray(n)
            val ixt = FloatArray(n)
            val iyt = FloatArray(n)
            val tmp = FloatArray(n)
            val s1 = FloatArray(n)
            val s2 = FloatArray(n)
            val s3 = FloatArray(n)
            val s4 = FloatArray(n)
            val s5 = FloatArray(n)
            for (it in 0 until 5) {
                for (y in 0 until h) for (x in 0 until w) {
                    val i = y * w + x
                    wa[i] = sample(tg, w, h, x + u[i], y + v[i])
                }
                for (y in 0 until h) for (x in 0 until w) {
                    val i = y * w + x
                    val xm = if (x > 0) i - 1 else i
                    val xp = if (x < w - 1) i + 1 else i
                    val ym = if (y > 0) i - w else i
                    val yp = if (y < h - 1) i + w else i
                    val ix = (wa[xp] - wa[xm]) * 0.5f
                    val iy = (wa[yp] - wa[ym]) * 0.5f
                    val itt = wa[i] - ref[i]
                    ixx[i] = ix * ix
                    ixy[i] = ix * iy
                    iyy[i] = iy * iy
                    ixt[i] = ix * itt
                    iyt[i] = iy * itt
                }
                box(ixx, w, h, rad, s1, tmp)
                box(ixy, w, h, rad, s2, tmp)
                box(iyy, w, h, rad, s3, tmp)
                box(ixt, w, h, rad, s4, tmp)
                box(iyt, w, h, rad, s5, tmp)
                for (i in 0 until n) {
                    val a = s1[i] + lam
                    val b = s2[i]
                    val c = s3[i] + lam
                    val d = s4[i]
                    val e = s5[i]
                    val det = a * c - b * b
                    val du = (-(c * d - b * e) / det).coerceIn(-2f, 2f)
                    val dv = (-(a * e - b * d) / det).coerceIn(-2f, 2f)
                    u[i] += du
                    v[i] += dv
                }
                u = avg(u, w, h, 1)
                v = avg(v, w, h, 1)
            }
        }
        return Flow(avg(u, fw, fh, 3), avg(v, fw, fh, 3), fw, fh)
    }
}

/** Menggambar bingkai penengah: kedua gambar digeser sesuai gerak, lalu dilebur. */
class MeshDrawer {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var verts = FloatArray(0)

    fun draw(c: Canvas, from: Bitmap, to: Bitmap, pf: PairFlow, t: Float, w: Float, h: Float, crop: Boolean) {
        val f01 = pf.f01 ?: return
        val f10 = pf.f10 ?: return
        val mx = 96
        val my = (mx * h / w).roundToInt().coerceIn(16, 224)
        val need = (mx + 1) * (my + 1) * 2
        if (verts.size != need) verts = FloatArray(need)
        // gambar awal bergeser maju sebesar t, gambar akhir bergeser mundur sebesar (1 - t)
        paint.alpha = 255
        layer(c, from, f01, t, w, h, crop, mx, my)
        paint.alpha = (t * 255f).roundToInt().coerceIn(0, 255)
        layer(c, to, f10, 1f - t, w, h, crop, mx, my)
    }

    private fun layer(c: Canvas, bmp: Bitmap, flow: Flow, k: Float, w: Float, h: Float, crop: Boolean, mx: Int, my: Int) {
        val s = if (crop) max(w / bmp.width, h / bmp.height) else min(w / bmp.width, h / bmp.height)
        val rw = bmp.width * s
        val rh = bmp.height * s
        val l = (w - rw) / 2f
        val tp = (h - rh) / 2f
        val sx = w / flow.w
        val sy = h / flow.h
        var idx = 0
        for (j in 0..my) {
            val py = tp + rh * j / my
            for (i in 0..mx) {
                val px = l + rw * i / mx
                val fx = px / sx - 0.5f
                val fy = py / sy - 0.5f
                val du = Morph.sample(flow.u, flow.w, flow.h, fx, fy) * sx * k
                val dv = Morph.sample(flow.v, flow.w, flow.h, fx, fy) * sy * k
                verts[idx++] = px + du
                verts[idx++] = py + dv
            }
        }
        c.drawBitmapMesh(bmp, mx, my, verts, 0, null, 0, paint)
    }
}
