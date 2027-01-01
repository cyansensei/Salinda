package id.galeri.berurut

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import java.io.File
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun folderName(ctx: Context, uri: String): String =
    runCatching { DocumentFile.fromTreeUri(ctx, Uri.parse(uri))?.name }.getOrNull() ?: "Folder"

/** Gambar kecil file pertama, disimpan di penyimpanan aplikasi supaya folder tidak dibaca ulang. */
object Thumbs {
    private val cache = mutableStateMapOf<String, ImageBitmap>()

    private fun file(ctx: Context, folder: String): File {
        val hash = java.security.MessageDigest.getInstance("MD5")
            .digest(folder.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(ctx.filesDir, "thumbs").apply { mkdirs() }, "$hash.jpg")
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
                val bitmap = if (first.video) videoThumb(ctx, first.uri) else ImageLoader.decode(ctx, first.uri, 480)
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

private fun videoThumb(ctx: Context, uri: Uri): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(ctx, uri)
        r.getFrameAtTime(0)?.let {
            val s = minOf(1f, 480f / maxOf(it.width, it.height))
            Bitmap.createScaledBitmap(it, maxOf(1, (it.width * s).toInt()), maxOf(1, (it.height * s).toInt()), true)
        }
    } finally {
        runCatching { r.release() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(thumbOf: String?, label: String?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    LaunchedEffect(thumbOf) { thumbOf?.let { Thumbs.load(ctx, it) } }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1F2823))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        thumbOf?.let { Thumbs.get(it) }?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (label != null) {
            Text(
                label,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color(0xB0000000))
                    .padding(6.dp),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (thumbOf != null && label == null && AiJob.current == thumbOf && AiJob.total > 0) {
            LinearProgressIndicator(
                progress = { AiJob.done.toFloat() / AiJob.total },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )
        }
    }
}

/** Halaman awal: grid thumbnail. Kategori tampil seperti folder; tekan lama untuk pilihan lain. */
@Composable
fun HomeScreen(category: String?, onCategory: (String?) -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf<Folder?>(null) }
    var removingCategory by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val key = uri.toString()
            Library.add(ctx, key, folderName(ctx, key))
            if (category != null) Library.move(ctx, key, category)
        }
    }

    if (category != null) BackHandler { onCategory(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (category != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onCategory(null) }) { Text("Kembali") }
                Text(category, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch(null) }, modifier = Modifier.weight(1f)) { Text("Tambah folder") }
            if (category == null) {
                OutlinedButton(onClick = { newName = "" }, modifier = Modifier.weight(1f)) { Text("Tambah kategori") }
            }
        }
        if (AiJob.message.isNotEmpty()) Text(AiJob.message)
        if (AiJob.running) {
            OutlinedButton(
                onClick = { ctx.startService(Intent(ctx, AiService::class.java).setAction(AiService.STOP)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Jeda semua proses") }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (category == null) {
                items(Library.categories, key = { "k:$it" }) { c ->
                    Tile(
                        thumbOf = Library.folders.firstOrNull { it.category == c }?.uri,
                        label = c,
                        onClick = { onCategory(c) },
                        onLongClick = { removingCategory = c },
                    )
                }
            }
            items(Library.folders.filter { it.category == (category ?: "") }, key = { it.uri }) { f ->
                Tile(thumbOf = f.uri, label = null, onClick = { onOpen(f.uri) }, onLongClick = { menu = f })
            }
        }
    }

    newName?.let { name ->
        AlertDialog(
            onDismissRequest = { newName = null },
            title = { Text("Kategori baru") },
            text = { OutlinedTextField(value = name, onValueChange = { newName = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    Library.addCategory(ctx, name.trim())
                    newName = null
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { newName = null }) { Text("Batal") } },
        )
    }

    removingCategory?.let { c ->
        AlertDialog(
            onDismissRequest = { removingCategory = null },
            title = { Text("Hapus kategori $c?") },
            text = { Text("Isinya tidak terhapus, hanya kembali ke halaman utama.") },
            confirmButton = {
                TextButton(onClick = {
                    Library.removeCategory(ctx, c)
                    removingCategory = null
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { removingCategory = null }) { Text("Batal") } },
        )
    }

    menu?.let { f ->
        AlertDialog(
            onDismissRequest = { menu = null },
            title = { Text("Pindahkan ke") },
            text = {
                Column {
                    for (c in listOf("") + Library.categories) {
                        if (c != f.category) {
                            TextButton(onClick = {
                                Library.move(ctx, f.uri, c)
                                menu = null
                            }) { Text(if (c.isEmpty()) "Halaman utama" else c) }
                        }
                    }
                    if (Library.categories.isEmpty()) Text("Belum ada kategori.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    menu = null
                    AiJob.cancel(ctx, f.uri)
                    Library.remove(ctx, f.uri)
                    Thumbs.delete(ctx, f.uri)
                    runCatching {
                        ctx.contentResolver.releasePersistableUriPermission(
                            Uri.parse(f.uri),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    val empty = Library.folders.isEmpty()
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            // kalau daftar kosong, sisa hasil versi lama ikut dibersihkan
                            (if (empty) AiCache.root(ctx) else AiCache.folderDir(ctx, f.uri)).deleteRecursively()
                        }
                    }
                }) { Text("Hapus dari daftar") }
            },
            dismissButton = { TextButton(onClick = { menu = null }) { Text("Batal") } },
        )
    }
}
