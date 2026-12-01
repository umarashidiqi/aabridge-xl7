# AA Bridge XL7 1.6.0

## Baru: dua mode, pilih sendiri
Di Beranda ada pilihan **Android Auto | Layar HP**.

- **Android Auto**: seperti sebelumnya.
- **Layar HP**: layar HP tampil apa adanya di XL7, jadi YouTube dan aplikasi video lain bisa ditonton.
  - Android meminta izin berbagi layar setiap kali tersambung; ketuk **Mulai**.
  - Miringkan HP untuk video layar penuh.
  - Suara keluar lewat Bluetooth HP ke mobil.
  - Sentuhan di layar mobil tidak berfungsi di mode ini, jadi kendalikan dari HP.
  - Tombol Home/Back di mobil tidak mengakhiri mode ini, supaya tidak terhenti kalau tersentuh penumpang. Ganti mode dari HP.

## Pengaman saat berjalan
Di **Pengaturan → Lanjutan → Layar HP → Batasi layar HP saat berjalan** (nyala bawaan):
- **Nyala**: di atas 10 km/jam (GPS), mobil otomatis pindah ke Android Auto.
- **Mati**: layar HP tetap tampil saat berjalan, misalnya untuk tontonan anak-anak di kursi belakang.
  Jangan menonton sambil menyetir.

## Baru: Fermata Auto (video) di Android Auto
Pengaturan → Lanjutan → Android Auto → **Identitas head unit developer (Fermata Auto)**.
AA Bridge lalu mengaku sebagai Desktop Head Unit Google, satu-satunya head unit yang diizinkan
Android Auto menjalankan aplikasi layar penuh seperti Fermata Auto.
- Bawaan mati. Setelah dinyalakan, Android Auto menyambung ulang dan bisa meminta izin mobil baru.
- Bergantung pada pengaturan server Google, jadi bisa berhenti berfungsi tanpa update apa pun.
  Mode Layar HP tetap jalan pasti.

## Baru: Tampilan Android Auto
Pengaturan → **Tampilan Android Auto**:
- **Ukuran tampilan**: Kecil, Sedang, Besar, Sangat besar. Menggantikan pengaturan DPI manual.
- **Tema**: Otomatis (matahari), Ikuti HP, Siang, Malam. Berubah dalam beberapa detik.
- **Nama di Android Auto**: bawaannya "Suzuki XL7".
- **Aplikasi dan wallpaper**: tombol pintas ke pengaturan Android Auto, dengan petunjuk menunya.

## Pembaruan aplikasi
- Pengecekan pembaruan dari repo umarashidiqi/aabridge-xl7, sekarang berbahasa Indonesia dan menampilkan catatan rilisnya.
- Kalau aplikasi yang terpasang dibuat dengan kunci lain (misalnya build dari komputer), aplikasi menjelaskan
  bahwa versi lama harus dihapus dulu, bukan gagal dengan "App not installed".
