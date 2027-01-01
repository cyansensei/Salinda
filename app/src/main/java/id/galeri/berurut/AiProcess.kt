package id.galeri.berurut

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/** Ukuran layar penuh pada orientasi saat ini. */
private fun screenSize(ctx: Context): Pair<Int, Int> {
    return if (Build.VERSION.SDK_INT >= 30) {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        b.width() to b.height()
    } else {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
        m.widthPixels to m.heightPixels
    }
}

/** null kalau durasi transisi 0. [ui] harus konteks Activity. */
fun aiCacheForScreen(ui: Context, settings: Settings): AiCache? {
    if (settings.transisiMs <= 0) return null
    val (w, h) = screenSize(ui)
    return AiCache(ui.applicationContext, w, h, settings.penuh, settings.transisiMs)
}

/** Pasangan gambar berurutan, termasuk dari yang terakhir kembali ke yang pertama. */
private fun pairsOf(items: List<Item>): List<Pair<Item, Item>> =
    if (items.size < 2) emptyList()
    else items.indices.map { items[it] to items[(it + 1) % items.size] }
        .filter { (a, b) -> !a.video && !b.video }

/** Status proses, dibaca oleh layar pengaturan. */
object AiJob {
    var running by mutableStateOf(false)
    var done by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var message by mutableStateOf("")
}

/** Memproses semua transisi satu folder. Tetap jalan saat layar mati. */
class AiService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP) {
            job?.cancel()
            AiJob.message = "Dijeda. Yang sudah selesai tetap tersimpan."
            finish()
            return START_NOT_STICKY
        }
        if (job != null) return START_REDELIVER_INTENT

        val w = intent.getIntExtra("w", 0)
        val h = intent.getIntExtra("h", 0)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Proses transisi AI", NotificationManager.IMPORTANCE_LOW),
        )
        ServiceCompat.startForeground(
            this,
            ID,
            notification("Menyiapkan…"),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "salinda:ai")
            .apply { acquire(12 * 60 * 60 * 1000L) }
        AiJob.running = true
        AiJob.done = 0
        AiJob.total = 0
        AiJob.message = "Menyiapkan…"

        job = scope.launch {
            try {
                process(w, h)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                AiJob.message = "Proses berhenti: ${e.message}"
            }
            withContext(Dispatchers.Main) { finish() }
        }
        return START_REDELIVER_INTENT
    }

    private suspend fun process(w: Int, h: Int) {
        val prefs = Prefs(applicationContext)
        val settings = prefs.settings()
        val folder = prefs.folder()
        if (folder == null || w <= 0 || h <= 0 || settings.transisiMs <= 0) return
        if (!Rife.prepare(applicationContext)) {
            AiJob.message = "AI tidak didukung di HP ini"
            return
        }
        // hasil versi lama di cache sementara tidak dipakai lagi
        File(cacheDir, "ai").deleteRecursively()

        val cache = AiCache(applicationContext, w, h, settings.penuh, settings.transisiMs)
        val pairs = pairsOf(listImages(applicationContext, folder))
        AiJob.total = pairs.size
        var failed = 0
        var computed = 0
        var spent = 0L
        for ((i, pair) in pairs.withIndex()) {
            coroutineContext.ensureActive()
            val (a, b) = pair
            if (!cache.has(a.uri, b.uri)) {
                if (noBackupFilesDir.usableSpace < MIN_FREE) {
                    AiJob.message = "Penyimpanan hampir penuh, proses dihentikan"
                    return
                }
                val left = if (computed > 0) " · sisa sekitar ${duration(spent / computed * (pairs.size - i))}" else ""
                report("Memproses ${i + 1}/${pairs.size}$left")
                val start = SystemClock.elapsedRealtime()
                val ok = try {
                    build(cache, a, b)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    false
                }
                if (ok) {
                    computed++
                    spent += SystemClock.elapsedRealtime() - start
                } else {
                    failed++
                }
            }
            AiJob.done = i + 1
        }
        AiJob.message = if (failed > 0) "Selesai, $failed transisi dilewati" else "Selesai"
    }

    /** Dekode terpisah dari pemutar. GIF dan WebP animasi dilewati (bukan kegagalan). */
    private suspend fun build(cache: AiCache, a: Item, b: Item): Boolean {
        val moving = listOf(a, b).any { item ->
            (contentResolver.openInputStream(item.uri)?.use { animationDurationMs(it) } ?: 0L) > 0
        }
        if (moving) return true
        val x = ImageLoader.decode(this, a.uri, 1600) ?: return false
        val y = ImageLoader.decode(this, b.uri, 1600) ?: return false
        return cache.build(a.uri, b.uri, x, y)
    }

    private fun report(text: String) {
        AiJob.message = text
        getSystemService(NotificationManager::class.java).notify(ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, AiService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Proses transisi AI")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Jeda", stop)
            .build()
    }

    private fun finish() {
        job = null
        AiJob.running = false
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        AiJob.running = false
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val STOP = "stop"
        private const val CHANNEL = "ai"
        private const val ID = 1
        private const val MIN_FREE = 500L * 1024 * 1024

        private fun duration(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 1 -> "1 menit"
                minutes < 60 -> "$minutes menit"
                else -> "${minutes / 60} jam ${minutes % 60} menit"
            }
        }
    }
}

/** Tombol proses, progres, dan hapus hasil di layar pengaturan. */
@Composable
fun AiPanel(items: List<Item>, settings: Settings, loading: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf<Int?>(null) }
    var deleted by remember { mutableIntStateOf(0) }
    val pairs = remember(items) { pairsOf(items) }

    LaunchedEffect(pairs, settings.penuh, settings.transisiMs, AiJob.running, deleted) {
        ready = null
        val cache = aiCacheForScreen(ctx, settings) ?: return@LaunchedEffect
        if (!AiJob.running) {
            ready = withContext(Dispatchers.IO) { pairs.count { (a, b) -> cache.has(a.uri, b.uri) } }
        }
    }

    fun start() {
        val (w, h) = screenSize(ctx)
        ContextCompat.startForegroundService(
            ctx,
            Intent(ctx, AiService::class.java).putExtra("w", w).putExtra("h", h),
        )
    }

    // proses tetap dimulai walaupun notifikasi ditolak
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Proses dulu semua transisi, lalu tayangan tinggal memutarnya. Bisa berjam-jam untuk folder besar, " +
                "jadi sambil di-charge. Proses dengan orientasi layar yang sama seperti saat menonton. " +
                "Mengubah durasi transisi atau tampilan gambar berarti harus diproses ulang.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (AiJob.running) {
            if (AiJob.total > 0) {
                LinearProgressIndicator(
                    progress = { AiJob.done.toFloat() / AiJob.total },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(AiJob.message)
            OutlinedButton(
                onClick = { ctx.startService(Intent(ctx, AiService::class.java).setAction(AiService.STOP)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Jeda proses") }
        } else {
            ready?.let { Text("Sudah diproses: $it/${pairs.size} transisi") }
            if (AiJob.message.isNotEmpty()) Text(AiJob.message)
            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        start()
                    }
                },
                enabled = !loading && settings.transisiMs > 0 && ready != null && ready!! < pairs.size,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if ((ready ?: 0) > 0) "Lanjutkan proses" else "Proses folder") }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { File(ctx.noBackupFilesDir, "ai").deleteRecursively() }
                        AiJob.message = ""
                        deleted++
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Hapus semua hasil proses") }
        }
    }
}
