package id.galeri.berurut

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/** Gambar siap tampil, beserta latar buramnya dan warna dominannya. */
class Pic(val image: ImageBitmap, val backdrop: ImageBitmap, val accent: Color)

fun picOf(bitmap: Bitmap): Pic {
    // diperkecil dulu, jadi buram dan hitungan warnanya ringan di semua versi Android
    val scale = 64f / maxOf(bitmap.width, bitmap.height)
    val w = maxOf(1, (bitmap.width * scale).toInt())
    val h = maxOf(1, (bitmap.height * scale).toInt())
    val soft = Bitmap.createScaledBitmap(bitmap, w, h, true)
    var px = IntArray(w * h)
    soft.getPixels(px, 0, w, 0, 0, w, h)
    val accent = accentOf(px)
    repeat(3) {
        px = boxBlur(px, w, h, 1, 0)
        px = boxBlur(px, w, h, 0, 1)
    }
    val backdrop = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    return Pic(bitmap.asImageBitmap(), backdrop.asImageBitmap(), accent)
}

private fun boxBlur(src: IntArray, w: Int, h: Int, dx: Int, dy: Int): IntArray {
    val out = IntArray(src.size)
    for (y in 0 until h) {
        for (x in 0 until w) {
            var r = 0
            var g = 0
            var b = 0
            for (k in -2..2) {
                val p = src[(y + k * dy).coerceIn(0, h - 1) * w + (x + k * dx).coerceIn(0, w - 1)]
                r += (p shr 16) and 255
                g += (p shr 8) and 255
                b += p and 255
            }
            out[y * w + x] = (255 shl 24) or ((r / 5) shl 16) or ((g / 5) shl 8) or (b / 5)
        }
    }
    return out
}

/** Rata-rata warna, piksel yang lebih berwarna diberi bobot lebih; terangnya disamakan agar terbaca. */
private fun accentOf(px: IntArray): Color {
    var r = 0f
    var g = 0f
    var b = 0f
    var total = 0f
    val hsv = FloatArray(3)
    for (p in px) {
        android.graphics.Color.colorToHSV(p, hsv)
        val weight = hsv[1] * hsv[1] * hsv[2] + 0.01f
        r += ((p shr 16) and 255) * weight
        g += ((p shr 8) and 255) * weight
        b += (p and 255) * weight
        total += weight
    }
    android.graphics.Color.RGBToHSV((r / total).toInt(), (g / total).toInt(), (b / total).toInt(), hsv)
    hsv[1] = minOf(hsv[1], 0.65f)
    hsv[2] = 0.9f
    return Color(android.graphics.Color.HSVToColor(hsv))
}
