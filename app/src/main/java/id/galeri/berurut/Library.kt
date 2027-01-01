package id.galeri.berurut

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** Satu folder di daftar. */
data class Folder(
    val uri: String,
    val name: String,
    val count: Int = 0,
    /** penanda kelompok; kosong = di halaman utama */
    val category: String = "",
    /** posisi gambar yang terakhir dilihat */
    val last: Int = 0,
)

/** Daftar folder yang ditambahkan, disimpan di penyimpanan aplikasi. Diubah dari thread utama. */
object Library {
    val folders = mutableStateListOf<Folder>()
    val categories = mutableStateListOf<String>()
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val prefs = Prefs(ctx)
        runCatching {
            val c = JSONArray(categoryPrefs(ctx).getString("kategori", "[]"))
            for (i in 0 until c.length()) categories.add(c.getString(i))
        }
        val json = prefs.library()
        if (json == null) {
            // folder terakhir dari versi sebelumnya ikut masuk daftar
            prefs.oldFolder()?.let { add(ctx, it, folderName(ctx, it)) }
            return
        }
        runCatching {
            val a = JSONArray(json)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                folders.add(
                    Folder(o.getString("uri"), o.getString("name"), o.optInt("count"), o.optString("category"), o.optInt("last")),
                )
            }
        }
    }

    fun name(uri: String): String = folders.firstOrNull { it.uri == uri }?.name ?: "Folder"

    fun add(ctx: Context, uri: String, name: String) {
        if (folders.any { it.uri == uri }) return
        folders.add(Folder(uri, name))
        Prefs(ctx).let { it.saveSettings(uri, it.settings(uri)) }
        save(ctx)
    }

    fun update(ctx: Context, uri: String, change: (Folder) -> Folder) {
        val i = folders.indexOfFirst { it.uri == uri }
        if (i < 0) return
        val next = change(folders[i])
        if (next != folders[i]) {
            folders[i] = next
            save(ctx)
        }
    }

    fun remove(ctx: Context, uri: String) {
        folders.removeAll { it.uri == uri }
        save(ctx)
    }

    private fun categoryPrefs(ctx: Context) = ctx.getSharedPreferences("galeri", Context.MODE_PRIVATE)

    private fun saveCategories(ctx: Context) {
        categoryPrefs(ctx).edit().putString("kategori", JSONArray(categories.toList()).toString()).apply()
    }

    /** Tambah kelompok kosong tanpa nama; isinya cuma penanda unik. */
    fun addCategory(ctx: Context) {
        categories.add(java.util.UUID.randomUUID().toString())
        saveCategories(ctx)
    }

    /** Isi kategori tidak ikut terhapus, hanya kembali ke halaman utama. */
    fun removeCategory(ctx: Context, name: String) {
        for (f in folders.filter { it.category == name }) move(ctx, f.uri, "")
        categories.remove(name)
        saveCategories(ctx)
    }

    fun move(ctx: Context, uri: String, category: String) {
        update(ctx, uri) { it.copy(category = category) }
    }

    /** Pindahkan folder [uri] ke posisi folder [target]. */
    fun reorder(ctx: Context, uri: String, target: String) {
        val from = folders.indexOfFirst { it.uri == uri }
        val to = folders.indexOfFirst { it.uri == target }
        if (from < 0 || to < 0 || from == to) return
        folders.add(to, folders.removeAt(from))
        save(ctx)
    }

    fun reorderGroup(ctx: Context, group: String, target: String) {
        val from = categories.indexOf(group)
        val to = categories.indexOf(target)
        if (from < 0 || to < 0 || from == to) return
        categories.add(to, categories.removeAt(from))
        saveCategories(ctx)
    }

    /** Hanya satu folder terakhir yang diingat posisinya; yang lain kembali ke awal. */
    fun setLast(ctx: Context, uri: String, index: Int) {
        var changed = false
        for (i in folders.indices) {
            val next = if (folders[i].uri == uri) index else 0
            if (folders[i].last != next) {
                folders[i] = folders[i].copy(last = next)
                changed = true
            }
        }
        if (changed) save(ctx)
    }

    private fun save(ctx: Context) {
        val a = JSONArray()
        for (f in folders) {
            a.put(
                JSONObject().put("uri", f.uri).put("name", f.name)
                    .put("count", f.count).put("category", f.category).put("last", f.last),
            )
        }
        Prefs(ctx).saveLibrary(a.toString())
    }
}
