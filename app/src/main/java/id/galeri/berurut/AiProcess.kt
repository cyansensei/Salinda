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
import android.net.Uri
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
import androidx.compose.runtime.mutableStateListOf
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/** [ui] harus konteks Activity. */
fun aiCacheForScreen(ui: Context, folder: String, penuh: Boolean): AiCache {
    val (w, h) = screenSize(ui)
    return AiCache(ui.applicationContext, folder, w, h, penuh)
}

/** Pasangan gambar berurutan, termasuk dari yang terakhir kembali ke yang pertama. */
private fun pairsOf(items: List<Item>): List<Pair<Item, Item>> =
    if (items.size < 2) emptyList()
    else items.indices.map { items[it] to items[(it + 1) % items.size] }
        .filter { (a, b) -> !a.video && !b.video }

/** Satu folder yang menunggu diproses. */
data class AiTask(val folder: String, val w: Int, val h: Int)

/** Status proses dan antrean, dibaca oleh layar daftar folder dan pengaturan. */
object AiJob {
    var running by mutableStateOf(false)
    var current by mutableStateOf<String?>(null)
    val queue = mutableStateListOf<AiTask>()
    var done by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var message by mutableStateOf("")

    fun isQueued(folder: String) = queue.any { it.folder == folder }

    fun isBusy(folder: String) = current == folder || isQueued(folder)

    /** Keluarkan satu folder dari antrean, atau hentikan kalau sedang diproses. */
    fun cancel(ctx: Context, folder: String) {
        if (!isBusy(folder)) return
        ctx.startService(Intent(ctx, AiService::class.java).setAction(AiService.SKIP).putExtra("folder", folder))
    }
}

