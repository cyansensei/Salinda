package id.galeri.berurut

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import android.app.Activity
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Satu gambar yang sedang tampil di layar. */
private class Frame(val index: Int, val pic: Pic)

@Composable
fun PlayerScreen(
    items: List<Item>,
    settings: Settings,
    start: Int,
    onIndex: (Int) -> Unit,
    onExit: () -> Unit,
) {
    val ctx = LocalContext.current
    val n = items.size
    val dm = ctx.resources.displayMetrics
    val preloader = remember { Preloader(ctx.applicationContext, maxOf(dm.widthPixels, dm.heightPixels)) }
    DisposableEffect(Unit) { onDispose { preloader.close() } }

    var index by remember { mutableIntStateOf(start.coerceIn(0, n - 1)) }
    var forward by remember { mutableStateOf(true) }                 // arah transisi
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var touching by remember { mutableStateOf(false) }

    fun go(step: Int) {
        forward = step > 0
        index = (index + step + n) % n
    }
    var playing by remember { mutableStateOf(true) }
    var controls by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Frame?>(null) }           // media yang tampil penuh
    var incoming by remember { mutableStateOf<Frame?>(null) }        // media baru yang sedang muncul
    var resumed by remember { mutableStateOf(true) }                 // false saat aplikasi di latar belakang
    val fade = remember { Animatable(1f) }

    // Layar penuh sungguhan dan layar tetap menyala selama tayangan
    DisposableEffect(Unit) {
        val activity = ctx.findActivity()
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Tayangan berhenti saat aplikasi ditinggalkan
    DisposableEffect(Unit) {
        val lifecycle = (ctx.findActivity() as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    BackHandler { onExit() }

    // Pemutar: tampilkan gambar, tunggu jeda, lalu lanjut. Berulang dari awal setelah yang terakhir.
    LaunchedEffect(index) {
        // selesaikan transisi sebelumnya yang terpotong (misalnya karena ketukan Berikutnya)
        incoming?.let {
            shown = it
            incoming = null
        }

        zoom = 1f
        pan = Offset.Zero
        onIndex(index)
        val pic = preloader.get(items[index]).await()
        if (pic != null && shown?.index != index) {
            val next = Frame(index, pic)
            if (shown != null && settings.efek != Efek.TANPA && settings.transisiMs > 0) {
                fade.snapTo(0f)
                incoming = next
                fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = if (settings.efek == Efek.PUDAR) LinearEasing else FastOutSlowInEasing))
            }
            shown = next
            incoming = null
        }

        // siapkan gambar sekitar posisi ini
        val nextItem = items[(index + 1) % n]
        val prevItem = items[(index - 1 + n) % n]
        preloader.keepOnly(setOf(items[index].uri, nextItem.uri, prevItem.uri))
        if (n > 1) preloader.get(nextItem)

        // dihitung setelah transisi selesai, dan berhenti selagi dijeda
        val hold = if (pic == null) maxOf(settings.jedaMs, 1000L) else settings.jedaMs
        var waited = 0L
        while (waited < hold) {
            delay(50)
            if (playing && resumed && !touching && zoom == 1f) waited += 50
        }
        while (!playing || !resumed || touching || zoom > 1f) delay(100)
        delay(30)
        if (n > 1) go(1)
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(n) {
                // ketuk: menu; geser: ganti gambar; dua jari: perbesar
                awaitEachGesture {
                    awaitFirstDown()
                    touching = true
                    var moved = Offset.Zero
                    var pinched = false
                    var dragged = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed }) {
                                dragged = true
                                pinched = true
                            }
                            val fingers = event.changes.count { it.pressed }
                            if (fingers == 0) break
                            val step = event.calculatePan()
                            if (fingers >= 2) {
                                pinched = true
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                            } else {
                                moved += step
                                if (moved.getDistance() > viewConfiguration.touchSlop) dragged = true
                            }
                            val maxX = size.width * (zoom - 1f) / 2f
                            val maxY = size.height * (zoom - 1f) / 2f
                            pan = Offset((pan.x + step.x).coerceIn(-maxX, maxX), (pan.y + step.y).coerceIn(-maxY, maxY))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        if (zoom < 1.05f) {
                            zoom = 1f
                            pan = Offset.Zero
                        }
                        if (!pinched && !dragged) {
                            controls = !controls
                        } else if (!pinched && zoom == 1f && abs(moved.x) > size.width * 0.12f && abs(moved.x) > abs(moved.y)) {
                            go(if (moved.x < 0) 1 else -1)
                        }
                    } finally {
                        touching = false
                    }
                }
            },
    ) {
        val old = shown
        val next = incoming
        // balik halaman mundur: halaman baru menutup; maju: halaman lama terbuka di atas
        val flipBack = settings.efek == Efek.BUKU && !forward
        val layers = if (settings.efek == Efek.BUKU && forward && next != null) listOfNotNull(next, old)
        else listOfNotNull(old, next)
        layers.forEach { frame ->
            key(frame) {
                val isNext = frame === next
                Page(
                    pic = frame.pic,
                    penuh = settings.penuh,
                    blur = settings.blur,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (next == null) return@graphicsLayer
                            val t = fade.value
                            val sign = if (forward) 1f else -1f
                            when (settings.efek) {
                                Efek.PUDAR -> if (isNext) alpha = t
                                Efek.GESER -> translationX = sign * size.width * (if (isNext) 1f - t else -t)
                                Efek.ZOOM -> {
                                    val sc = if (isNext) (if (forward) 0.8f + 0.2f * t else 1.2f - 0.2f * t) else 1f
                                    scaleX = sc
                                    scaleY = sc
                                    if (isNext) alpha = t
                                }
                                Efek.BUKU -> if (isNext == flipBack) {
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    rotationY = -90f * (if (flipBack) 1f - t else t)
                                    cameraDistance = 24f * density
                                }
                                Efek.TANPA -> Unit
                            }
                        },
                    imageModifier = Modifier.graphicsLayer {
                        if (frame.index == index) {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = controls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            // gradasi tipis yang memudar ke atas, tanpa kotak bertepi tegas
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xD9000000)))
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 8.dp, top = 36.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ControlButton(PlayerIcon.PREVIOUS, Modifier.weight(1f).height(48.dp)) { go(-1) }
                    ControlButton(if (playing) PlayerIcon.PAUSE else PlayerIcon.PLAY, Modifier.size(56.dp), primary = true) {
                        playing = !playing
                    }
                    ControlButton(PlayerIcon.NEXT, Modifier.weight(1f).height(48.dp)) { go(1) }
                    ControlButton(PlayerIcon.SETTINGS, Modifier.size(40.dp), bare = true) { onExit() }
                }
                Text("${index + 1} / $n", color = Color(0xFFCFCFCF), fontSize = 12.sp)
            }
        }
    }
}

