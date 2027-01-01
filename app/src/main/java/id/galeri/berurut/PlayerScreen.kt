package id.galeri.berurut

import android.app.Activity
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
private class Frame(val index: Int, val bitmap: ImageBitmap)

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

        val bitmap = preloader.get(items[index]).await()
        if (bitmap != null && shown?.index != index) {
            val next = Frame(index, bitmap)
            if (shown != null && settings.efek == Efek.PUDAR && settings.transisiMs > 0) {
                // gambar lama tetap penuh di bawah, gambar baru muncul di atasnya
                fade.snapTo(0f)
                incoming = next
                fade.animateTo(1f, tween(settings.transisiMs.toInt(), easing = LinearEasing))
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
        val hold = if (bitmap == null) maxOf(settings.jedaMs, 1000L) else settings.jedaMs
        var waited = 0L
        while (waited < hold) {
            delay(50)
            if (playing && resumed) waited += 50
        }
        while (!playing || !resumed) delay(100)
        delay(30)
        if (n > 1) index = (index + 1) % n
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                // menu tetap tampil sampai layar diketuk lagi
                detectTapGestures { controls = !controls }
            },
    ) {
        listOfNotNull(shown, incoming).forEach { frame ->
            val isIncoming = frame === incoming
            Image(
                bitmap = frame.bitmap,
                contentDescription = null,
                contentScale = if (settings.penuh) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = if (isIncoming) fade.value else 1f },
            )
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
                val info = "${index + 1} / $n  ·  ${items[index].name}"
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
