# AA Bridge CarbitLink 1.20.2

## Cek donasi tidak lagi gagal di jaringan seluler tertentu
- Di beberapa jaringan seluler, "Cek donasi saya" gagal dengan pesan *failed to connect to
  …workers.dev … after 5000ms*, walaupun internet HP jalan. Operatornya memblokir alamat server
  donasi dan mengarahkannya ke server blokir.
- Sekarang, kalau server donasi tidak bisa dijangkau dengan cara biasa, AA Bridge mencari alamat
  aslinya lewat DNS aman (Cloudflare atau Google) lalu tersambung ke sana. Sertifikat server tetap
  diperiksa seperti biasa. Berlaku untuk cek donasi, klaim donasi dengan email, dan masa coba.
- Kalau tetap gagal, pesannya menyarankan memakai Wi-Fi lain atau DNS pribadi `dns.google`.

## Petunjuk donasi lebih jelas
- Langkah 2 sekarang menyebutkan kode HP ditempel di kolom **Pesan** Saweria (bukan di nama).
  Donasi tanpa kode di pesan tidak bisa dikenali otomatis.
- Sudah donasi tapi lupa menulis kode? Ketuk **Lupa tulis kode?**, isi email Saweria dan jumlah
  donasi persis. Kalau masih tidak bisa, kirim bukti donasi beserta kode HP lewat **Butuh bantuan?**

## Dari 1.20.1
- Tidak ada lagi layar hijau di Android Auto setelah koneksi ke mobil tersambung ulang.