private enum class PlayerIcon { PREVIOUS, PLAY, PAUSE, NEXT, SETTINGS }

@Composable
private fun ControlButton(
    icon: PlayerIcon,
    modifier: Modifier,
    primary: Boolean = false,
    bare: Boolean = false,
    onClick: () -> Unit,
) {
    val back = when {
        primary -> Color(0xFFF0F0F0)
        bare -> Color.Transparent
        else -> Color(0xB32E2E2E)
    }
    val ink = if (primary) Color(0xFF111111) else Color(0xFFF0F0F0)
    Box(
        modifier.clip(CircleShape).background(back).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val w = size.width
            fun triangle(left: Float, right: Float) = Path().apply {
                moveTo(left, w * 0.18f)
                lineTo(right, w * 0.5f)
                lineTo(left, w * 0.82f)
                close()
            }
            fun bar(x: Float, width: Float) =
                drawRoundRect(ink, Offset(x, w * 0.18f), Size(width, w * 0.64f), CornerRadius(width / 2))
            when (icon) {
                PlayerIcon.PLAY -> drawPath(triangle(w * 0.24f, w * 0.86f), ink)
                PlayerIcon.PAUSE -> {
                    bar(w * 0.24f, w * 0.17f)
                    bar(w * 0.59f, w * 0.17f)
                }
                PlayerIcon.NEXT -> {
                    drawPath(triangle(w * 0.18f, w * 0.68f), ink)
                    bar(w * 0.72f, w * 0.12f)
                }
                PlayerIcon.PREVIOUS -> {
                    drawPath(triangle(w * 0.82f, w * 0.32f), ink)
                    bar(w * 0.16f, w * 0.12f)
                }
                // dua penggeser
                PlayerIcon.SETTINGS -> {
                    val thick = w * 0.09f
                    for ((y, knob) in listOf(0.32f to 0.68f, 0.68f to 0.32f)) {
                        drawLine(ink, Offset(w * 0.08f, w * y), Offset(w * 0.92f, w * y), thick, StrokeCap.Round)
                        drawCircle(ink, w * 0.13f, Offset(w * knob, w * y))
                    }
                }
            }
        }
    }
}

/** Satu halaman penuh: latar (hitam atau buram) dan gambarnya. */
@Composable
private fun Page(pic: Pic, penuh: Boolean, blur: Boolean, modifier: Modifier, imageModifier: Modifier) {
    Box(modifier.background(Color.Black)) {
        if (blur && !penuh) {
            Image(pic.backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        }
        Image(
            bitmap = pic.image,
            contentDescription = null,
            contentScale = if (penuh) ContentScale.Crop else ContentScale.Fit,
            modifier = imageModifier.fillMaxSize(),
        )
    }
}
