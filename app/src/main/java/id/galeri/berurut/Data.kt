package id.galeri.berurut

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/** Satu gambar atau video di folder. [num] adalah nomor urut yang dibaca dari nama file (null = tanpa angka). */
data class Item(val name: String, val uri: Uri, val num: Long?, val video: Boolean = false)

enum class Efek { TANPA, PUDAR, MENYATU, AI }

data class Settings(
    val jedaMs: Long = 3000,
    val transisiMs: Long = 1000,
    val efek: Efek = Efek.PUDAR,
    /** true = gambar memenuhi layar (dipotong), false = gambar utuh dengan pinggir hitam */
    val penuh: Boolean = false,
    val suara: Boolean = true,
)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("galeri", Context.MODE_PRIVATE)

    fun folder(): Uri? = sp.getString("folder", null)?.let { Uri.parse(it) }

    fun saveFolder(u: Uri) {
        sp.edit().putString("folder", u.toString()).apply()
    }

    fun settings(): Settings = Settings(
        jedaMs = sp.getLong("jeda", 3000),
        transisiMs = sp.getLong("transisi", 1000),
        efek = runCatching { Efek.valueOf(sp.getString("efek", "PUDAR") ?: "PUDAR") }.getOrDefault(Efek.PUDAR),
        penuh = sp.getBoolean("penuh", false),
        suara = sp.getBoolean("suara", true),
    )

    fun saveSettings(s: Settings) {
        sp.edit()
            .putLong("jeda", s.jedaMs)
            .putLong("transisi", s.transisiMs)
            .putString("efek", s.efek.name)
            .putBoolean("penuh", s.penuh)
            .putBoolean("suara", s.suara)
            .apply()
    }
}

/* ---------- Urutan berdasarkan nomor di nama file ---------- */

private val leadingNumber = Regex("^\\D{0,3}(\\d+)")
private val anyNumber = Regex("(\\d+)")
private val chunk = Regex("\\d+|\\D+")

/** Angka pertama di nama file (tanpa ekstensi). Contoh: "2-gunung.jpg" -> 2, "foto10.png" -> 10. */
fun numberOf(name: String): Long? {
    val base = name.substringBeforeLast('.', name)
    val m = leadingNumber.find(base) ?: anyNumber.find(base)
    return m?.groupValues?.get(1)?.toLongOrNull()
}

/** Urut abjad yang membaca angka sebagai bilangan (foto2 sebelum foto10). */
fun naturalCompare(a: String, b: String): Int {
    val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
    val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
    for (i in 0 until minOf(x.size, y.size)) {
        val p = x[i]
        val q = y[i]
        val c = if (p[0].isDigit() && q[0].isDigit()) p.toBigInteger().compareTo(q.toBigInteger()) else p.compareTo(q)
        if (c != 0) return c
    }
    return x.size - y.size
}

private val itemOrder = Comparator<Item> { a, b ->
    val an = a.num ?: Long.MAX_VALUE
    val bn = b.num ?: Long.MAX_VALUE
    if (an != bn) an.compareTo(bn) else naturalCompare(a.name, b.name)
}

private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
private val videoExt = setOf("mp4", "m4v", "webm", "mkv", "3gp", "mov")

/** Baca semua gambar dan video di folder (termasuk subfolder sampai 3 tingkat), lalu urutkan. */
fun listImages(ctx: Context, tree: Uri): List<Item> {
    val root = DocumentFile.fromTreeUri(ctx, tree) ?: return emptyList()
    val out = ArrayList<Item>()
    fun walk(dir: DocumentFile, depth: Int) {
        for (f in dir.listFiles()) {
            if (f.isDirectory) {
                if (depth < 3) walk(f, depth + 1)
            } else {
                val n = f.name ?: continue
                val ext = n.substringAfterLast('.', "").lowercase()
                val type = f.type.orEmpty()
                val video = type.startsWith("video/") || ext in videoExt
                if (video || type.startsWith("image/") || ext in imageExt) {
                    out.add(Item(n, f.uri, numberOf(n), video))
                }
            }
        }
    }
    walk(root, 0)
    return out.sortedWith(itemOrder)
}
