package id.galeri.berurut

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Pilihan tampilan halaman utama, disimpan di penyimpanan aplikasi. */
object Display {
    var hidden by mutableStateOf(false)
        private set
    var tall by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("galeri", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        hidden = prefs(ctx).getBoolean("sembunyi", false)
        tall = prefs(ctx).getBoolean("gridTinggi", false)
    }

    fun toggleHidden(ctx: Context) {
        hidden = !hidden
        prefs(ctx).edit().putBoolean("sembunyi", hidden).apply()
    }

    fun toggleTall(ctx: Context) {
        tall = !tall
        prefs(ctx).edit().putBoolean("gridTinggi", tall).apply()
    }

    /** lebar dibanding tinggi ubin */
    val ratio: Float get() = if (tall) 2f / 3f else 1f
}

/** Ikon mata; [slashed] menambahkan garis coret. */
@Composable
fun EyeIcon(slashed: Boolean, color: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        val eye = Path().apply {
            moveTo(w * 0.05f, h * 0.5f)
            quadraticBezierTo(w * 0.5f, h * 0.05f, w * 0.95f, h * 0.5f)
            quadraticBezierTo(w * 0.5f, h * 0.95f, w * 0.05f, h * 0.5f)
        }
        drawPath(eye, color, style = stroke)
        drawCircle(color, radius = w * 0.13f, style = stroke)
        if (slashed) drawLine(color, Offset(w * 0.15f, h * 0.88f), Offset(w * 0.85f, h * 0.12f), w * 0.1f, StrokeCap.Round)
    }
}

/** Ikon dua bentuk grid: dua kotak memanjang atau tiga kotak. */
@Composable
fun GridIcon(columns: Int, color: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Canvas(modifier) {
        val gap = size.width * 0.1f
        val w = (size.width - gap * (columns - 1)) / columns
        val h = if (columns == 2) size.height * 0.85f else w
        for (i in 0 until columns) {
            drawRect(color, Offset(i * (w + gap), (size.height - h) / 2f), Size(w, h))
        }
    }
}
