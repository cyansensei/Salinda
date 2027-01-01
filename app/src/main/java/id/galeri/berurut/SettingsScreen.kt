package id.galeri.berurut

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun parseSeconds(text: String): Long? {
    val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    if (v < 0) return null
    return (minOf(v, 60.0) * 1000).toLong()
}

private fun formatSeconds(ms: Long): String =
    (ms / 1000.0).toString().removeSuffix(".0").replace('.', ',')

private val Top = Color(0xFF0B0B0B)
private val Sheet = Color(0xFF1A1A1A)
private val Panel = Color(0xFF222222)
private val Control = Color(0xFF2E2E2E)
private val Line = Color(0xFF333333)
private val Ink = Color(0xFFF0F0F0)
private val Muted = Color(0xFF9A9A9A)

/** Pengaturan sebelum tayang: kepala gelap, lembar membulat berisi kartu, dan tombol mulai di bawah. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    folderName: String,
    items: List<Item>,
    loading: Boolean,
    error: String?,
    settings: Settings,
    onBack: () -> Unit,
    onChange: (Settings) -> Unit,
    last: Int,
    onStart: (from: Int) -> Unit,
) {
    val count = items.size
    Column(Modifier.fillMaxSize().background(Top).statusBarsPadding().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton("‹", 44, onBack)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(folderName, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (loading) "Membaca folder…" else error ?: "$count gambar",
                    color = if (error != null) MaterialTheme.colorScheme.error else Muted,
                    fontSize = 13.sp,
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Sheet),
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Section("Waktu") {
                    SecondsRow("Jeda", settings.jedaMs) { onChange(settings.copy(jedaMs = it)) }
                    if (settings.efek != Efek.TANPA) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                        SecondsRow("Durasi transisi", settings.transisiMs) { onChange(settings.copy(transisiMs = it)) }
                    }
                }
                Section("Transisi") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (e in Efek.entries) {
                            Chip(e.label, settings.efek == e) { onChange(settings.copy(efek = e)) }
                        }
                    }
                }
                Section("Tampilan gambar") {
                    Segmented("Utuh", "Penuh layar", !settings.penuh) { onChange(settings.copy(penuh = !it)) }
                }
                if (!settings.penuh) {
                    Section("Latar pinggir") {
                        Segmented("Buram", "Hitam", settings.blur) { onChange(settings.copy(blur = it)) }
                    }
                }
                Text(
                    "Saat tayang: ketuk untuk tombol kendali, geser untuk ganti gambar, cubit untuk memperbesar.",
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            val resume = last in 1 until count
            val ready = count > 0 && !loading
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (resume) RoundButton("↺", 52) { if (ready) onStart(0) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(CircleShape)
                        .background(if (ready) Ink else Control)
                        .clickable(enabled = ready) { onStart(if (resume) last else 0) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (resume) "Lanjutkan  ${last + 1}/$count" else "Mulai",
                        color = if (ready) Top else Muted,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun RoundButton(symbol: String, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Control).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(symbol, color = Ink, fontSize = 24.sp) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Panel)
                .border(1.dp, Line, RoundedCornerShape(20.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
    }
}

/** Baris angka detik: tombol kurang, isian yang bisa diketik, tombol tambah. */
@Composable
private fun SecondsRow(label: String, ms: Long, onChange: (Long) -> Unit) {
    var text by remember { mutableStateOf(formatSeconds(ms)) }
    fun step(by: Long) {
        val next = (ms + by).coerceIn(0L, 60_000L)
        text = formatSeconds(next)
        onChange(next)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
        RoundButton("−", 36) { step(-100) }
        BasicTextField(
            value = text,
            onValueChange = { t ->
                text = t
                parseSeconds(t)?.let(onChange)
            },
            singleLine = true,
            textStyle = TextStyle(color = Ink, fontSize = 15.sp, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(Ink),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(48.dp),
        )
        Text("dtk", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(end = 10.dp))
        RoundButton("+", 36) { step(100) }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (selected) Ink else Control)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (selected) Top else Ink, fontSize = 14.sp) }
}

@Composable
private fun Segmented(first: String, second: String, isFirst: Boolean, onChange: (first: Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(first, isFirst, Modifier.weight(1f)) { onChange(true) }
        Chip(second, !isFirst, Modifier.weight(1f)) { onChange(false) }
    }
}
