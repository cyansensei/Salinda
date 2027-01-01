package id.galeri.berurut

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.TransformOrigin
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFEDEDED),
                    onPrimary = Color(0xFF101010),
                    primaryContainer = Color(0xFF2E2E2E),
                    onPrimaryContainer = Color(0xFFF2F2F2),
                    secondaryContainer = Color(0xFF2E2E2E),
                    onSecondaryContainer = Color(0xFFF2F2F2),
                    background = Color(0xFF1A1A1A),
                    surface = Color(0xFF1A1A1A),
                    surfaceVariant = Color(0xFF242424),
                    onSurfaceVariant = Color(0xFFB5B5B5),
                    surfaceContainerLow = Color(0xFF222222),
                    surfaceContainer = Color(0xFF262626),
                    surfaceContainerHigh = Color(0xFF262626),
                    surfaceContainerHighest = Color(0xFF292929),
                    outline = Color(0xFF555555),
                ),
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF1A1A1A)) {
                    GaleriApp()
                }
            }
        }
    }
}

@Composable
fun GaleriApp() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx.applicationContext) }
    remember { Library.load(ctx.applicationContext) }
    remember { Display.load(ctx.applicationContext) }
    // bersihkan sisa hasil dan model transisi AI dari versi sebelumnya
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            listOf(
                File(ctx.noBackupFilesDir, "ai2"),
                File(ctx.filesDir, "rife-v4.6"),
                File(ctx.cacheDir, "ai"),
                File(ctx.filesDir, "thumbs"),
            ).forEach { it.deleteRecursively() }
        }
    }
    var selected by remember { mutableStateOf<String?>(null) }

    var category by remember { mutableStateOf<String?>(null) }

    // titik asal animasi buka: posisi thumbnail yang diketuk
    var origin by remember { mutableStateOf(TransformOrigin.Center) }

    AnimatedContent(
        targetState = selected,
        transitionSpec = {
            val opening = targetState != null
            val enter = fadeIn(tween(260)) +
                scaleIn(tween(320), initialScale = if (opening) 0.4f else 1.06f, transformOrigin = if (opening) origin else TransformOrigin.Center)
            enter togetherWith fadeOut(tween(180))
        },
        label = "layar",
    ) { folder ->
        if (folder == null) {
            HomeScreen(
                category = category,
                onCategory = { category = it },
                onOpen = { selected = it },
                onOrigin = { origin = it },
            )
        } else {
            // key: status layar tidak terbawa ke folder lain
            key(folder) {
                FolderScreen(folder, prefs, onBack = { selected = null })
            }
        }
    }
}

@Composable
private fun FolderScreen(folder: String, prefs: Prefs, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(prefs.settings(folder)) }
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var inPlayer by remember { mutableStateOf(false) }
    var start by remember { mutableIntStateOf(0) }

    LaunchedEffect(folder) {
        items = withContext(Dispatchers.IO) {
            runCatching { listImages(ctx, Uri.parse(folder)) }.getOrDefault(emptyList())
        }
        loading = false
        if (items.isNotEmpty()) Library.update(ctx, folder) { it.copy(count = items.size) }
        // perbarui thumbnail tersimpan, siapa tahu file pertamanya berganti
        items.firstOrNull()?.let { Thumbs.save(ctx, folder, it) }
    }

    if (inPlayer && items.isNotEmpty()) {
        PlayerScreen(
            items = items,
            settings = settings,
            start = start,
            onIndex = { i -> Library.update(ctx, folder) { it.copy(last = i) } },
            onExit = { inPlayer = false },
        )
    } else {
        BackHandler { onBack() }
        SettingsScreen(
            folderName = Library.name(folder),
            items = items,
            loading = loading,
            error = if (!loading && items.isEmpty()) "Tidak ada gambar di folder ini." else null,
            settings = settings,
            onBack = onBack,
            onChange = {
                settings = it
                prefs.saveSettings(folder, it)
            },
            last = Library.folders.firstOrNull { it.uri == folder }?.last ?: 0,
            onStart = {
                start = it
                inPlayer = true
            },
        )
    }
}
