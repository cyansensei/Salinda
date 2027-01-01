package id.galeri.berurut

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** Tombol + di kanan bawah; diketuk berputar jadi x dan memunculkan pilihan satu per satu. */
@Composable
fun SpeedDial(open: Boolean, onToggle: () -> Unit, onFolder: () -> Unit, onGroup: () -> Unit) {
    val turn by animateFloatAsState(if (open) 135f else 0f, spring(dampingRatio = 0.55f, stiffness = 380f), label = "putar")
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xB3000000))
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onToggle),
            )
        }
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).systemBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            DialItem(open, 60, "Tambah kategori", onGroup)
            DialItem(open, 0, "Tambah folder", onFolder)
            FloatingActionButton(
                onClick = onToggle,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Text("+", fontSize = 30.sp, modifier = Modifier.graphicsLayer { rotationZ = turn }) }
        }
    }
}

@Composable
private fun DialItem(open: Boolean, delayMs: Int, label: String, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(180, delayMs)) +
            slideInVertically(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) { it * 2 } +
            scaleIn(tween(220, delayMs), initialScale = 0.6f),
        exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it } + scaleOut(tween(160), targetScale = 0.6f),
    ) {
        ExtendedFloatingActionButton(onClick = onClick) { Text(label) }
    }
}

/**
 * Isi kelompok keluar dari tumpukannya lalu mengambang. Sedikit kartu disusun seperti kipas,
 * lebih dari empat jadi grid. Ketuk kartu untuk membuka, tekan lama untuk mengeluarkan.
 */
@Composable
fun GroupOverlay(
    folders: List<Folder>,
    from: TransformOrigin,
    onClose: () -> Unit,
    onOpen: (String, TransformOrigin) -> Unit,
    onRemove: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val root = LocalView.current
    val dim = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { dim.animateTo(1f, tween(220)) }

    fun close() {
        if (closing || chosen != null) return
        closing = true
        scope.launch {
            dim.animateTo(0f, tween(260))
            onClose()
        }
    }
    BackHandler { close() }

    fun choose(uri: String, center: TransformOrigin) {
        if (closing || chosen != null) return
        chosen = uri
        scope.launch {
            delay(220)
            onOpen(uri, center)
        }
    }

    val card: @Composable (Int, Folder, Float, Modifier) -> Unit = { i, f, tilt, modifier ->
        FloatingCard(
            index = i,
            folder = f.uri,
            tilt = tilt,
            origin = Offset(from.pivotFractionX * root.width, from.pivotFractionY * root.height),
            closing = closing,
            chosen = chosen,
            modifier = modifier,
            onClick = { c -> choose(f.uri, TransformOrigin(c.x / root.width, c.y / root.height)) },
            onLongClick = { onRemove(f.uri) },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = dim.value }
                .background(Color(0xE0080C0A))
                .clickable(remember { MutableInteractionSource() }, indication = null) { close() },
        )
        if (folders.size in 1..4) {
            val width = maxWidth * 0.38f
            folders.forEachIndexed { i, f ->
                val side = i - (folders.size - 1) / 2f
                key(f.uri) {
                    card(
                        i,
                        f,
                        side * 9f,
                        Modifier
                            .align(Alignment.Center)
                            .offset(x = maxWidth * 0.2f * side, y = 14.dp * (side * side))
                            .width(width),
                    )
                }
            }
        } else if (folders.size > 4) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().heightIn(max = maxHeight * 0.7f),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(folders, key = { _, f -> f.uri }) { i, f -> card(i, f, 0f, Modifier) }
            }
        }
        Text(
            if (folders.isEmpty()) "Kelompok ini masih kosong.\nSeret folder ke sini dari halaman utama."
            else "Pilih folder · tekan lama untuk mengeluarkan",
            modifier = Modifier
                .align(if (folders.isEmpty()) Alignment.Center else Alignment.BottomCenter)
                .systemBarsPadding()
                .padding(32.dp)
                .graphicsLayer { alpha = dim.value },
            color = Color.White.copy(alpha = 0.75f),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FloatingCard(
    index: Int,
    folder: String,
    tilt: Float,
    origin: Offset,
    closing: Boolean,
    chosen: String?,
    modifier: Modifier,
    onClick: (Offset) -> Unit,
    onLongClick: () -> Unit,
) {
    val ctx = LocalContext.current.applicationContext
    LaunchedEffect(folder) { Thumbs.load(ctx, folder) }
    var center by remember { mutableStateOf(Offset.Unspecified) }
    val fly = remember { Animatable(0f) }
    LaunchedEffect(closing) {
        if (closing) {
            fly.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
        } else {
            delay(minOf(index, 11) * 45L)
            fly.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 260f))
        }
    }
    val wave by rememberInfiniteTransition(label = "apung").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
        label = "gelombang",
    )
    val pick by animateFloatAsState(if (chosen == folder) 1f else 0f, tween(220), label = "pilih")
    val fade by animateFloatAsState(if (chosen != null && chosen != folder) 0.15f else 1f, tween(180), label = "redup")
    val shape = RoundedCornerShape(14.dp)

    // posisi diukur di lapisan luar supaya tidak ikut bergerak bersama animasinya
    Box(modifier.onGloballyPositioned { center = it.boundsInRoot().center }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .graphicsLayer {
                    val p = fly.value
                    val known = center != Offset.Unspecified
                    if (known) {
                        translationX = (origin.x - center.x) * (1f - p)
                        translationY = (origin.y - center.y) * (1f - p) + sin(wave + index * 1.3f) * 5.dp.toPx() * p
                    }
                    rotationZ = tilt * p * (1f - pick)
                    val scale = 0.45f + 0.55f * p + 0.18f * pick
                    scaleX = scale
                    scaleY = scale
                    alpha = if (known) p.coerceIn(0f, 1f) * fade else 0f
                }
                .shadow(18.dp, shape)
                .clip(shape)
                .background(Color(0xFF1F2823))
                .combinedClickable(onClick = { onClick(center) }, onLongClick = onLongClick),
        ) {
            Thumbs.get(folder)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
}
