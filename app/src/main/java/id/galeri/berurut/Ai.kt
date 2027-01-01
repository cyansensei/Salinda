package id.galeri.berurut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Penghubung ke model RIFE (C++). */
object Rife {
    private val available = runCatching { System.loadLibrary("rifejni") }.isSuccess
    private var ready = false

    private external fun load(dir: String): Boolean
    external fun interpolate(a: ByteBuffer, b: ByteBuffer, w: Int, h: Int, t: Float, out: ByteBuffer): Boolean

    /** Salin model dari aset lalu muat. false = HP tidak mendukung. */
    @Synchronized
    fun prepare(ctx: Context): Boolean {
        if (ready) return true
        if (!available) return false
        ready = runCatching {
            val dir = File(ctx.filesDir, "rife-v4.6").apply { mkdirs() }
            for (name in listOf("flownet.param", "flownet.bin")) {
                val target = File(dir, name)
                if (!target.exists()) {
                    val tmp = File(dir, "$name.tmp")
                    ctx.assets.open("rife-v4.6/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
                    check(tmp.renameTo(target))
                }
            }
            load(dir.absolutePath)
        }.getOrDefault(false)
        return ready
    }
}

/**
 * Frame perantara disimpan di penyimpanan aplikasi per folder, jadi tiap pasangan gambar cukup dihitung sekali.
 * Jumlah frame tetap, sehingga durasi transisi dan jeda bebas diubah tanpa proses ulang.
 * Frame mengikuti bentuk dan resolusi gambar (dibatasi [limit]), bukan layar, jadi
 * orientasi dan tampilan utuh/penuh bisa diganti tanpa proses ulang.
 */
class AiCache(
    private val ctx: Context,
    folder: String,
    private val limit: Int,
) {
    private val own = folderDir(ctx, folder)
    /** jumlah frame perantara; 23 = 24 langkah */
    private val count = 23

    private fun dir(a: Uri, b: Uri): File =
        File(own, sha1("$a|${stamp(a)}|$b|${stamp(b)}|$limit|$count"))

    /** Ukuran dan waktu ubah, supaya file yang diganti dihitung ulang. */
    private fun stamp(u: Uri): String = runCatching {
        ctx.contentResolver.query(u, arrayOf("_size", "last_modified"), null, null, null)?.use {
            if (it.moveToFirst()) "${it.getString(0)},${it.getString(1)}" else ""
        }
    }.getOrNull().orEmpty()

    /** Sudah beres: frame tersimpan, atau pasangan ini memang dilewati (animasi). */
    fun has(a: Uri, b: Uri): Boolean = dir(a, b).let { File(it, "done").exists() || File(it, "skip").exists() }

    fun markSkipped(a: Uri, b: Uri) {
        val d = dir(a, b)
        d.mkdirs()
        File(d, "skip").createNewFile()
    }

    /**
     * Frame lengkap dari gambar awal sampai akhir, atau null kalau belum dihitung.
     * Untuk arah mundur dipakai hasil arah maju yang dibalik.
     */
    suspend fun frames(a: Uri, b: Uri): List<ImageBitmap>? {
        val forward = dir(a, b)
        if (File(forward, "done").exists()) return read(forward)
        val backward = dir(b, a)
        if (File(backward, "done").exists()) return read(backward)?.reversed()
        return null
    }

    /** Dekode beberapa frame sekaligus supaya cepat saat digeser beruntun. */
    private suspend fun read(d: File): List<ImageBitmap>? = coroutineScope {
        val all = (0..count + 1).map {
            async(Dispatchers.IO) { BitmapFactory.decodeFile(File(d, "$it.jpg").path)?.asImageBitmap() }
        }.awaitAll()
        if (all.any { it == null }) null else all.filterNotNull()
    }

    /**
     * Hitung semua frame untuk satu pasangan. Bisa dibatalkan di antara frame.
     * Mengembalikan sisi terpanjang yang dipakai, atau null kalau gagal.
     * Kalau HP tidak kuat di [limit], dicoba satu tingkat di bawahnya.
     */
    suspend fun build(a: Uri, b: Uri, bitmapA: Bitmap, bitmapB: Bitmap): Int? {
        val d = dir(a, b)
        if (File(d, "done").exists()) return limit
        if (!Rife.prepare(ctx)) return null
        d.mkdirs()
        for (side in listOf(limit) + listOf(1920, 1280).filter { it < limit }) {
            val ok = try {
                render(d, bitmapA, bitmapB, side)
            } catch (e: OutOfMemoryError) {
                false
            }
            if (ok) {
                File(d, "done").createNewFile()
                return side
            }
        }
        return null
    }

    private suspend fun render(d: File, bitmapA: Bitmap, bitmapB: Bitmap, side: Int): Boolean {
        // gambar kecil tidak diperbesar
        fun fitted(x: Bitmap): Pair<Int, Int> {
            val s = min(1f, side.toFloat() / max(x.width, x.height))
            return (x.width * s).roundToInt() to (x.height * s).roundToInt()
        }
        val (aw, ah) = fitted(bitmapA)
        val (bw, bh) = fitted(bitmapB)
        val width = max(2, max(aw, bw))
        val height = max(2, max(ah, bh))
        val first = place(bitmapA, width, height)
        val last = place(bitmapB, width, height)
        save(first, File(d, "0.jpg"))
        save(last, File(d, "${count + 1}.jpg"))
        val inA = rgb(first)
        val inB = rgb(last)
        val out = ByteBuffer.allocateDirect(width * height * 3)
        val rgbOut = ByteArray(width * height * 3)
        val px = IntArray(width * height)
        val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (i in 1..count) {
            coroutineContext.ensureActive()
            val start = SystemClock.elapsedRealtime()
            if (!Rife.interpolate(inA, inB, width, height, i / (count + 1f), out)) return false
            out.rewind()
            out.get(rgbOut)
            for (p in px.indices) {
                val r = rgbOut[p * 3].toInt() and 255
                val g = rgbOut[p * 3 + 1].toInt() and 255
                val bl = rgbOut[p * 3 + 2].toInt() and 255
                px[p] = Color.rgb(r, g, bl)
            }
            frame.setPixels(px, 0, width, 0, 0, width, height)
            save(frame, File(d, "$i.jpg"))
            // beri napas untuk aplikasi lain; dibaca tiap frame supaya perubahan langsung berlaku
            val rest = (SystemClock.elapsedRealtime() - start) * Prefs(ctx).intensitas().istirahat
            if (rest > 0) delay(rest)
        }
        return true
    }

    /** Gambar diletakkan utuh di tengah; kalau bentuk kedua gambar sama, tidak ada pinggir hitam. */
    private fun place(src: Bitmap, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        val s = min(width.toFloat() / src.width, height.toFloat() / src.height)
        val w = src.width * s
        val h = src.height * s
        val l = (width - w) / 2f
        val t = (height - h) / 2f
        c.drawBitmap(src, null, RectF(l, t, l + w, t + h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun rgb(bmp: Bitmap): ByteBuffer {
        val width = bmp.width
        val height = bmp.height
        val px = IntArray(width * height)
        bmp.getPixels(px, 0, width, 0, 0, width, height)
        val buf = ByteBuffer.allocateDirect(px.size * 3)
        for (p in px) {
            buf.put((p shr 16).toByte())
            buf.put((p shr 8).toByte())
            buf.put(p.toByte())
        }
        buf.rewind()
        return buf
    }

    private fun save(bmp: Bitmap, f: File) {
        f.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.JPEG, 100, it)) { "gagal menyimpan" } }
    }

    companion object {
        fun root(ctx: Context) = File(ctx.noBackupFilesDir, "ai2")

        fun folderDir(ctx: Context, folder: String) = File(root(ctx), sha1(folder))

        private fun sha1(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
