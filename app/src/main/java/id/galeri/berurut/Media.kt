package id.galeri.berurut

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

sealed interface Media {
    class Still(val bitmap: ImageBitmap) : Media
    class Animated(val drawable: Drawable, val durationMs: Long) : Media
    class Video(val uri: Uri) : Media
}

/** Satu media yang sedang tampil di layar. */
class Frame(val index: Int, val media: Media) {
    /** true = sudah siap dilihat, false = gagal diputar */
    val ready = CompletableDeferred<Boolean>()
    /** selesai saat video mencapai akhir */
    val finished = CompletableDeferred<Unit>()
    /** posisi dan panjang putaran untuk bar progres; panjang 0 = tidak ada bar */
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf((media as? Media.Animated)?.durationMs ?: 0L)

    init {
        if (media !is Media.Video) ready.complete(true)
    }
}

/** GIF / WebP animasi (Android 9 ke atas). */
@RequiresApi(Build.VERSION_CODES.P)
fun decodeAnimated(ctx: Context, uri: Uri, maxSide: Int): Drawable? = try {
    val source = ImageDecoder.createSource(ctx.contentResolver, uri)
    ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
        val longest = max(info.size.width, info.size.height)
        if (longest > maxSide) {
            val s = maxSide.toFloat() / longest
            decoder.setTargetSize(
                max(1, (info.size.width * s).toInt()),
                max(1, (info.size.height * s).toInt()),
            )
        }
    }
} catch (e: Throwable) {
    null
}

@Composable
fun MediaLayer(
    frame: Frame,
    play: Boolean,
    sound: Boolean,
    loop: Boolean,
    crop: Boolean,
    modifier: Modifier = Modifier,
) {
    when (val media = frame.media) {
        is Media.Still -> Image(
            bitmap = media.bitmap,
            contentDescription = null,
            contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            modifier = modifier.fillMaxSize(),
        )
        is Media.Animated -> {
            // Android tidak memberi tahu posisi animasi, jadi dihitung dari waktu putar
            LaunchedEffect(frame, play) {
                if (play && Build.VERSION.SDK_INT >= 28) {
                    var last = withFrameMillis { it }
                    var total = frame.positionMs
                    while (true) {
                        val now = withFrameMillis { it }
                        total = (total + now - last) % media.durationMs
                        last = now
                        frame.positionMs = total
                    }
                }
            }
            AndroidView(
            factory = { ImageView(it).apply { setImageDrawable(media.drawable) } },
            update = { view ->
                view.scaleType = if (crop) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                if (Build.VERSION.SDK_INT >= 28) {
                    (media.drawable as? AnimatedImageDrawable)?.let {
                        it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        if (play) it.start() else it.stop()
                    }
                }
            },
            modifier = modifier.fillMaxSize(),
            )
        }
        is Media.Video -> {
            val ctx = LocalContext.current
            val video = remember(frame) { VideoController(ctx.applicationContext, media.uri, frame) }
            LaunchedEffect(video, play) {
                while (play) {
                    video.reportPosition()
                    delay(50)
                }
            }
            AndroidView(
                factory = {
                    TextureView(it).apply {
                        isOpaque = false
                        video.view = this
                        surfaceTextureListener = video
                    }
                },
                update = { video.update(play, sound, loop, crop) },
                onRelease = { video.release() },
                modifier = modifier.fillMaxSize(),
            )
        }
    }
}

private class VideoController(
    private val ctx: Context,
    private val uri: Uri,
    private val frame: Frame,
) : TextureView.SurfaceTextureListener {
    var view: TextureView? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var rendered = false
    private var position = 0
    private var play = false
    private var sound = true
    private var loop = false
    private var crop = false

    fun update(play: Boolean, sound: Boolean, loop: Boolean, crop: Boolean) {
        this.play = play
        this.sound = sound
        this.loop = loop
        this.crop = crop
        apply()
    }

    fun reportPosition() {
        val p = player ?: return
        if (!prepared || frame.finished.isCompleted) return
        runCatching { frame.positionMs = p.currentPosition.toLong() }
    }

    private fun apply() {
        val p = player ?: return
        if (!prepared) return
        runCatching {
            val volume = if (sound) 1f else 0f
            p.setVolume(volume, volume)
            p.isLooping = loop
            transform()
            // Sebelum bingkai pertama muncul, jangan dijeda dulu
            if (play && !frame.finished.isCompleted) {
                if (!p.isPlaying) p.start()
            } else if (rendered && p.isPlaying) {
                p.pause()
            }
        }
    }

    /** Atur agar video utuh atau memenuhi layar, tanpa gepeng. */
    private fun transform() {
        val v = view ?: return
        val p = player ?: return
        val vw = p.videoWidth.toFloat()
        val vh = p.videoHeight.toFloat()
        if (vw <= 0 || vh <= 0 || v.width <= 0 || v.height <= 0) return
        val sx = v.width / vw
        val sy = v.height / vh
        val s = if (crop) max(sx, sy) else min(sx, sy)
        val m = Matrix()
        m.setScale(vw * s / v.width, vh * s / v.height, v.width / 2f, v.height / 2f)
        v.setTransform(m)
    }

    private fun fail() {
        frame.ready.complete(false)
        frame.finished.complete(Unit)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val s = Surface(texture)
        surface = s
        val p = MediaPlayer()
        player = p
        try {
            p.setSurface(s)
            p.setDataSource(ctx, uri)
            p.setOnPreparedListener {
                prepared = true
                frame.durationMs = it.duration.toLong().coerceAtLeast(0L)
                if (position > 0) it.seekTo(position)
                val volume = if (sound) 1f else 0f
                it.setVolume(volume, volume)
                transform()
                it.start()
            }
            p.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    rendered = true
                    frame.ready.complete(true)
                    apply()
                }
                false
            }
            p.setOnVideoSizeChangedListener { _, _, _ -> transform() }
            p.setOnCompletionListener {
                frame.positionMs = frame.durationMs
                frame.finished.complete(Unit)
            }
            p.setOnErrorListener { _, _, _ ->
                fail()
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            fail()
        }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = transform()

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    fun release() {
        player?.let { p ->
            if (prepared) position = runCatching { p.currentPosition }.getOrDefault(0)
            p.release()
        }
        player = null
        prepared = false
        rendered = false
        surface?.release()
        surface = null
    }
}
