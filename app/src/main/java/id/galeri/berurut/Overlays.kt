package id.galeri.berurut

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.Canvas
import kotlin.math.abs
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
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

private val RoundSize = 48.dp

/** Tombol bulat dengan tanda tambah tipis berujung halus. */
@Composable
private fun PlusButton(turn: Float, onClick: () -> Unit) {
    Box(
        Modifier.size(RoundSize).shadow(6.dp, CircleShape).clip(CircleShape).background(ButtonColor).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp).graphicsLayer { rotationZ = turn }) {
            val thick = 1.8.dp.toPx()
            val middle = size.width / 2
            drawLine(Color.White, Offset(thick / 2, middle), Offset(size.width - thick / 2, middle), thick, StrokeCap.Round)
            drawLine(Color.White, Offset(middle, thick / 2), Offset(middle, size.height - thick / 2), thick, StrokeCap.Round)
        }
    }
}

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
            PlusButton(turn, onToggle)
        }
    }
}

@Composable
private fun DialItem(
    open: Boolean,
    delayMs: Int,
    label: String,
    onClick: () -> Unit,
    fromTop: Boolean = false,
) {
    val side = if (fromTop) -1 else 1
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(180, delayMs)) +
            slideInVertically(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) { it * 2 * side } +
            scaleIn(tween(220, delayMs), initialScale = 0.6f),
        exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it * side } + scaleOut(tween(160), targetScale = 0.6f),
    ) {
        ExtendedFloatingActionButton(
            onClick = onClick,
            shape = CircleShape,
            containerColor = ButtonColor,
            contentColor = Color.White,
        ) {
            Text(label)
        }
    }
}

/** Kartu yang terakhir di depan, supaya tidak balik ke awal setelah membuka folder. */
private var lastFront = ""

private val ButtonColor = Color(0xFF2E2E2E)

/** Lingkaran kecil dengan dua garis rata kanan; saat dibuka garis bawah memanjang. */
@Composable
private fun MenuButton(open: Boolean, onClick: () -> Unit) {
    val short by animateFloatAsState(if (open) 1f else 0.63f, spring(dampingRatio = 0.55f, stiffness = 380f), label = "garis")
    Box(
        Modifier.size(RoundSize).shadow(6.dp, CircleShape).clip(CircleShape).background(ButtonColor).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.width(18.dp).height(10.dp)) {
            val thick = 1.8.dp.toPx()
            val top = thick / 2
            val bottom = size.height - thick / 2
            drawLine(Color.White, Offset(thick / 2, top), Offset(size.width - thick / 2, top), thick, StrokeCap.Round)
            val start = size.width - size.width * short + thick / 2
            drawLine(Color.White, Offset(start, bottom), Offset(size.width - thick / 2, bottom), thick, StrokeCap.Round)
        }
    }
}

/** Tombol menu di kanan atas, model dan animasinya sama dengan tombol +. */
@Composable
fun OptionsDial(open: Boolean, onToggle: () -> Unit) {
    val ctx = LocalContext.current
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
            modifier = Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MenuButton(open, onToggle)
            DialItem(
                open,
                0,
                if (Display.hidden) "Tampilkan thumbnail" else "Sembunyikan thumbnail",
                {
                    Display.toggleHidden(ctx)
                    onToggle()
                },
                fromTop = true,
            )
            DialItem(
                open,
                60,
                if (Display.tall) "Grid 3 kotak" else "Grid 2 kotak",
                {
                    Display.toggleTall(ctx)
                    onToggle()
                },
                fromTop = true,
            )
        }
    }
}

