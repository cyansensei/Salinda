package id.galeri.berurut

import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.BoxScope
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.zIndex
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import java.io.File
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun folderName(ctx: Context, uri: String): String =
    runCatching { DocumentFile.fromTreeUri(ctx, Uri.parse(uri))?.name }.getOrNull() ?: "Folder"

/** Gambar kecil file pertama, disimpan di penyimpanan aplikasi supaya folder tidak dibaca ulang. */
object Thumbs {
    private val cache = mutableStateMapOf<String, ImageBitmap>()

    private fun file(ctx: Context, folder: String): File {
        val hash = java.security.MessageDigest.getInstance("MD5")
            .digest(folder.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(ctx.filesDir, "thumbs2").apply { mkdirs() }, "$hash.jpg")
    }

    fun get(folder: String): ImageBitmap? = cache[folder]

    /** Ambil dari simpanan; folder hanya dibaca kalau thumbnail belum ada. */
    suspend fun load(ctx: Context, folder: String) {
        if (folder in cache) return
        val saved = withContext(Dispatchers.IO) {
            val f = file(ctx, folder)
            if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null
        }
        if (saved != null) {
            cache[folder] = saved
            return
        }
        val first = withContext(Dispatchers.IO) {
            runCatching { listImages(ctx, Uri.parse(folder)).firstOrNull() }.getOrNull()
        }
        if (first != null) save(ctx, folder, first)
    }

    suspend fun save(ctx: Context, folder: String, first: Item) {
        val image = withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = ImageLoader.decode(ctx, first.uri, 1000)
                bitmap?.also { b ->
                    file(ctx, folder).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                }?.asImageBitmap()
            }.getOrNull()
        }
        if (image != null) cache[folder] = image
    }

    fun delete(ctx: Context, folder: String) {
        cache.remove(folder)
        file(ctx, folder).delete()
    }
}

private val TileShape = RoundedCornerShape(12.dp)
private val TileColor = Color(0xFF2E2E2E)

/** Gambar kecil folder, atau ikon mata dicoret kalau thumbnail disembunyikan. */
@Composable
fun BoxScope.CoverImage(folder: String?) {
    if (Display.hidden) {
        if (folder != null) EyeIcon(true, Color.White.copy(alpha = 0.35f), Modifier.align(Alignment.Center).size(32.dp))
    } else {
        folder?.let { Thumbs.get(it) }?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Bayangan lembut yang digambar sendiri, karena bayangan bawaan hampir tidak terlihat di latar gelap. */
private fun Modifier.softShadow(blur: Dp = 10.dp, dx: Dp = 0.dp, dy: Dp = 4.dp, alpha: Float = 0.65f): Modifier = drawBehind {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.argb(255, 26, 26, 26)
    paint.setShadowLayer(blur.toPx(), dx.toPx(), dy.toPx(), android.graphics.Color.argb((alpha * 255).toInt(), 0, 0, 0))
    val r = 12.dp.toPx()
    drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, paint) }
}

/** Satu lapisan kartu: gambar kecil folder, bisa diredupkan untuk lapisan belakang. */
@Composable
private fun Cover(folder: String?, modifier: Modifier, shade: Float = 0f) {
    val ctx = LocalContext.current.applicationContext
    LaunchedEffect(folder) { folder?.let { Thumbs.load(ctx, it) } }
    Box(modifier.clip(TileShape).background(TileColor)) {
        CoverImage(folder)
        // kilau tipis di atas dan gelap di bawah memberi kesan tebal tanpa garis tepi
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.09f),
                    0.22f to Color.Transparent,
                    0.72f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.22f),
                ),
            ),
        )
        // tanpa gambar, lapisan belakang dibuat lebih terang supaya tidak menyatu dengan yang depan
        if (shade > 0f && Display.hidden) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = shade * 0.4f)))
        else if (shade > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = shade)))
    }
}

/** Satu kartu di dalam tumpukan: diperkecil, diputar searah jarum jam dari pojok kanan bawah. */
private fun BoxScope.stackLayer(tilt: Float): Modifier = Modifier
    .align(Alignment.CenterStart)
    .fillMaxWidth(0.83f)
    .aspectRatio(2f / 3f)
    .graphicsLayer {
        transformOrigin = TransformOrigin(1f, 1f)
        rotationZ = tilt
    }

