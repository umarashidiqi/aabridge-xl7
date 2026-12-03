# Kebijakan Privasi AA Bridge CarbitLink

*Berlaku sejak: [isi tanggal terbit]*

AA Bridge CarbitLink ("aplikasi") dibuat oleh Umar Asidhiqi. Kebijakan ini menjelaskan data apa yang
dipakai aplikasi, untuk apa, dan ke mana data itu dikirim.

## Ringkasnya
- Aplikasi **tidak** memiliki akun pengguna dan **tidak** menampilkan iklan.
- Lokasi, suara mikrofon, dan isi layar HP hanya dipakai di HP Anda dan di layar mobil Anda.
- Yang dikirim ke server kami hanya **kode perangkat** acak untuk masa coba gratis.

## Data yang dipakai

| Data | Untuk apa | Dikirim ke luar HP? |
|---|---|---|
| Lokasi (GPS) | Mengukur kecepatan supaya mode Layar HP berhenti saat mobil berjalan. | Tidak |
| Mikrofon | Meneruskan suara Anda ke Android Auto untuk Google Assistant dan telepon. | Tidak oleh aplikasi ini (Android Auto memprosesnya sesuai kebijakan Google) |
| Isi layar HP | Mode Layar HP: menampilkan layar HP di layar mobil, hanya setelah Anda mengetuk Mulai. | Hanya ke head unit mobil Anda, lewat hotspot atau kabel USB |
| Kode perangkat | Kode acak (hash dari ID Android, misalnya `XL7-1A2B-3C4D`) untuk mencatat awal masa coba gratis, supaya tidak terulang saat aplikasi dipasang ulang. | Ya, ke server masa coba kami (Cloudflare Workers) |
| Pembelian | Google Play memberi tahu aplikasi bahwa akun Anda sudah membeli "Buka penuh". | Diproses Google Play; kami tidak menerima data kartu atau pembayaran |
| Log diagnostik | Membantu memperbaiki masalah. Disimpan di HP. | Hanya jika **Anda sendiri** membagikannya; nomor seri head unit disamarkan |

## Pihak ketiga
- **Google Play** (pembelian): https://policies.google.com/privacy
- **Android Auto** (proyeksi, Assistant, navigasi) milik Google: https://policies.google.com/privacy
- **Cloudflare** (hosting server masa coba): https://www.cloudflare.com/privacypolicy/

## Penyimpanan dan penghapusan
Data di HP terhapus saat aplikasi dihapus. Kode perangkat dan tanggal awal masa coba di server
disimpan selama aplikasi masih tersedia. Untuk meminta penghapusan, kirim email berisi kode perangkat
Anda (ada di Pengaturan → Tentang).

## Anak-anak
Aplikasi ditujukan untuk pemilik mobil dewasa, bukan untuk anak-anak.

## Kontak
umar.namaku@gmail.com
