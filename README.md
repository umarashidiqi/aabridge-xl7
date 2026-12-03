<p align="center">
  <img src="docs/icon.svg" alt="AA Bridge CarbitLink" width="144" />
</p>

<h1 align="center">AA Bridge CarbitLink</h1>

**AA Bridge CarbitLink** menampilkan Android Auto di layar head unit bawaan mobil yang memakai
**CarbitLink** (EasyConnection), seperti **Suzuki XL7** dan **Ertiga**, lewat hotspot HP atau kabel USB.
Tanpa adaptor tambahan.

Aplikasi berjalan di HP Android. Ia menjalankan sesi Android Auto di HP lalu mengirim gambarnya ke
layar mobil. Sentuhan di layar mobil dikirim balik ke Android Auto.

> Ini fork untuk head unit CarbitLink dari [AA Bridge](https://github.com/alimorgaan/AA-Bridge). Mode kabel USB,
> QDLink, Wi-Fi Direct dan alat developer sudah dihapus. Untuk mobil lain, pakai versi aslinya.

## Mobil dan HP yang sudah dites

- **Mobil:** Suzuki XL7, head unit CarbitLink `HYTY47`, layar 1024×600. Suzuki Ertiga dilaporkan
  berjalan juga.
- **HP:** Xiaomi Mi 8 dengan LineageOS 22.2 (Android 15) dan Android Auto 18.1.

## Yang dibutuhkan

- HP Android 12 atau lebih baru (Android Auto versi terbaru butuh Android 12+), dengan Android Auto
  terpasang.
- HP bisa menyalakan hotspot.
- Bluetooth HP sudah dipasangkan dengan mobil, untuk suara musik, navigasi dan telepon.

## Unduh

Unduh [AA-Bridge.apk](https://github.com/umarashidiqi/aabridge-xl7/releases/latest/download/AA-Bridge.apk)
dari rilis terbaru. Android akan meminta izin sekali untuk memasang aplikasi dari browser. Aplikasi
mengecek pembaruan sendiri dari repo ini.

## Persiapan (sekali saja)

Aplikasi memandu langkah-langkah ini saat pertama dibuka:

1. Izinkan notifikasi, lokasi dan mikrofon.
2. Aktifkan mode developer Android Auto: buka pengaturan Android Auto, gulir ke paling bawah, ketuk
   **Version** 10 kali. Di Xiaomi dengan tombol navigasi di layar, Version bisa tertutup; miringkan
   HP atau pakai navigasi gestur.
3. Nyalakan server Android Auto: ketuk ⋮, lalu **Start head unit server**.
4. Sambungkan ke mobil (lihat di bawah).

Saat pertama kali tersambung, Android Auto meminta persetujuan di HP. Buka kunci HP, ketuk
**Continue**, dan izinkan semuanya, termasuk **akses notifikasi** untuk Android Auto.

## Pakai kabel USB

Colok kabel data USB dari HP ke port USB head unit, lalu pilih **AA Bridge CarbitLink → Selalu** saat Android
bertanya. AA Bridge tersambung sendiri tanpa hotspot. Cabut kabel untuk berhenti.

## Setiap berkendara

1. Nyalakan hotspot HP.
2. Di layar mobil, sambungkan head unit ke hotspot HP itu (menu Jaringan / Wi-Fi), lalu buka halaman
   sambungan ponsel (phone-link).
3. Buka AA Bridge CarbitLink dan ketuk **Sambungkan ke mobil**.

Android Auto muncul sendiri di layar mobil. Aplikasi boleh ditutup setelah itu; koneksi tetap
berjalan di notifikasi.

## Tampilan Android Auto

Di **Pengaturan → Tampilan Android Auto**:
- **Ukuran tampilan**: Kecil sampai Sangat besar, untuk ikon dan teks di layar mobil.
- **Posisi setir**: Kanan (bawaan, mobil Indonesia seperti XL7 dan Ertiga) atau Kiri; dock Android Auto ikut pindah.
- **Tema**: Otomatis mengikuti matahari, Ikuti HP, Siang atau Malam.
- **Warna layar**: Kecerahan, Kontras, Merah/Hijau/Biru untuk panel yang pucat atau terlalu dingin.
- **Nama mobil**: misalnya "Ertiga" atau "XL7". Tampil di Beranda, widget, dan sebagai nama head unit
  di Android Auto. Bawaannya "Mobil"; pengguna versi XL7 lama tetap "Suzuki XL7".
- **Aplikasi dan wallpaper**: diatur di pengaturan Android Auto di HP (Display → Customise launcher /
  Wallpaper). Ada tombol pintas ke sana.

## Mode Layar HP

Di Beranda, pilih **Android Auto** atau **Layar HP**.

- **Layar HP** menampilkan layar HP apa adanya di layar mobil, misalnya untuk YouTube.
- Saat tersambung, Android meminta izin berbagi layar; ketuk **Mulai**. Kalau aplikasi sedang di
  belakang, izinnya muncul lewat notifikasi.
- Kendalikan dari HP; sentuhan di layar mobil tidak diteruskan di mode ini. Miringkan HP untuk video
  layar penuh.
- **Pengaman saat berjalan** (Pengaturan → Lanjutan → Layar HP) menyala bawaan: di atas 10 km/jam
  mobil pindah ke Android Auto. Bisa dimatikan kalau layar HP untuk penumpang. Jangan menonton
  sambil menyetir.

### Fermata Auto (YouTube di dalam Android Auto)

Android Auto hanya menjalankan aplikasi layar penuh seperti Fermata Auto kalau diizinkan. Dua cara:

1. **Tanpa root:** nyalakan **Pengaturan → Lanjutan → Android Auto → Identitas head unit developer**.
   Bergantung pada pengaturan server Google, jadi tidak selalu berhasil.
2. **Dengan root (Magisk):** set flag Android Auto untuk aplikasi luar di
   `/data/user/0/com.google.android.gms/databases/phenotype.db` (tabel `FlagOverrides`, paket
   `com.google.android.projection.gearhead`), antara lain `AppValidation__should_bypass_validation`,
   `UnknownSources__allow_full_screen_apps` dan `UnknownSources__enabled` = true. Akses database perlu
   `su --mount-master`. Daftar lengkapnya mengikuti tweak "Patch custom apps" di
   [AndroidAutoX](https://github.com/Xiddoc/AndroidAutoX); di Play Services yang masih memakai format
   lama, aplikasi itu sendiri tidak bisa menulisnya. Cara ini terbukti di XL7.

Kalau keduanya tidak berhasil, pakai mode Layar HP.

## Radio

AA Bridge punya radio internet sendiri yang muncul di peluncur Android Auto. Isinya stasiun Indonesia
dari [Radio Browser](https://www.radio-browser.info): **Populer**, **Kategori** (Pop, Dangdut,
Berita, Religi, Jazz, Rock), **Favorit**, **Terakhir diputar**, dan pencarian. Ketuk ☆ saat
stasiun diputar untuk menyimpannya. Suara lewat Bluetooth mobil dan memakai kuota data HP.

Karena AA Bridge tidak dipasang dari Play Store, Android Auto baru menampilkannya setelah
**⋮ → Developer settings → Unknown sources** dicentang. Panduannya ada di **Pengaturan → Radio di
Android Auto**.

## Saat mobil ditinggalkan

Setelah mesin dimatikan dan mobil tidak tersambung lagi (sekitar 2 menit lewat hotspot, langsung
kalau kabel USB dicabut), muncul dua notifikasi:
- **Mobil diparkir di sini**: lokasi saat mobil terputus. Ketuk untuk membuka peta, atau Bagikan.
- **Hotspot masih menyala**: ketuk untuk membuka pengaturan hotspot dan mematikannya.

Tombol Putuskan tidak memicu keduanya. Keduanya bisa dimatikan di **Pengaturan → Lanjutan → Saat
mobil ditinggalkan**.

## Donasi

Setelah masa coba 15 hari (dihitung sejak pertama tersambung ke mobil), aplikasi meminta dukungan lewat [Saweria](https://saweria.co/umardev).
Tulis **kode HP** yang ditampilkan aplikasi di pesan donasi (minimal Rp 5.000); aplikasi terbuka
sendiri dalam beberapa detik dan berlaku selamanya di HP itu. Sesi di mobil tidak pernah diputus.
Kode HP juga ada di Pengaturan → Tentang. Cara kerjanya ada di
[server/donation-worker](server/donation-worker/README.md).

## Kalau ada masalah

- **"Android Auto perlu diketuk":** server Android Auto mati setiap HP di-restart. Ketuk
  notifikasinya, lalu ⋮ → Start head unit server.
- **Tertahan di "Memulai Android Auto…" / "Android Auto tidak merespons":** di Android Auto, ketuk ⋮
  → Stop head unit server, lalu Start head unit server. Kalau masih gagal, Pengaturan → Aplikasi →
  Android Auto → Paksa berhenti, lalu nyalakan server lagi.
- **Mobil menulis "tidak bisa saat mengemudi":** buka kunci HP dan selesaikan persetujuan Android
  Auto di HP (lihat Persiapan).
- **Layar mobil hitam / mobil tidak ditemukan:** pastikan head unit benar-benar tersambung ke hotspot
  HP dan halaman phone-link terbuka, lalu ketuk Sambungkan lagi.
- **Kirim log:** di beranda ada tombol **Kirim log**. File log berisi nomor seri head unit, jadi
  jangan diunggah ke tempat umum.

## Support

- **Email:** umar.namaku@gmail.com
- **Discord:** umarasik

Sertakan **kode HP** (Pengaturan → Tentang) kalau pertanyaannya soal donasi, dan **Kirim log** dari
Beranda kalau soal koneksi.

## Batasan

- Mode developer Android Auto bukan fitur resmi, jadi update Android Auto bisa merusaknya.
- Saat sesi berjalan, aplikasi membuka port `10920`–`10922` di jaringan hotspot supaya head unit bisa
  menyambung balik. Port hanya dibuka setelah Anda mengetuk Sambungkan.

## Build sendiri

Butuh JDK 17 dan Android SDK.

```bash
./gradlew testDebugUnitTest assembleDebug
```

### Rilis

Push ke `main` menjalankan workflow `Release`. Rilis baru dibuat dengan **menaikkan versi**
(`versionCode` dan `versionName` di `app/build.gradle.kts`); catatan rilis diambil dari
`docs/release-notes-<versi>.md`.

APK rilis hanya ditandatangani dan dipublikasikan kalau secrets ini ada di
*Settings → Secrets and variables → Actions*:

| Secret | Isi |
|---|---|
| `AABRIDGE_KEYSTORE_BASE64` | keystore PKCS12, di-encode base64 |
| `AABRIDGE_KEYSTORE_PASSWORD` | password keystore |
| `AABRIDGE_KEY_ALIAS` | alias kunci |
| `AABRIDGE_KEY_PASSWORD` | password kunci |

Tanpa secrets itu workflow tetap hijau, tapi APK tidak ditandatangani dan tidak ada rilis yang
dibuat. Untuk build rilis lokal, isi `keystore.properties` (gitignored) di root proyek.

## iPhone

`ios/BridgeDrive` berisi prototipe awal untuk iPhone. iPhone tidak bisa menjalankan Android Auto,
jadi prototipe ini menampilkan UI sendiri di layar mobil. Belum dites di mobil.

## Kredit

Berdasarkan [AA Bridge](https://github.com/alimorgaan/AA-Bridge) oleh Ali Morgan dan
[CarAALink](https://github.com/JObersi10/CarAALink) oleh JObersi10. Sertifikat head unit Android
Auto berasal dari aasdk, lihat [PROVENANCE.md](app/src/main/assets/aa/PROVENANCE.md).

## Lisensi

GPL-3.0, lihat [LICENSE](LICENSE).

Android Auto adalah merek dagang Google LLC. Proyek ini tidak berafiliasi dengan Google, Suzuki,
atau pembuat CarbitLink. Nama CarbitLink dipakai hanya untuk menyebut head unit yang didukung.
