package id.galeri.berurut

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    var shown by remember { mutableStateOf<Frame?>(null) }           // media yang tampil penuh
    var incoming by remember { mutableStateOf<Frame?>(null) }        // media baru yang sedang muncul
    var resumed by remember { mutableStateOf(true) }                 // false saat aplikasi di latar belakang
    var morph by remember { mutableStateOf<MorphData?>(null) }       // transisi Menyatu yang sedang jalan
    var aiFrames by remember { mutableStateOf<List<ImageBitmap>?>(null) } // transisi AI yang sedang jalan
    var aiStatus by remember { mutableStateOf("") }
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
                    val ba = (preloader.get(items[a]).await() as? Media.Still)?.bitmap
                    val bb = (preloader.get(items[b]).await() as? Media.Still)?.bitmap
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

    val aiCache = remember(viewSize) {
        if (settings.efek == Efek.AI && settings.transisiMs > 0 && viewSize.width > 0) {
            AiCache(ctx.applicationContext, viewSize.width, viewSize.height, settings.penuh, settings.transisiMs)
        } else {
            null
        }
    }
    // frame AI untuk perpindahan berikutnya, dimuat lebih awal
    val aiNext = remember { HashMap<String, List<ImageBitmap>>() }

    // Hitung frame AI di latar belakang, mulai dari posisi awal, satu pasangan demi satu
    LaunchedEffect(aiCache) {
        val cache = aiCache ?: return@LaunchedEffect
        val pairsToDo = (0 until n).map { (index + it) % n }
            .map { items[it] to items[(it + 1) % n] }
            .filter { (a, b) -> n > 1 && !a.video && !b.video }
        withContext(Dispatchers.Default) {
            if (!Rife.prepare(ctx.applicationContext)) {
                aiStatus = "AI tidak didukung di HP ini"
                return@withContext
            }
            var done = 0
            var failed = 0
            for ((a, b) in pairsToDo) {
                ensureActive()
                aiStatus = "AI siap $done/${pairsToDo.size}"
                val ok = try {
                    cache.has(a.uri, b.uri) || run {
                        // dekode terpisah supaya tidak terbuang oleh pemutar; animasi dilewati
                        val moving = listOf(a, b).any { item ->
                            (ctx.contentResolver.openInputStream(item.uri)?.use { animationDurationMs(it) } ?: 0L) > 0
                        }
                        val x = if (moving) null else ImageLoader.decode(ctx, a.uri, 1600)
                        val y = if (moving) null else ImageLoader.decode(ctx, b.uri, 1600)
                        x != null && y != null && cache.build(a.uri, b.uri, x, y)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    false
                }
                if (ok) done++ else failed++
            }
            aiStatus = "AI siap $done/${pairsToDo.size}" + (if (failed > 0) " ($failed dilewati)" else "")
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

    // Video dan animasi berhenti saat aplikasi ditinggalkan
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

    // Pemutar: tampilkan media, tunggu jeda (atau video habis), lalu lanjut. Berulang dari awal setelah yang terakhir.
    LaunchedEffect(index) {
        // selesaikan transisi sebelumnya yang terpotong (misalnya karena ketukan Berikutnya)
        incoming?.let {
            if (it.ready.isCompleted) shown = it
            incoming = null
        }
        aiFrames = null
        morph?.let {
            shown = Frame(it.toIndex, Media.Still(it.to))
            morph = null
        }

        val media = preloader.get(items[index]).await()
        var failed = media == null
        var transitionMs = 0L

        if (media != null && shown?.index != index) {
            val old = shown
            val oldMedia = old?.media
            val animate = old != null && settings.efek != Efek.TANPA && settings.transisiMs > 0
            var done = false
            modeLabel = if (animate) "Pudar" else ""

            if (animate && settings.efek == Efek.MENYATU && viewSize.width > 0 &&
                oldMedia is Media.Still && media is Media.Still
            ) {
                val pf = pairFor(old!!.index, index).await()
                if (pf != null && pf.similar) {
                    // gambar lama dan baru digeser mengikuti gerak lalu dilebur
                    morph = MorphData(oldMedia.bitmap, media.bitmap, index, pf)
                    modeLabel = "Menyatu"
                    fade.snapTo(0f)
                    fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = Smooth))
                    shown = Frame(index, media)
                    morph = null
                    done = true
                } else {
                    modeLabel = "Pudar (gambar berbeda jauh)"
                }
            }

            if (animate && settings.efek == Efek.AI && oldMedia is Media.Still && media is Media.Still) {
                val from = items[old!!.index].uri
                val to = items[index].uri
                val frames = aiNext["$from>$to"]
                    ?: withContext(Dispatchers.IO) { aiCache?.frames(from, to) }
                if (frames != null) {
                    fade.snapTo(0f)
                    aiFrames = frames
                    modeLabel = "AI"
                    fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = LinearEasing))
                    shown = Frame(index, media)
                    aiFrames = null
                    done = true
                } else {
                    modeLabel = "Pudar (AI belum siap)"
                }
            }

            if (!done) {
                // media lama tetap penuh di bawah, media baru muncul di atasnya setelah siap
                val next = Frame(index, media)
                fade.snapTo(0f)
                incoming = next
                if (withTimeoutOrNull(5000) { next.ready.await() } == true) {
                    if (animate) {
                        transitionMs = settings.transisiMs
                        fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = LinearEasing))
                    }
                    shown = next
                } else {
                    failed = true
                    modeLabel = "Tidak bisa diputar"
                }
                incoming = null
            }
        }

        // siapkan media sekitar posisi ini
        val nextItem = items[(index + 1) % n]
        val prevItem = items[(index - 1 + n) % n]
        preloader.keepOnly(setOf(items[index].uri, nextItem.uri, prevItem.uri))
        if (n > 1) {
            preloader.dropAnimated(prevItem.uri)
            preloader.get(nextItem)
            if (settings.efek == Efek.MENYATU && !items[index].video && !nextItem.video) {
                pairFor(index, (index + 1) % n)
            }
        }

        aiNext.clear()

        val current = shown?.takeIf { it.index == index }
        // muat frame AI berikutnya selagi gambar ini tampil
        val preloadStart = System.currentTimeMillis()
        if (n > 1 && aiCache != null) {
            val from = items[index].uri
            val to = nextItem.uri
            withContext(Dispatchers.IO) { aiCache.frames(from, to) }?.let { aiNext["$from>$to"] = it }
        }
        val preloadMs = System.currentTimeMillis() - preloadStart

        if (!failed && current != null && current.media is Media.Video) {
            // video diputar sampai habis, jeda tidak dipakai
            current.finished.await()
        } else {
            val hold = when {
                failed -> maxOf(settings.jedaMs, 1000L)
                media is Media.Animated -> {
                    // minimal satu putaran penuh, lalu genapkan ke putaran berikutnya sampai lewat jeda
                    val d = media.durationMs
                    val loops = maxOf(1L, (settings.jedaMs + d - 1) / d)
                    maxOf(0L, loops * d - transitionMs)
                }
                else -> maxOf(0L, settings.jedaMs - preloadMs)
            }
            // dihitung setelah transisi selesai, dan berhenti selagi dijeda
            var waited = 0L
            while (waited < hold) {
                delay(50)
                if (playing && resumed) waited += 50
            }
        }
        while (!playing || !resumed) delay(100)
        delay(30)
        if (n > 1) index = (index + 1) % n
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                // menu tetap tampil sampai layar diketuk lagi
                detectTapGestures { controls = !controls }
            },
    ) {
        val m = morph
        val ai = aiFrames
        if (ai != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val i = (fade.value * (ai.size - 1)).toInt().coerceIn(0, ai.size - 1)
                drawImage(ai[i], dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            }
        } else if (m != null) {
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
            // key per Frame: video tidak mulai ulang saat berpindah dari "incoming" ke "shown"
            listOfNotNull(shown, incoming).forEach { frame ->
                key(frame) {
                    val isIncoming = frame === incoming
                    MediaLayer(
                        frame = frame,
                        play = playing && resumed && frame === (incoming ?: shown),
                        sound = settings.suara,
                        loop = n == 1,
                        crop = settings.penuh,
                        // tidak boleh benar-benar 0, supaya permukaan video tetap dibuat
                        modifier = Modifier.graphicsLayer {
                            this.alpha = if (isIncoming) maxOf(fade.value, 0.01f) else 1f
                        },
                    )
                }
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
                    (if (settings.efek == Efek.AI && aiStatus.isNotEmpty()) "  ·  $aiStatus" else "") +
                    (if (settings.efek != Efek.TANPA && modeLabel.isNotEmpty()) "  ·  $modeLabel" else "")
                (incoming ?: shown)?.let { if (it.durationMs > 0) ProgressLine(it) }
                Text(info, color = Color.White, fontSize = 13.sp, maxLines = 2)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BarButton("Sebelumnya", Modifier.weight(1f)) {
                        index = (index - 1 + n) % n
                    }
                    BarButton(if (playing) "Jeda" else "Putar", Modifier.weight(1f)) {
                        playing = !playing
                    }
                    BarButton("Berikutnya", Modifier.weight(1f)) {
                        index = (index + 1) % n
                    }
                    BarButton("Pengaturan", Modifier.weight(1f)) { onExit() }
                }
            }
        }
    }
}

/** Bar tipis untuk video, GIF, dan WebP animasi; terisi dari kanan ke kiri. */
@Composable
private fun ProgressLine(frame: Frame) {
    val duration = frame.durationMs
    val position = frame.positionMs.coerceIn(0L, duration)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(3.dp)
                .background(Color(0x40FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(position.toFloat() / duration)
                    .fillMaxHeight()
                    .background(Color(0xFF3FC79C)),
            )
        }
        Text("${clock(position)} / ${clock(duration)}", color = Color.White, fontSize = 11.sp)
    }
}

/** 2400 -> "2,4 dtk", 75000 -> "1:15" */
private fun clock(ms: Long): String =
    if (ms < 60_000) "${ms / 1000},${ms % 1000 / 100} dtk"
    else "${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"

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
