# Tes di mobil sebelum 1.20.0

Hal-hal yang dirilis tanpa tes di mobil (1.17.0 sampai 1.19.1), ditambah perubahan di branch
`donation-claim`. Coba sambil parkir dulu. Setelah selesai, kirim log lewat **Home → Kirim log**.

## Panel samping
- [ ] Lagu diputar: cover, judul, artis, durasi dan posisi benar (log: `media extras:`).
- [ ] Musik dihentikan: panel menulis "Tidak ada musik", ikon **play**, tanpa cover lama, dan
      warna latar kembali netral. *(baru)*
- [ ] Navigasi Maps: panah belokan, jarak, nama jalan, "Tiba dalam" dan sisa jarak
      (log: `navigation: ... maneuver= eta=`).
- [ ] Kecepatan dan jarak perjalanan bergerak saat mobil jalan.

## YouTube dan suara
- [ ] Mode bioskop YouTube terbuka hanya setelah diketuk, lalu layar penuh di mobil.
- [ ] Iklan yang bisa dilewati terlewati sendiri.
- [ ] Musik lewat hotspot tidak kresek dengan batas 1,5 Mbps, dan gambar masih layak.

## Sambungan
- [ ] Head unit menampilkan "Disconnected" saat AA Bridge dihentikan dari HP.
- [ ] Hotspot dimatikan: notifikasi "Hotspot HP mati" muncul. Ketuk notifikasi, halaman hotspot
      terbuka, nyalakan lagi, dan AA Bridge menyambung sendiri. *(baru)*

## Donasi *(baru, setelah worker di-deploy)*
- [ ] HP uji dengan masa coba habis: layar Donasi → "Sudah donasi tapi lupa menulis kode HP?" →
      email dan jumlah yang salah memberi pesan "tidak ditemukan".
- [ ] Email dan jumlah yang benar dari donasi tanpa kode → aplikasi terbuka.

## Buku perjalanan dan servis *(baru)*
- [ ] Setelah satu perjalanan dan mobil ditinggal, perjalanan muncul di **Pengaturan → Buku perjalanan**
      dengan jarak yang masuk akal dibanding odometer.
- [ ] Putus-sambung di tengah jalan: km tetap bertambah dan tercatat sebagai satu perjalanan.
- [ ] Atur "Baru ganti oli" dengan jarak 2.500 km, lalu ubah tanggal pajak STNK ke 10 hari lagi.
      Sekitar 1,5 menit setelah tersambung, pengingat STNK diucapkan sekali (tidak terulang hari itu).

## Warna aksen *(baru)*
- [ ] HP donatur: pilih Emas. Beranda berubah langsung, dan panel samping di mobil ikut berubah setelah
      tersambung lagi (busur kecepatan, tombol play, kartu belokan).
- [ ] HP masa coba: warna selain Hijau terkunci dan membuka layar Donasi.

## Panel: pill info dan Terdekat *(baru)*
- [ ] Sekitar 30 detik setelah tersambung, pill cuaca muncul di bawah jadwal salat (mis. "☁ 29° · Berawan").
- [ ] Bila ganti oli/servis/STNK dekat, pill berubah jadi amber dan menggantikan cuaca.
- [ ] Isi nomor polisi di Tampilan Android Auto → Ganjil-genap. Di Jakarta, pada hari kerja dan jam berlaku
      dengan plat yang tidak sesuai tanggal, pill merah muncul.
- [ ] Ketuk **Terdekat** → **ATM** (data seluler menyala): daftar ATM terdekat dengan jarak muncul di panel
      (log: `nearby ATM: N places`).
- [ ] Ketuk satu tempat: navigasi Google Maps muncul **di layar mobil** dan kartu belokan di panel terisi
      (log: `nearby route to ...`).
- [ ] Sembunyikan situs di panel: tile Terdekat tetap ada.

## Podcast di Android Auto *(baru)*
- [ ] Pengaturan Android Auto → Customise launcher: centang AA Bridge CarbitLink (Podcast).
- [ ] Buka Podcast → Populer di Indonesia → pilih acara → putar episode.
- [ ] Hentikan di tengah, sambung lagi besoknya: Lanjutkan memutar dari posisi terakhir.
- [ ] Tombol ☆ Langganan: acara muncul di Langganan. Cari lewat suara/ikon cari.

## Panel v2 *(baru, panel-v2-spec.md)*
- [ ] Tata letak di layar mobil sama dengan mockup: jam dan cuaca, kapsul salat, kartu kecepatan/durasi/jarak,
      kartu belokan dengan jam tiba, musik, dock 5 aplikasi dengan ikon aslinya.
- [ ] Geser divider pelan dari paling sempit ke paling lebar: ukuran teks berubah halus, tidak ada yang
      terpotong, dock selalu terlihat; di atas ±600 dp panel menjadi dua kolom.
- [ ] Angka jam, kecepatan dan waktu lagu tidak bergoyang saat berganti.

## Dock: Netflix (eksperimen) dan Terdekat
- [ ] Dock berisi YouTube, Netflix, Google, Terdekat (ikon pin AA Bridge).
- [ ] Netflix: Sign In di panel, pilih film, tekan putar. Catat apakah video diputar, atau muncul pesan error
      (mis. kode M7xxx / "browser tidak didukung"). Layar penuh harus menutupi seluruh layar mobil.