/** Memproses folder dalam antrean satu per satu. Tetap jalan saat layar mati. */
class AiService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var runner: Job? = null
    private var currentJob: Job? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val folder = intent?.getStringExtra("folder")
        if (intent?.action == SKIP) {
            if (folder != null && folder == AiJob.current) currentJob?.cancel()
            AiJob.queue.removeAll { it.folder == folder }
            if (runner == null) finish()
            return START_NOT_STICKY
        }
        if (intent == null || intent.action == STOP) {
            runner?.cancel()
            AiJob.queue.clear()
            AiJob.message = "Dijeda. Yang sudah selesai tetap tersimpan."
            finish()
            return START_NOT_STICKY
        }

        Library.load(applicationContext)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Proses transisi AI", NotificationManager.IMPORTANCE_LOW),
        )
        ServiceCompat.startForeground(
            this,
            ID,
            notification(if (runner == null) "Menyiapkan…" else AiJob.message),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )

        if (folder != null && !AiJob.isBusy(folder)) {
            AiJob.queue.add(AiTask(folder, intent.getIntExtra("w", 0), intent.getIntExtra("h", 0)))
        }
        if (runner != null) return START_REDELIVER_INTENT

        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "salinda:ai")
            .apply {
                setReferenceCounted(false)
                acquire(WAKE_MS)
            }
        AiJob.running = true
        AiJob.message = "Menyiapkan…"

        runner = scope.launch {
            while (AiJob.queue.isNotEmpty()) {
                val task = AiJob.queue.removeAt(0)
                AiJob.done = 0
                AiJob.total = 0
                AiJob.current = task.folder
                wake?.acquire(WAKE_MS)
                val child = launch {
                    try {
                        withContext(Dispatchers.Default) { process(task) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        AiJob.message = "${Library.name(task.folder)}: proses berhenti, ${e.message}"
                    }
                }
                currentJob = child
                child.join()
                AiJob.current = null
            }
            finish()
        }
        return START_REDELIVER_INTENT
    }

    private suspend fun process(task: AiTask) {
        val app = applicationContext
        val name = Library.name(task.folder)
        if (task.w <= 0 || task.h <= 0) return
        if (!Rife.prepare(app)) {
            AiJob.message = "AI tidak didukung di HP ini"
            return
        }
        // hasil versi 1.2 di cache sementara tidak dipakai lagi
        File(cacheDir, "ai").deleteRecursively()

        val penuh = Prefs(app).settings(task.folder).penuh
        val cache = AiCache(app, task.folder, task.w, task.h, penuh)
        val items = listImages(app, Uri.parse(task.folder))
        val pairs = pairsOf(items)
        AiJob.total = pairs.size
        var ready = 0
        var failed = 0
        var computed = 0
        var spent = 0L
        for ((i, pair) in pairs.withIndex()) {
            coroutineContext.ensureActive()
            val (a, b) = pair
            if (cache.has(a.uri, b.uri)) {
                ready++
            } else {
                if (noBackupFilesDir.usableSpace < MIN_FREE) {
                    AiJob.message = "Penyimpanan hampir penuh, proses dihentikan"
                    withContext(Dispatchers.Main) { AiJob.queue.clear() }
                    return
                }
                val left = if (computed > 0) " · sisa sekitar ${duration(spent / computed * (pairs.size - i))}" else ""
                report("$name: ${i + 1}/${pairs.size}$left")
                val start = SystemClock.elapsedRealtime()
                val ok = try {
                    gate.withLock { build(cache, a, b) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    false
                }
                if (ok) {
                    ready++
                    computed++
                    spent += SystemClock.elapsedRealtime() - start
                } else {
                    failed++
                }
            }
            AiJob.done = i + 1
            withContext(Dispatchers.Main) {
                Library.update(app, task.folder) { it.copy(count = items.size, done = ready, total = pairs.size) }
            }
        }
        AiJob.message = if (failed > 0) "$name: selesai, $failed transisi gagal" else "$name: selesai"
    }

    /** Dekode terpisah dari pemutar. GIF dan WebP animasi dilewati (bukan kegagalan). */
    private suspend fun build(cache: AiCache, a: Item, b: Item): Boolean {
        val moving = listOf(a, b).any { item ->
            (contentResolver.openInputStream(item.uri)?.use { animationDurationMs(it) } ?: 0L) > 0
        }
        if (moving) {
            cache.markSkipped(a.uri, b.uri)
            return true
        }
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
        runner = null
        currentJob = null
        AiJob.current = null
        AiJob.running = false
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        AiJob.queue.clear()
        AiJob.current = null
        AiJob.running = false
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val STOP = "stop"
        const val SKIP = "skip"
        private const val WAKE_MS = 12 * 60 * 60 * 1000L
        /** Model hanya dipakai satu proses pada satu waktu. */
        private val gate = Mutex()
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
fun AiPanel(folder: String, items: List<Item>, settings: Settings, loading: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf<Int?>(null) }
    var deleted by remember { mutableIntStateOf(0) }
    val pairs = remember(items) { pairsOf(items) }
    val processing = AiJob.current == folder
    val queued = AiJob.isQueued(folder)

    LaunchedEffect(pairs, settings.penuh, processing, deleted) {
        ready = null
        if (loading || processing) return@LaunchedEffect
        val cache = aiCacheForScreen(ctx, folder, settings.penuh)
        val n = withContext(Dispatchers.IO) { pairs.count { (a, b) -> cache.has(a.uri, b.uri) } }
        ready = n
        if (items.isNotEmpty()) {
            Library.update(ctx, folder) { it.copy(count = items.size, done = n, total = pairs.size) }
        }
    }

    fun start() {
        val (w, h) = screenSize(ctx)
        ContextCompat.startForegroundService(
            ctx,
            Intent(ctx, AiService::class.java).putExtra("folder", folder).putExtra("w", w).putExtra("h", h),
        )
    }

    // proses tetap dimulai walaupun notifikasi ditolak
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Cukup diproses sekali. Durasi transisi dan jeda bebas diubah kapan saja. " +
                "Hanya mengubah tampilan gambar (utuh/penuh) atau orientasi layar yang perlu proses lagi. " +
                "Proses bisa berjam-jam untuk folder besar, jadi sambil di-charge.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (processing) {
            if (AiJob.total > 0) {
                LinearProgressIndicator(
                    progress = { AiJob.done.toFloat() / AiJob.total },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(AiJob.message)
            OutlinedButton(onClick = { AiJob.cancel(ctx, folder) }, modifier = Modifier.fillMaxWidth()) {
                Text("Jeda folder ini")
            }
        } else if (queued) {
            Text("Dalam antrean, diproses setelah folder sebelumnya selesai.")
            OutlinedButton(onClick = { AiJob.cancel(ctx, folder) }, modifier = Modifier.fillMaxWidth()) {
                Text("Keluarkan dari antrean")
            }
        } else {
            ready?.let { Text("Sudah diproses: $it/${pairs.size} transisi") }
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
                enabled = !loading && ready != null && ready!! < pairs.size,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        AiJob.running -> "Masukkan antrean"
                        (ready ?: 0) > 0 -> "Lanjutkan proses"
                        else -> "Proses folder"
                    },
                )
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { AiCache.folderDir(ctx, folder).deleteRecursively() }
                        deleted++
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Hapus hasil folder ini") }
        }
    }
}
