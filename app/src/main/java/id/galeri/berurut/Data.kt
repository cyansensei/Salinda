package id.galeri.berurut

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/** Satu gambar atau video di folder. [num] adalah nomor urut yang dibaca dari nama file (null = tanpa angka). */
data class Item(val name: String, val uri: Uri, val num: Long?, val video: Boolean = false)

enum class Efek { TANPA, PUDAR, MENYATU, AI }

/** [istirahat] = lama jeda setelah tiap frame, sebagai kelipatan waktu hitungnya. */
enum class Intensitas(val label: String, val istirahat: Int) {
    MAKS("Maksimal (paling cepat, HP berat dipakai)", 0),
    SEDANG("Sedang (sekitar 2x lebih lama)", 1),
    RENDAH("Rendah (sekitar 4x lebih lama, paling ringan)", 3),
}

data class Settings(
    val jedaMs: Long = 3000,
    val transisiMs: Long = 1000,
    val efek: Efek = Efek.PUDAR,
    /** true = gambar memenuhi layar (dipotong), false = gambar utuh dengan pinggir hitam */
    val penuh: Boolean = false,
    val suara: Boolean = true,
    /** batas sisi terpanjang frame transisi AI */
    val kualitas: Int = 1280,
)

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("galeri", Context.MODE_PRIVATE)

    /** Daftar folder dalam JSON. Versi lama hanya menyimpan satu folder di kunci "folder". */
    fun library(): String? = sp.getString("library", null)

    fun saveLibrary(json: String) {
        sp.edit().putString("library", json).apply()
    }

    /** Intensitas proses AI, berlaku untuk semua folder. */
    fun intensitas(): Intensitas =
        runCatching { Intensitas.valueOf(sp.getString("intensitas", null) ?: "MAKS") }.getOrDefault(Intensitas.MAKS)

    fun saveIntensitas(i: Intensitas) {
        sp.edit().putString("intensitas", i.name).apply()
    }

    fun oldFolder(): String? = sp.getString("folder", null)

    /** Pengaturan per folder; yang belum punya memakai pengaturan terakhir. */
    fun settings(folder: String): Settings {
        fun key(k: String) = "$k@$folder".let { if (sp.contains(it)) it else k }
        return Settings(
            jedaMs = sp.getLong(key("jeda"), 3000),
            transisiMs = sp.getLong(key("transisi"), 1000),
            efek = runCatching { Efek.valueOf(sp.getString(key("efek"), "PUDAR") ?: "PUDAR") }.getOrDefault(Efek.PUDAR),
            penuh = sp.getBoolean(key("penuh"), false),
            suara = sp.getBoolean(key("suara"), true),
            kualitas = sp.getInt(key("kualitas"), 1280),
        )
    }

    fun saveSettings(folder: String, s: Settings) {
        val edit = sp.edit()
        for (suffix in listOf("", "@$folder")) {
            edit.putLong("jeda$suffix", s.jedaMs)
                .putLong("transisi$suffix", s.transisiMs)
                .putString("efek$suffix", s.efek.name)
                .putBoolean("penuh$suffix", s.penuh)
                .putBoolean("suara$suffix", s.suara)
                .putInt("kualitas$suffix", s.kualitas)
        }
        edit.apply()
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
