package id.galeri.berurut

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/** Satu folder di daftar. [done] dari [total] transisi AI sudah diproses. */
data class Folder(
    val uri: String,
    val name: String,
    val count: Int = 0,
    val done: Int = 0,
    val total: Int = 0,
)

/** Daftar folder yang ditambahkan, disimpan di penyimpanan aplikasi. Diubah dari thread utama. */
object Library {
    val folders = mutableStateListOf<Folder>()
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val prefs = Prefs(ctx)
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
                    Folder(o.getString("uri"), o.getString("name"), o.optInt("count"), o.optInt("done"), o.optInt("total")),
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

    private fun save(ctx: Context) {
        val a = JSONArray()
        for (f in folders) {
            a.put(
                JSONObject().put("uri", f.uri).put("name", f.name)
                    .put("count", f.count).put("done", f.done).put("total", f.total),
            )
        }
        Prefs(ctx).saveLibrary(a.toString())
    }
}