/**
 * Isi kelompok keluar dari tumpukannya lalu mengambang. Satu kartu selalu di depan.
 * Ketuk kartu di belakang untuk membawanya ke depan, ketuk kartu depan untuk membuka.
 * Geser untuk memutar, tekan lama untuk mengeluarkan.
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
    // folder di depan; diingat supaya tetap di depan setelah kembali dari folder itu
    var front by remember { mutableStateOf(lastFront) }
    val n = folders.size
    val focus = folders.indexOfFirst { it.uri == front }.coerceAtLeast(0)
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

    fun turn(step: Int) {
        if (n > 1) front = folders[(focus + step + n) % n].uri
        lastFront = front
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val drag = remember { FloatArray(1) }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = dim.value }
                .background(Color(0xE6000000))
                .clickable(remember { MutableInteractionSource() }, indication = null) { close() },
        )
        val width = min(maxWidth * 0.52f, maxHeight * 0.38f)
        val step = maxWidth * 0.24f
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(folders.map { it.uri }, focus) {
                    detectHorizontalDragGestures(
                        onDragStart = { drag[0] = 0f },
                        onDragEnd = { if (abs(drag[0]) > 48.dp.toPx()) turn(if (drag[0] < 0) 1 else -1) },
                    ) { change, amount ->
                        change.consume()
                        drag[0] += amount
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            folders.forEachIndexed { i, f ->
                // jarak dari kartu depan: 0, 1, -1, 2, -2, ...
                var place = (i - focus + n) % n
                if (place > n / 2) place -= n
                key(f.uri) {
                    FloatingCard(
                        index = i,
                        folder = f.uri,
                        place = place,
                        step = step,
                        origin = Offset(from.pivotFractionX * root.width, from.pivotFractionY * root.height),
                        closing = closing,
                        chosen = chosen,
                        modifier = Modifier.zIndex(-abs(place).toFloat() + if (place > 0) 0.1f else 0f).width(width),
                        onClick = { c ->
                            if (!closing && chosen == null) {
                                if (place != 0) {
                                    front = f.uri
                                    lastFront = f.uri
                                } else {
                                    chosen = f.uri
                                    scope.launch {
                                        delay(220)
                                        onOpen(f.uri, TransformOrigin(c.x / root.width, c.y / root.height))
                                    }
                                }
                            }
                        },
                        onLongClick = { onRemove(f.uri) },
                    )
                }
            }
        }
        if (folders.isEmpty()) {
            Text(
                "Kelompok ini masih kosong.\nSeret folder ke sini dari halaman utama.",
                modifier = Modifier.align(Alignment.Center).padding(32.dp).graphicsLayer { alpha = dim.value },
                color = Color.White.copy(alpha = 0.75f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FloatingCard(
    index: Int,
    folder: String,
    place: Int,
    step: Dp,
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
    val slot by animateFloatAsState(place.toFloat(), spring(dampingRatio = 0.75f, stiffness = 300f), label = "posisi")
    val pick by animateFloatAsState(if (chosen == folder) 1f else 0f, tween(220), label = "pilih")
    val fade by animateFloatAsState(if (chosen != null && chosen != folder) 0.15f else 1f, tween(180), label = "redup")
    val shape = RoundedCornerShape(18.dp)

    // posisi diukur di lapisan luar supaya tidak ikut bergerak bersama animasinya
    Box(modifier.onGloballyPositioned { center = it.boundsInRoot().center }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    val p = fly.value
                    val known = center != Offset.Unspecified
                    val far = abs(slot)
                    if (known) {
                        translationX = (origin.x - center.x) * (1f - p) + slot.coerceIn(-2f, 2f) * step.toPx() * p
                        translationY = (origin.y - center.y) * (1f - p) +
                            (sin(wave + index * 1.3f) * 5.dp.toPx() + far * 10.dp.toPx()) * p
                    }
                    rotationZ = slot.coerceIn(-2f, 2f) * 7f * p
                    val scale = (0.4f + 0.6f * p) * (1f - 0.13f * minOf(far, 2f)) + 0.15f * pick
                    scaleX = scale
                    scaleY = scale
                    // kartu yang terlalu jauh di belakang disembunyikan
                    alpha = if (known) p.coerceIn(0f, 1f) * fade * (3f - far).coerceIn(0f, 1f) else 0f
                }
                .shadow(18.dp, shape)
                .clip(shape)
                .background(Color(0xFF2E2E2E))
                .combinedClickable(onClick = { onClick(center) }, onLongClick = onLongClick),
        ) {
            CoverImage(folder)
            if (place != 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
        }
    }
}
