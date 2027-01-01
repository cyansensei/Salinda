package id.galeri.berurut

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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

/** Thumbnail yang sudah dibuat, supaya langsung tampil saat kembali ke daftar. */
private val thumbs = HashMap<String, ImageBitmap>()

/** Gambar kecil dari file urutan pertama di folder (video: bingkai awalnya). */
private fun loadThumb(ctx: Context, folder: String): ImageBitmap? = runCatching {
    val first = listImages(ctx, Uri.parse(folder)).firstOrNull() ?: return@runCatching null
    val bitmap = if (first.video) videoThumb(ctx, first.uri) else ImageLoader.decode(ctx, first.uri, 320)
    bitmap?.asImageBitmap()
}.getOrNull()

private fun videoThumb(ctx: Context, uri: Uri): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(ctx, uri)
        r.getFrameAtTime(0)?.let {
            val s = minOf(1f, 320f / maxOf(it.width, it.height))
            Bitmap.createScaledBitmap(it, maxOf(1, (it.width * s).toInt()), maxOf(1, (it.height * s).toInt()), true)
        }
    } finally {
        runCatching { r.release() }
    }
}

@Composable
private fun FolderThumb(folder: String) {
    val ctx = LocalContext.current.applicationContext
    var thumb by remember(folder) { mutableStateOf(thumbs[folder]) }
    LaunchedEffect(folder) {
        val fresh = withContext(Dispatchers.IO) { loadThumb(ctx, folder) }
        if (fresh != null) thumbs[folder] = fresh else thumbs.remove(folder)
        thumb = fresh
    }
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) {
        thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Halaman awal: tambah folder dan daftar folder beserta status prosesnya. */
@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<Folder?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Library.add(ctx, uri.toString(), folderName(ctx, uri.toString()))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Galeri Berurut", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Button(onClick = { picker.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("Tambah folder") }
        if (AiJob.running) {
            Text(AiJob.message)
            OutlinedButton(
                onClick = { ctx.startService(Intent(ctx, AiService::class.java).setAction(AiService.STOP)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Jeda semua proses") }
        } else if (AiJob.message.isNotEmpty()) {
            Text(AiJob.message)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Library.folders, key = { it.uri }) { f ->
                Card(onClick = { onOpen(f.uri) }, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FolderThumb(f.uri)
                        Column(modifier = Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(f.name, fontWeight = FontWeight.Medium)
                            val processing = AiJob.current == f.uri
                            val status = when {
                                processing -> "Sedang diproses ${AiJob.done}/${AiJob.total}"
                                AiJob.isQueued(f.uri) -> "Antre"
                                f.total > 0 && f.done >= f.total -> "Selesai diproses"
                                f.done > 0 -> "Diproses ${f.done}/${f.total}"
                                else -> "Belum diproses"
                            }
                            val files = if (f.count > 0) "${f.count} file · " else ""
                            Text(files + status, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (processing && AiJob.total > 0) {
                                LinearProgressIndicator(
                                    progress = { AiJob.done.toFloat() / AiJob.total },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        TextButton(onClick = { removing = f }) { Text("Hapus") }
                    }
                }
            }
        }
    }

    removing?.let { f ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Hapus ${f.name}?") },
            text = { Text("Folder dikeluarkan dari daftar dan hasil prosesnya dihapus. File asli tidak disentuh.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    AiJob.cancel(ctx, f.uri)
                    Library.remove(ctx, f.uri)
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
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Batal") } },
        )
    }
}
