package id.galeri.berurut

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay

private fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private val Smooth = Easing { f -> f * f * (3f - 2f * f) }

@Composable
fun PlayerScreen(
    items: List<Item>,
    settings: Settings,
    onExit: () -> Unit,
) {
    val ctx = LocalContext.current
    val n = items.size
    val dm = ctx.resources.displayMetrics
    val preloader = remember { Preloader(ctx.applicationContext, maxOf(dm.widthPixels, dm.heightPixels)) }
    DisposableEffect(Unit) { onDispose { preloader.close() } }

    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var controls by remember { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }     // gambar yang tampil penuh
    var shownIndex by remember { mutableIntStateOf(-1) }
    var incoming by remember { mutableStateOf<ImageBitmap?>(null) }  // gambar baru yang sedang muncul (pudar)
    var incomingIndex by remember { mutableIntStateOf(-1) }
    var morph by remember { mutableStateOf<MorphData?>(null) }       // transisi Menyatu yang sedang jalan
    var modeLabel by remember { mutableStateOf("") }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val fade = remember { Animatable(1f) }
    val drawer = remember { MeshDrawer() }

    // Hitungan gerak per pasangan gambar, dibuat lebih awal di latar belakang
    val pairScope = rememberCoroutineScope()
    val pairs = remember { LinkedHashMap<String, Deferred<PairFlow?>>() }
    fun pairFor(a: Int, b: Int): Deferred<PairFlow?> {
        val key = "$a>$b"
        synchronized(pairs) {
            pairs[key]?.let { return it }
            while (pairs.size >= 4) {
                val first = pairs.keys.first()
                pairs.remove(first)
            }
            val d = pairScope.async(Dispatchers.Default) {
                try {
                    val ba = preloader.get(items[a].uri).await()
                    val bb = preloader.get(items[b].uri).await()
                    if (ba == null || bb == null || viewSize.width <= 0) {
                        null
                    } else {
                        Morph.compute(ba.asAndroidBitmap(), bb.asAndroidBitmap(), viewSize.width, viewSize.height, settings.penuh)
                    }
                } catch (e: Throwable) {
                    null
                }
            }
            pairs[key] = d
            return d
        }
    }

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

    BackHandler { onExit() }

    // Tombol kendali hilang sendiri setelah 4 detik
    LaunchedEffect(controls, touch) {
        if (controls) {
            delay(4000)
            controls = false
        }
    }

    // Pemutar: tampilkan gambar, tunggu jeda, lalu lanjut. Berulang dari awal setelah gambar terakhir.
    LaunchedEffect(index) {
        val bmp = preloader.get(items[index].uri).await()

        // selesaikan transisi sebelumnya yang terpotong (misalnya karena ketukan Berikutnya)
        incoming?.let {
            shown = it
            shownIndex = incomingIndex
            incoming = null
        }
        morph?.let {
            shown = it.to
            shownIndex = it.toIndex
            morph = null
        }

        if (bmp != null && !(shown != null && shownIndex == index)) {
            val cur = shown
            if (cur == null || settings.efek == Efek.TANPA || settings.transisiMs <= 0) {
                shown = bmp
                shownIndex = index
                modeLabel = ""
            } else {
                var done = false
                modeLabel = "Pudar"
                if (settings.efek == Efek.MENYATU && shownIndex >= 0 && viewSize.width > 0) {
                    val pf = pairFor(shownIndex, index).await()
                    if (pf != null && pf.similar) {
                        // gambar lama dan baru digeser mengikuti gerak lalu dilebur
                        morph = MorphData(cur, bmp, index, pf)
                        modeLabel = "Menyatu"
                        fade.snapTo(0f)
                        fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = Smooth))
                        shown = bmp
                        shownIndex = index
                        morph = null
                        done = true
                    } else {
                        modeLabel = "Pudar (gambar berbeda jauh)"
                    }
                }
                if (!done) {
                    // gambar lama tetap penuh di bawah, gambar baru muncul di atasnya
                    incoming = bmp
                    incomingIndex = index
                    fade.snapTo(0f)
                    fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = LinearEasing))
                    shown = bmp
                    shownIndex = index
                    incoming = null
                }
            }
        }

        // siapkan gambar sekitar posisi ini
        val next = items[(index + 1) % n].uri
        val prev = items[(index - 1 + n) % n].uri
        preloader.keepOnly(setOf(items[index].uri, next, prev))
        preloader.get(next)
        if (settings.efek == Efek.MENYATU && n > 1) pairFor(index, (index + 1) % n)

        // jeda dihitung setelah transisi selesai, dan berhenti selagi dijeda
        var waited = 0L
        while (waited < settings.jedaMs) {
            delay(50)
            if (playing) waited += 50
        }
        while (!playing) delay(100)
        delay(30)
        if (n > 1) index = (index + 1) % n
    }

    val scale = if (settings.penuh) ContentScale.Crop else ContentScale.Fit

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                detectTapGestures {
                    controls = !controls
                    touch++
                }
            },
    ) {
        val m = morph
        if (m != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = fade.value
                drawIntoCanvas { cv ->
                    drawer.draw(
                        cv.nativeCanvas,
                        m.from.asAndroidBitmap(),
                        m.to.asAndroidBitmap(),
                        m.pf,
                        p,
                        size.width,
                        size.height,
                        settings.penuh,
                    )
                }
            }
        } else {
            shown?.let {
                Image(bitmap = it, contentDescription = null, contentScale = scale, modifier = Modifier.fillMaxSize())
            }
            incoming?.let {
                Image(
                    bitmap = it,
                    contentDescription = null,
                    contentScale = scale,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { this.alpha = fade.value },
                )
            }
        }

        AnimatedVisibility(
            visible = controls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xCC000000))
                    .navigationBarsPadding()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val info = "${index + 1} / $n  ·  ${items[index].name}" +
                    (if (settings.efek != Efek.TANPA && modeLabel.isNotEmpty()) "  ·  $modeLabel" else "")
                Text(info, color = Color.White, fontSize = 13.sp, maxLines = 1)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BarButton("Sebelumnya", Modifier.weight(1f)) {
                        index = (index - 1 + n) % n
                        touch++
                    }
                    BarButton(if (playing) "Jeda" else "Putar", Modifier.weight(1f)) {
                        playing = !playing
                        touch++
                    }
                    BarButton("Berikutnya", Modifier.weight(1f)) {
                        index = (index + 1) % n
                        touch++
                    }
                    BarButton("Pengaturan", Modifier.weight(1f)) { onExit() }
                }
            }
        }
    }
}

@Composable
private fun BarButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0x33FFFFFF),
            contentColor = Color.White,
        ),
    ) {
        Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}