/** Folder tanpa kelompok: tampil seperti tumpukan, tetapi kartu belakangnya kosong. */
@Composable
private fun FolderTile(folder: String, selecting: Boolean, selected: Boolean, progress: Float, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .aspectRatio(Display.ratio)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Cover(null, stackLayer(8f).softShadow(12.dp, 2.dp, 2.dp, 0.7f), 0.25f)
        Box(stackLayer(0f).softShadow(16.dp, 5.dp, (-2).dp, 0.85f).clip(TileShape)) {
            Cover(folder, Modifier.fillMaxSize(), if (selected) 0.35f else 0f)
            if (progress > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x80000000)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(3.dp).background(accent))
            }
            if (selecting) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (selected) accent else Color(0x66000000))
                        .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Text("✓", color = MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Kelompok tanpa nama. Kosong: bingkai dengan tanda tambah. Isi 1: tampil seperti folder biasa.
 * Isi 2 atau lebih: kartu bertumpuk dengan jumlah isinya.
 */
@Composable
private fun GroupTile(folders: List<Folder>, spread: Float, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .aspectRatio(Display.ratio)
            .clickable(onClick = onClick),
    ) {
        when (folders.size) {
            0 -> Box(
                Modifier.fillMaxSize().background(TileColor.copy(alpha = 0.5f)).border(1.5.dp, accent.copy(alpha = 0.45f), TileShape),
                contentAlignment = Alignment.Center,
            ) { Text("+", color = accent, fontSize = 30.sp, fontWeight = FontWeight.Light) }
            1 -> {
                Cover(null, stackLayer(8f * spread).softShadow(12.dp, 2.dp, 2.dp, 0.7f), 0.25f)
                Cover(folders[0].uri, stackLayer(0f).softShadow(16.dp, 5.dp, (-2).dp, 0.85f))
            }
            else -> {
                // tumpukan diperkecil supaya lapisan miring muat di dalam ubin sendiri;
                // lapisan belakang diputar searah jarum jam dari pojok kanan bawah
                fun layer(tilt: Float) = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(0.83f)
                    .aspectRatio(2f / 3f)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(1f, 1f)
                        rotationZ = tilt
                    }
                if (folders.size > 2) Cover(folders[2].uri, layer(8f * spread).softShadow(), 0.45f)
                Cover(folders[1].uri, layer((if (folders.size > 2) 4f else 8f) * spread).softShadow(12.dp, 2.dp, 2.dp, 0.7f), 0.25f)
                // bayangan depan jatuh ke arah lapisan belakang, jadi batasnya jelas
                Cover(folders[0].uri, layer(0f).softShadow(16.dp, 5.dp, -2.dp, 0.85f))
            }
        }
        folders.firstOrNull { it.last > 0 && it.count > 1 }?.let { f ->
            Box(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 14.dp).fillMaxWidth(0.62f)) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x80000000)))
                Box(
                    Modifier
                        .fillMaxWidth(((f.last + 1f) / f.count).coerceAtMost(1f))
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEDEDED)),
                )
            }
        }
    }
}

/**
 * Halaman awal: grid thumbnail. Tekan lama folder untuk mulai memilih,
 * lalu ketuk sebuah kelompok untuk memasukkan folder yang dipilih.
 */
