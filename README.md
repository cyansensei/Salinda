# Galeri Berurut (Android)

Slideshow foto, GIF, WebP animasi, dan video dari satu folder. Urutan mengikuti angka pertama di nama file
(`1-pantai.jpg`, `2-gunung.jpg`, `10-kota.jpg`). File tanpa angka tampil paling akhir.

## Cara membuat APK lewat GitHub

1. Buat repositori baru di GitHub, lalu unggah seluruh isi folder ini (termasuk folder `.github`).
2. Buka tab **Actions**. Build jalan otomatis setiap ada push, atau tekan **Run workflow**.
3. Setelah hijau, buka run tersebut. Di bagian **Artifacts** unduh `galeri-berurut-debug`.
4. Ekstrak zip-nya, lalu pasang `app-debug.apk` di HP (izinkan pemasangan dari sumber tidak dikenal).

Kalau build gagal, buka log langkah yang merah dan salin pesan errornya.

## Isi

- Daftar banyak folder di halaman awal, dengan status proses; tiap folder punya pengaturan sendiri
- Proses beberapa folder lewat antrean; hasil tersimpan, durasi transisi dan jeda bisa diubah tanpa proses ulang
- Transisi AI (percobaan): semua folder diproses dulu lewat tombol di pengaturan (bisa dijeda dan dilanjutkan), lalu tayangan hanya memutar hasilnya. Frame perantara dibuat model RIFE v4.6 memakai [rife-ncnn-vulkan](https://github.com/nihui/rife-ncnn-vulkan) (lisensi MIT) dan [ncnn](https://github.com/Tencent/ncnn). Hanya arm64
- Video (mp4, m4v, webm, mkv, 3gp, mov) diputar sampai habis; suara bisa dimatikan
- GIF dan WebP animasi bergerak di Android 9 ke atas (di Android 8 tampil diam)
- Jeda dan durasi transisi, boleh 0 dan boleh desimal (`0,5`)
- Efek: tanpa transisi, pudar, menyatu (penengah gerak untuk gambar yang mirip)
- Ketuk layar di mana saja: muncul Sebelumnya, Jeda/Putar, Berikutnya, Pengaturan (tetap tampil sampai diketuk lagi)
- Bar progres kecil dengan detik di atas menu untuk video, GIF, dan WebP animasi
- Layar penuh sungguhan dan layar tetap menyala saat tayangan

