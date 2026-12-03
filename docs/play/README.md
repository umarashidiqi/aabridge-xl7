# Rilis di Google Play: daftar langkah

Kode versi Play ada di flavor `play` (lihat `app/build.gradle.kts` dan `app/src/play/`). CI membuat
`app-play-release.aab` sebagai artifact di setiap rilis.

## Sekali saja
1. Daftar Google Play Console (akun pribadi, US$25), lalu verifikasi identitas dan perangkat Android.
2. Buat aplikasi: nama **AA Bridge CarbitLink**, ID `io.github.umarashidiqi.aabridge`. ID tidak bisa
   diganti setelah upload pertama; kalau mau nama lain, ubah `applicationId` di flavor `play` dulu.
3. **Play App Signing**: pakai kunci rilis yang sekarang sebagai upload key (AAB dari CI sudah
   ditandatangani dengannya).
4. **Monetisasi → Produk dalam aplikasi**: buat produk sekali beli dengan ID **`unlock_full`**, isi
   harga, lalu aktifkan. ID harus sama persis dengan `PlayUnlock.PRODUCT_ID`.
5. **Konten aplikasi**:
   - Kebijakan privasi: terbitkan `privacy-policy.md` (misalnya lewat GitHub Pages) dan isi URL-nya.
   - Data Safety: `data-safety.md`.
   - Izin foreground service beserta video: `permissions.md`.
   - Rating konten (kuesioner), target audiens 18+, tanpa iklan.
6. **Halaman toko**: `listing-id.md` / `listing-en.md`, ikon 512×512, gambar fitur 1024×500, minimal
   2 tangkapan layar HP, dan foto layar mobil.
7. **Penguji lisensi** (Setup → License testing): masukkan email penguji supaya bisa membeli tanpa
   bayar sungguhan.

## Sebelum produksi (akun pribadi baru)
- **Uji tertutup** dengan minimal **12 penguji** yang ikut **14 hari berturut-turut**, lalu ajukan
  akses produksi di Play Console.
- Uji di jalur Internal/Closed: beli, pembayaran tertunda (minimarket/pulsa), Pulihkan pembelian,
  reinstall, refund (aplikasi terkunci lagi), dan sambungan ke mobil lewat hotspot dan USB.

## Setiap rilis
1. Push ke `main` seperti biasa → CI menerbitkan APK GitHub dan menyimpan AAB Play sebagai artifact.
2. Unduh `app-play-release.aab` dari artifact workflow Release, lalu unggah ke Play Console.
3. versionCode yang sama dipakai keduanya; Play menolak versionCode yang sudah pernah diunggah.
