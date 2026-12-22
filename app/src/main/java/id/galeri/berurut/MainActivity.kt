package id.galeri.berurut

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                    primary = Color(0xFF3FC79C),
                    onPrimary = Color(0xFF0B1A14),
                    background = Color(0xFF101512),
                    surface = Color(0xFF101512),
                ),
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF101512)) {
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
    val scope = rememberCoroutineScope()

    var settings by remember { mutableStateOf(prefs.settings()) }
    var folder by remember { mutableStateOf<Uri?>(prefs.folder()) }
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var inPlayer by remember { mutableStateOf(false) }

    fun load(uri: Uri) {
        scope.launch {
            loading = true
            error = null
            val list = withContext(Dispatchers.IO) {
                runCatching { listImages(ctx, uri) }.getOrDefault(emptyList())
            }
            items = list
            loading = false
            if (list.isEmpty()) error = "Tidak ada gambar atau video di folder ini."
        }
    }

    // Buka lagi folder terakhir saat aplikasi dimulai
    LaunchedEffect(Unit) {
        folder?.let { load(it) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            prefs.saveFolder(uri)
            folder = uri
            load(uri)
        }
    }

    val folderName = remember(folder) {
        folder?.let { runCatching { DocumentFile.fromTreeUri(ctx, it)?.name }.getOrNull() }
    }

    if (inPlayer && items.isNotEmpty()) {
        PlayerScreen(
            items = items,
            settings = settings,
            onExit = { inPlayer = false },
        )
    } else {
        SettingsScreen(
            folderName = folderName,
            count = items.size,
            loading = loading,
            error = error,
            settings = settings,
            onPickFolder = { picker.launch(null) },
            onChange = {
                settings = it
                prefs.saveSettings(it)
            },
            onStart = { inPlayer = true },
        )
    }
}