@Composable
fun HomeScreen(
    category: String?,
    onCategory: (String?) -> Unit,
    onOpen: (String) -> Unit,
    onOrigin: (TransformOrigin) -> Unit,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var removing by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    val gridState = rememberLazyGridState()
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragBy by remember { mutableStateOf(Offset.Zero) }
    var hoverKey by remember { mutableStateOf<String?>(null) }
    // posisi tengah tiap ubin di layar, untuk titik asal animasi buka
    val centers = remember { HashMap<String, TransformOrigin>() }
    // bidang tiap ubin, untuk menu tahan dan efek
    val rects = remember { HashMap<String, Rect>() }
    val effects = remember { Effects() }
    var held by remember { mutableStateOf<String?>(null) }
    val bumps = remember { mutableStateMapOf<String, Int>() }
    // napas pelan pada kelompok selagi memilih folder
    val breath by rememberInfiniteTransition(label = "napas").animateFloat(
        initialValue = 1f,
        targetValue = 1.035f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "skala",
    )
    val root = LocalView.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val key = uri.toString()
            Library.add(ctx, key, folderName(ctx, key))
                    }
    }

    fun toggle(uri: String) {
        selected = if (uri in selected) selected - uri else selected + uri
    }


    fun face(key: String): Rect? = rects[key]?.let {
        Rect(it.left, it.top + it.height * 0.08f, it.left + it.width * 0.83f, it.bottom - it.height * 0.08f)
    }

    fun imageOf(uri: String?) = if (uri == null || Display.hidden) null else Thumbs.get(uri)

    fun removeFolder(uri: String) {
        face(uri)?.let { effects.burst(it, imageOf(uri)) }
        Library.remove(ctx, uri)
        Thumbs.delete(ctx, uri)
        rects.remove(uri)
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun removeGroup(group: String) {
        val first = Library.folders.firstOrNull { it.category == group }?.uri
        face("k:$group")?.let { effects.burst(it, imageOf(first)) }
        Library.removeCategory(ctx, group)
        rects.remove("k:$group")
    }

    /** Masukkan ke kelompok dengan animasi terbang, lalu tumpukannya memantul. */
    fun putInto(uri: String, group: String) {
        val from = face(uri)
        val to = face("k:$group")
        if (from != null && to != null) effects.fly(imageOf(uri), from, to)
        Library.move(ctx, uri, group)
        bumps[group] = (bumps[group] ?: 0) + 1
    }

    fun moveSelected(group: String) {
        for (uri in selected) putInto(uri, group)
        selected = emptySet()
    }

    fun itemAt(p: Offset): String? = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
        p.x >= it.offset.x && p.x < it.offset.x + it.size.width &&
            p.y + gridState.layoutInfo.viewportStartOffset >= it.offset.y &&
            p.y + gridState.layoutInfo.viewportStartOffset < it.offset.y + it.size.height
    }?.key as? String

    /** Tekan lama tanpa digeser. */
    fun hold(key: String) {
        if (selected.isEmpty()) held = key
        else if (!key.startsWith("k:")) toggle(key)
    }

    /** Seret dilepas di atas ubin lain. */
    fun drop(key: String, target: String) {
        val group = key.startsWith("k:")
        val onGroup = target.startsWith("k:")
        when {
            group && onGroup -> Library.reorderGroup(ctx, key.removePrefix("k:"), target.removePrefix("k:"))
            !group && onGroup -> {
                putInto(key, target.removePrefix("k:"))
                selected = selected - key
            }
            !group && !onGroup -> Library.reorder(ctx, key, target)
        }
    }

    fun Modifier.dragged(key: String): Modifier = this
        .zIndex(if (dragKey == key) 1f else 0f)
        .graphicsLayer {
            if (dragKey == key) {
                translationX = dragBy.x
                translationY = dragBy.y
                scaleX = 1.08f
                scaleY = 1.08f
                alpha = 0.9f
            }
        }
        .onGloballyPositioned {
            val bounds = it.boundsInRoot()
            if (dragKey != key) rects[key] = bounds
            val c = bounds.center
            if (root.width > 0 && root.height > 0) {
                centers[key] = TransformOrigin(c.x / root.width, c.y / root.height)
            }
        }

    var menu by remember { mutableStateOf(false) }

    var options by remember { mutableStateOf(false) }

    BackHandler(enabled = selecting || menu || options || held != null) {
        if (held != null) {
            held = null
        } else if (menu || options) {
            menu = false
            options = false
        } else {
            selected = emptySet()
        }
    }

    val shown = Library.folders.filter { it.category == "" }

    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LazyVerticalGrid(
            state = gridState,
            contentPadding = PaddingValues(top = 72.dp, bottom = 110.dp),
            modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                // tekan lama lalu seret; dibaca lebih dulu dari ubin dan gulir
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val key = itemAt(down.position) ?: return@awaitEachGesture
                    val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed ||
                                (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                            ) break
                        }
                        true
                    }
                    if (cancelled != null) return@awaitEachGesture
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    dragKey = key
                    dragBy = Offset.Zero
                    var position = down.position
                    var moved = false
                    var released = false
                    var scrolled = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            event.changes.forEach { it.consume() }
                            if (!change.pressed) {
                                released = true
                                break
                            }
                            position = change.position
                            if ((position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            if (moved) {
                                // gulir otomatis di dekat tepi atas dan bawah
                                val edge = 72.dp.toPx()
                                val step = when {
                                    position.y > size.height - edge -> 18f
                                    position.y < edge -> -18f
                                    else -> 0f
                                }
                                if (step != 0f) scrolled += gridState.dispatchRawDelta(step)
                                dragBy = position - down.position + Offset(0f, scrolled)
                                hoverKey = itemAt(position)?.takeIf { it != key }
                            }
                        }
                        if (released) {
                            if (!moved) hold(key) else hoverKey?.let { drop(key, it) }
                        }
                    } finally {
                        dragKey = null
                        hoverKey = null
                    }
                }
            },
            columns = GridCells.Fixed(if (Display.tall) 2 else 3),
            horizontalArrangement = Arrangement.spacedBy(15.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
        ) {
                items(Library.categories, key = { "k:$it" }) { group ->
                    val key = "k:$group"
                    val bump = remember { Animatable(1f) }
                    val hits = bumps[group] ?: 0
                    LaunchedEffect(hits) {
                        if (hits > 0) {
                            delay(330)
                            bump.animateTo(1.13f, tween(110))
                            bump.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 350f))
                            bumps.remove(group)
                        }
                    }
                    val hovered = hoverKey == key && dragKey?.startsWith("k:") == false
                    val grow by animateFloatAsState(if (hovered) 1.08f else 1f, spring(dampingRatio = 0.5f, stiffness = 420f), label = "buka")
                    val spread by animateFloatAsState(if (hovered) 1.6f else 1f, spring(dampingRatio = 0.5f, stiffness = 420f), label = "kembang")
                    LaunchedEffect(hovered) {
                        if (hovered) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    Box(
                        Modifier.animateItem().dragged(key).graphicsLayer {
                            val lift = if (held == key) 1.06f else 1f
                            val size = bump.value * lift * grow * (if (selecting) breath else 1f)
                            scaleX = size
                            scaleY = size
                        },
                    ) {
                        GroupTile(
                            folders = Library.folders.filter { it.category == group },
                            spread = spread,
                            onClick = {
                                if (selecting) {
                                    moveSelected(group)
                                } else {
                                    centers[key]?.let(onOrigin)
                                    onCategory(group)
                                }
                            },
                        )
                    }
                }
            itemsIndexed(shown, key = { _, f -> f.uri }) { i, f ->
                val scale by animateFloatAsState(
                    if (held == f.uri) 1.06f else if (f.uri in selected) 0.92f else 1f,
                    spring(dampingRatio = 0.55f, stiffness = 420f),
                    label = "angkat",
                )
                val dim by animateFloatAsState(if (selecting && f.uri !in selected) 0.5f else 1f, tween(220), label = "redup")
                Box(
                    Modifier.animateItem().dragged(f.uri).graphicsLayer {
                        if (dragKey != f.uri) alpha = dim
                        scaleX = scale
                        scaleY = scale
                    },
                ) {
                    FolderTile(
                        folder = f.uri,
                        selecting = selecting,
                        selected = f.uri in selected,
                        progress = if (f.last > 0 && f.count > 1) ((f.last + 1f) / f.count).coerceAtMost(1f) else 0f,
                        onClick = {
                            if (selecting) {
                                toggle(f.uri)
                            } else {
                                centers[f.uri]?.let(onOrigin)
                                onOpen(f.uri)
                            }
                        },
                    )
                }
            }
        }
    }

    if (!selecting && category == null) {
        SpeedDial(
            open = menu,
            onToggle = { menu = !menu },
            onFolder = {
                menu = false
                picker.launch(null)
            },
            onGroup = {
                menu = false
                Library.addCategory(ctx)
            },
        )
        OptionsDial(
            open = options,
            onToggle = {
                options = !options
                menu = false
            },
        )
    }

    if (selecting) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .clip(CircleShape)
                .background(Color(0xFF262626))
                .border(1.dp, Color(0xFF3A3A3A), CircleShape)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF333333)).clickable { selected = emptySet() },
                contentAlignment = Alignment.Center,
            ) { Text("✕", fontSize = 16.sp) }
            Text(
                "${selected.size} dipilih",
                modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
            )
            Box(
                Modifier
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFF0F0F0))
                    .clickable { removing = true }
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Hapus", color = Color(0xFF111111), fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        }
    }

    held?.let { key ->
        val anchor = face(key)
        if (anchor != null) {
            val actions = if (key.startsWith("k:")) {
                listOf(
                    MenuAction("Hapus kelompok", danger = true) {
                        held = null
                        removeGroup(key.removePrefix("k:"))
                    },
                )
            } else {
                listOf(
                    MenuAction("Pilih") {
                        held = null
                        toggle(key)
                    },
                    MenuAction("Hapus", danger = true) {
                        held = null
                        removeFolder(key)
                    },
                )
            }
            HoldMenu(anchor, actions) { held = null }
        }
    }

    effects.Layer()

    if (category != null) {
        GroupOverlay(
            folders = Library.folders.filter { it.category == category },
            from = centers["k:$category"] ?: TransformOrigin.Center,
            onClose = { onCategory(null) },
            onOpen = { uri, origin ->
                onOrigin(origin)
                onOpen(uri)
            },
            onRemove = { uri ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                Library.move(ctx, uri, "")
            },
        )
    }
    }

    if (removing) {
        AlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("Hapus ${selected.size} folder dari daftar?") },
            text = { Text("File asli tidak ikut terhapus.") },
            confirmButton = {
                TextButton(onClick = {
                    for (uri in selected) removeFolder(uri)
                    selected = emptySet()
                    removing = false
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("Batal") } },
        )
    }
}
