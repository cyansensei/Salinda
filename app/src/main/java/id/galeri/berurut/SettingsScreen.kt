package id.galeri.berurut

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private fun parseSeconds(text: String): Long? {
    val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    if (v < 0) return null
    return (minOf(v, 60.0) * 1000).toLong()
}

private fun formatSeconds(ms: Long): String =
    (ms / 1000.0).toString().removeSuffix(".0").replace('.', ',')

@Composable
fun SettingsScreen(
    folderName: String?,
    count: Int,
    loading: Boolean,
    error: String?,
    settings: Settings,
    onPickFolder: () -> Unit,
    onChange: (Settings) -> Unit,
    onStart: () -> Unit,
) {
    var jedaText by remember { mutableStateOf(formatSeconds(settings.jedaMs)) }
    var transisiText by remember { mutableStateOf(formatSeconds(settings.transisiMs)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text("Galeri Berurut", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Gambar, GIF, WebP, dan video tampil bergantian sesuai nomor di nama file, misalnya 1-pantai.jpg, 2-gunung.jpg, 10-kota.jpg.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPickFolder, modifier = Modifier.fillMaxWidth()) {
                Text(if (folderName == null) "Pilih folder" else "Ganti folder")
            }
            when {
                loading -> Text("Membaca folder…")
                error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                folderName != null -> Text("$folderName  ·  $count file")
            }
        }

        OutlinedTextField(
            value = jedaText,
            onValueChange = { t ->
                jedaText = t
                parseSeconds(t)?.let { onChange(settings.copy(jedaMs = it)) }
            },
            label = { Text("Jeda (detik)") },
            supportingText = { Text("Lama gambar tampil setelah transisi. Boleh 0. Video diputar sampai habis, GIF dan WebP animasi minimal satu putaran.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        Column {
            Text("Efek transisi", fontWeight = FontWeight.Medium)
            RadioRow("Tanpa transisi", settings.efek == Efek.TANPA) { onChange(settings.copy(efek = Efek.TANPA)) }
            RadioRow("Pudar (tanpa layar gelap)", settings.efek == Efek.PUDAR) { onChange(settings.copy(efek = Efek.PUDAR)) }
            RadioRow("Menyatu (untuk gambar diam yang mirip)", settings.efek == Efek.MENYATU) { onChange(settings.copy(efek = Efek.MENYATU)) }
            RadioRow("AI (percobaan, untuk ilustrasi/anime)", settings.efek == Efek.AI) { onChange(settings.copy(efek = Efek.AI)) }
            if (settings.efek == Efek.AI) {
                Text(
                    "Frame perantara dihitung saat tayangan berjalan lalu disimpan. Selama belum siap dipakai pudar. Progresnya terlihat di menu bawah.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        OutlinedTextField(
            value = transisiText,
            onValueChange = { t ->
                transisiText = t
                parseSeconds(t)?.let { onChange(settings.copy(transisiMs = it)) }
            },
            label = { Text("Durasi transisi (detik)") },
            supportingText = { Text("Boleh 0. Tidak dipakai jika tanpa transisi. Menyatu butuh gambar yang mirip, misalnya foto beruntun. Jika berbeda jauh, otomatis dipakai pudar.") },
            singleLine = true,
            enabled = settings.efek != Efek.TANPA,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )

        Column {
            Text("Tampilan gambar", fontWeight = FontWeight.Medium)
            RadioRow("Utuh (ada pinggir hitam)", !settings.penuh) { onChange(settings.copy(penuh = false)) }
            RadioRow("Penuh layar (bagian pinggir terpotong)", settings.penuh) { onChange(settings.copy(penuh = true)) }
        }

        Column {
            Text("Suara video", fontWeight = FontWeight.Medium)
            RadioRow("Nyala", settings.suara) { onChange(settings.copy(suara = true)) }
            RadioRow("Mati", !settings.suara) { onChange(settings.copy(suara = false)) }
        }

        Button(
            onClick = onStart,
            enabled = count > 0 && !loading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Mulai")
        }
        Text(
            "Saat tayangan berjalan, ketuk layar di mana saja untuk memunculkan tombol kendali. Ketuk lagi untuk menyembunyikannya.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}
