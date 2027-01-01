package id.galeri.berurut

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Pilihan tampilan halaman utama, disimpan di penyimpanan aplikasi. */
object Display {
    var hidden by mutableStateOf(false)
        private set
    var tall by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("galeri", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        // setiap aplikasi dibuka, thumbnail mulai dalam keadaan tersembunyi
        hidden = true
        tall = prefs(ctx).getBoolean("gridTinggi", false)
    }

    fun toggleHidden(ctx: Context) {
        hidden = !hidden
    }

    fun toggleTall(ctx: Context) {
        tall = !tall
        prefs(ctx).edit().putBoolean("gridTinggi", tall).apply()
    }

    /** lebar dibanding tinggi ubin */
    val ratio: Float get() = 2f / 3f
}
