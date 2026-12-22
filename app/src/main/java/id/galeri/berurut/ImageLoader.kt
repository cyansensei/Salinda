package id.galeri.berurut

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel

object ImageLoader {

    /** Baca gambar, perkecil seperlunya agar hemat memori, dan putar sesuai orientasi EXIF. */
    fun decode(ctx: Context, uri: Uri, maxSide: Int): Bitmap? {
        return try {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return null

            val target = (maxSide * 0.7).toInt().coerceAtLeast(1)
            var sample = 1
            while (longest / (sample * 2) >= target) sample *= 2

            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            rotate(bmp, orientationOf(ctx, uri))
        } catch (e: Throwable) {
            null
        }
    }

    private fun orientationOf(ctx: Context, uri: Uri): Int {
        return try {
            ctx.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun rotate(bmp: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(-90f)
                m.postScale(-1f, 1f)
            }
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }
}

/** Menyiapkan gambar berikutnya di latar belakang agar pergantian tidak tersendat. */
class Preloader(private val ctx: Context, private val maxSide: Int) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<Uri, Deferred<Media?>>()

    @Synchronized
    fun get(item: Item): Deferred<Media?> =
        jobs.getOrPut(item.uri) { scope.async { load(item) } }

    private fun load(item: Item): Media? {
        if (item.video) return Media.Video(item.uri)
        if (Build.VERSION.SDK_INT >= 28) {
            val duration = runCatching {
                ctx.contentResolver.openInputStream(item.uri)?.use { animationDurationMs(it) }
            }.getOrNull() ?: 0L
            if (duration > 0) {
                decodeAnimated(ctx, item.uri, maxSide)?.let { return Media.Animated(it, duration) }
            }
        }
        return ImageLoader.decode(ctx, item.uri, maxSide)?.let { Media.Still(it.asImageBitmap()) }
    }

    /** Lupakan animasi yang sudah diputar, supaya nanti mulai lagi dari awal. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized
    fun dropAnimated(uri: Uri) {
        val job = jobs[uri] ?: return
        if (job.isCompleted && !job.isCancelled && job.getCompleted() is Media.Animated) jobs.remove(uri)
    }

    /** Buang gambar yang tidak lagi dekat dengan posisi sekarang. */
    @Synchronized
    fun keepOnly(keep: Set<Uri>) {
        val it = jobs.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key !in keep) {
                e.value.cancel()
                it.remove()
            }
        }
    }

    fun close() {
        scope.cancel()
    }
}
