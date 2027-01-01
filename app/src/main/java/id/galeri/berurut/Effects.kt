package id.galeri.berurut

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.random.Random

private class Grain(val x: Float, val y: Float, val dx: Float, val dy: Float, val start: Float, val size: Float, val color: Color)

private class Burst(val grains: List<Grain>)

private class Flight(val image: ImageBitmap?, val from: Rect, val to: Rect)

/** Efek yang digambar di atas halaman: butiran saat dihapus, dan folder yang terbang masuk ke kelompok. */
class Effects {
    private val bursts = mutableStateListOf<Burst>()
    private val flights = mutableStateListOf<Flight>()

    /** Pecah [area] jadi butiran dengan warna diambil dari [image]; tanpa gambar dipakai abu-abu kartu. */
    fun burst(area: Rect, image: ImageBitmap?) {
        val bitmap = image?.asAndroidBitmap()
        val columns = 28
        val cell = area.width / columns
        val rows = (area.height / cell).roundToInt()
        val grains = ArrayList<Grain>(columns * rows)
        // potongan tengah gambar, sama seperti yang tampil di ubin
        val scale = bitmap?.let { maxOf(area.width / it.width, area.height / it.height) } ?: 1f
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val px = (column + 0.5f) * cell
                val py = (row + 0.5f) * cell
                val color = if (bitmap != null) {
                    val bx = ((px - area.width / 2) / scale + bitmap.width / 2f).toInt().coerceIn(0, bitmap.width - 1)
                    val by = ((py - area.height / 2) / scale + bitmap.height / 2f).toInt().coerceIn(0, bitmap.height - 1)
                    Color(bitmap.getPixel(bx, by))
                } else {
                    val v = 0.18f + Random.nextFloat() * 0.3f
                    Color(v, v, v)
                }
                grains.add(
                    Grain(
                        x = area.left + px,
                        y = area.top + py,
                        dx = (Random.nextFloat() - 0.5f) * area.width * 0.9f,
                        dy = (Random.nextFloat() - 0.65f) * area.height * 0.6f,
                        start = (column.toFloat() / columns) * 0.22f + Random.nextFloat() * 0.08f,
                        size = cell,
                        color = color,
                    ),
                )
            }
        }
        bursts.add(Burst(grains))
    }

    fun fly(image: ImageBitmap?, from: Rect, to: Rect) {
        flights.add(Flight(image, from, to))
    }

    @Composable
    fun Layer() {
        bursts.forEach { burst ->
            key(burst) {
                val time = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    time.animateTo(1f, tween(950, easing = LinearEasing))
                    bursts.remove(burst)
                }
                Canvas(Modifier.fillMaxSize()) {
                    for (g in burst.grains) {
                        val p = ((time.value - g.start) / (1f - g.start)).coerceIn(0f, 1f)
                        if (p >= 1f) continue
                        val move = 1f - (1f - p) * (1f - p)
                        val at = Offset(g.x + g.dx * move, g.y + g.dy * move + p * p * 60.dp.toPx())
                        if (p == 0f) {
                            drawRect(g.color, Offset(at.x - g.size / 2, at.y - g.size / 2), Size(g.size + 1f, g.size + 1f))
                        } else {
                            drawCircle(g.color, radius = g.size * 0.5f * (1f - p * 0.8f), center = at, alpha = 1f - p)
                        }
                    }
                }
            }
        }
        flights.forEach { flight ->
            key(flight) {
                val time = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    time.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
                    flights.remove(flight)
                }
                Canvas(Modifier.fillMaxSize()) {
                    val p = time.value
                    val scale = 1f - 0.7f * p
                    val w = flight.from.width * scale
                    val h = flight.from.height * scale
                    val start = flight.from.center
                    val end = flight.to.center
                    // melengkung sedikit ke atas sebelum jatuh ke dalam tumpukan
                    val lift = 70.dp.toPx() * 4f * p * (1f - p)
                    val center = Offset(start.x + (end.x - start.x) * p, start.y + (end.y - start.y) * p - lift)
                    val alpha = if (p > 0.8f) (1f - p) * 5f else 1f
                    rotate(-14f * p, center) {
                        val topLeft = Offset(center.x - w / 2, center.y - h / 2)
                        val image = flight.image
                        if (image == null) {
                            drawRect(Color(0xFF4A4A4A), topLeft, Size(w, h), alpha = alpha)
                        } else {
                            val cut = minOf(image.width / flight.from.width, image.height / flight.from.height)
                            val sw = (flight.from.width * cut).toInt()
                            val sh = (flight.from.height * cut).toInt()
                            drawImage(
                                image,
                                srcOffset = IntOffset((image.width - sw) / 2, (image.height - sh) / 2),
                                srcSize = IntSize(sw, sh),
                                dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
                                dstSize = IntSize(w.toInt(), h.toInt()),
                                alpha = alpha,
                            )
                        }
                    }
                }
            }
        }
    }
}

class MenuAction(val label: String, val danger: Boolean = false, val onClick: () -> Unit)

private val Danger = Color(0xFFFF7B72)

/** Menu kecil di dekat ubin yang ditahan, dengan animasi muncul dari arah ubinnya. */
@Composable
fun HoldMenu(anchor: Rect, actions: List<MenuAction>, onDismiss: () -> Unit) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f * appear.value.coerceIn(0f, 1f)))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        val width = 220.dp
        val height = 48.dp * actions.size + 12.dp
        val gap = 10.dp
        var x = 0.dp
        var y = 0.dp
        var above = true
        with(androidx.compose.ui.platform.LocalDensity.current) {
            x = (anchor.center.x.toDp() - width / 2).coerceIn(12.dp, maxWidth - width - 12.dp)
            above = anchor.top.toDp() - height - gap > 48.dp
            y = if (above) anchor.top.toDp() - height - gap else anchor.bottom.toDp() + gap
        }
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier
                .offset(x, y)
                .width(width)
                .graphicsLayer {
                    val s = 0.8f + 0.2f * appear.value
                    scaleX = s
                    scaleY = s
                    alpha = appear.value.coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(0.5f, if (above) 1f else 0f)
                }
                .shadow(20.dp, shape)
                .clip(shape)
                .background(Color(0xFF262626))
                .border(1.dp, Color(0xFF3A3A3A), shape)
                .padding(vertical = 6.dp),
        ) {
            for (action in actions) {
                val color = if (action.danger) Danger else Color(0xFFF0F0F0)
                Row(
                    Modifier.fillMaxWidth().height(48.dp).clickable(onClick = action.onClick).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Canvas(Modifier.size(19.dp)) {
                        val thick = 1.6.dp.toPx()
                        drawCircle(color, radius = size.width / 2 - thick, style = Stroke(thick))
                        if (action.danger) {
                            drawLine(color, Offset(size.width * 0.3f, size.height / 2), Offset(size.width * 0.7f, size.height / 2), thick, StrokeCap.Round)
                        } else {
                            drawLine(color, Offset(size.width * 0.3f, size.height * 0.52f), Offset(size.width * 0.45f, size.height * 0.66f), thick, StrokeCap.Round)
                            drawLine(color, Offset(size.width * 0.45f, size.height * 0.66f), Offset(size.width * 0.72f, size.height * 0.38f), thick, StrokeCap.Round)
                        }
                    }
                    Text(action.label, color = color, fontSize = 15.sp)
                }
            }
        }
    }
}
