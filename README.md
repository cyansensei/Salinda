# Galeri Berurut (Android)

Slideshow foto dari satu folder. Urutan mengikuti angka pertama di nama file
(`1-pantai.jpg`, `2-gunung.jpg`, `10-kota.jpg`). File tanpa angka tampil paling akhir.

## Cara membuat APK lewat GitHub

1. Buat repositori baru di GitHub, lalu unggah seluruh isi folder ini (termasuk folder `.github`).
2. Buka tab **Actions**. Build jalan otomatis setiap ada push, atau tekan **Run workflow**.
3. Setelah hijau, buka run tersebut. Di bagian **Artifacts** unduh `galeri-berurut-debug`.
4. Ekstrak zip-nya, lalu pasang `app-debug.apk` di HP (izinkan pemasangan dari sumber tidak dikenal).

Kalau build gagal, buka log langkah yang merah dan salin pesan errornya.

## Isi

- Pilih folder (disimpan, jadi folder terakhir terbuka sendiri)
- Jeda dan durasi transisi, boleh 0 dan boleh desimal (`0,5`)
- Efek: tanpa transisi, pudar
- Ketuk layar di mana saja: muncul Sebelumnya, Jeda/Putar, Berikutnya, Pengaturan
- Layar penuh sungguhan dan layar tetap menyala saat tayangan

Efek Menyatu (penengah gambar mirip) belum dimasukkan di versi pertama ini.
