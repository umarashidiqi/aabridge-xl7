# Beranda v8 — spesifikasi implementasi

Untuk Claude Code, repo `umarashidiqi/aabridge-xl7` (dibaca pada versi 1.20.2, commit `9eb6f68`).
Acuan visual: canvas "Redesign Panel Kanan Headunit XL7", artboard **Beranda HP · v8 dari referensi**.

Tujuan: mengganti tampilan tab Beranda (`ui/HomeScreen.kt`) ke desain v8 **tanpa mengubah logika koneksi**.
Semua state, aksi, dan data yang sudah ada tetap dipakai; yang berubah hanya susunan dan gaya.

---

## 0. Aturan kerja

- Jangan ubah `AppState.kt` (`homeState()`), `UsbLinkForegroundService`, `startHotspot()`, `stopLink()`,
  `Donation.mustDonate`, `BackgroundGuard`, atau logika festive (`Occasions`).
- Semua teks lewat `strings.xml` (`values/` = Bahasa Indonesia, `values-en/` = Inggris). Jangan hardcode.
- Pakai token yang ada di `ui/theme/Theme.kt` (`Dash.*`, `Jakarta`, `Dash.Space`, `Dash.Motion`).
  Token baru ditambahkan di `Dash` (lihat §2), jangan warna lepas di composable.
- Hormati `rememberReducedMotion()` untuk semua animasi baru.
- Mode landscape (`LocalConfiguration.orientation`) tetap dua kolom seperti sekarang; spesifikasi di bawah untuk portrait,
  dengan catatan landscape di §9.
- Kerjakan bertahap sesuai urutan §10, jalankan `./gradlew testDebugUnitTest` setiap tahap.

---

## 1. Struktur layar (portrait, ±412 × 860 dp)

```
┌──────────────────────────────────────┐
│ [Tile 56]  AA Bridge        [☀ 32°C ]│  Header
│            Suzuki XL7 • v1.20.2 Cerah│
│ Selamat siang                        │  Salam (2 baris)
│ Satu langkah lagi sebelum berangkat  │
│ ╭──────────── Hero card ───────────╮ │
│ │  (lanskap gunung + jalan, pudar) │ │
│ │            ◯ cincin 128          │ │
│ │       ● Langkah 2 dari 3         │ │  chip status
│ │      Nyalakan hotspot HP         │ │  judul
│ │   teks penjelasan (maks 2 baris) │ │
│ │ [🔗 │  Sambungkan ke mobil   › ] │ │  CTA 60
│ │   Atau colok kabel data USB      │ │  keterangan
│ ╰──────────────────────────────────╯ │
│ ▦ Mode tampilan di mobil             │
│ [Android Auto][ Layar HP ][Tanpa AA✓]│  kartu 100
│ (▶) Kualitas video   [Auto|Lancar|Jernih]│
│ ╭──── nav mengambang ────╮           │
│ │ Beranda  Status  Pengaturan │      │
│ ╰────────────────────────╯           │
└──────────────────────────────────────┘
```

Padding horizontal halaman 18 dp. Jarak antarbagian 14 dp (header→salam→hero), 18 dp (hero→mode), 12 dp (mode→kualitas).

---

## 2. Token desain (tambahkan ke `object Dash`)

| Token | Nilai | Pakai untuk |
|---|---|---|
| `HomeBgTop` | `#0A1A17` | gradasi latar atas |
| `HomeBgBottom` | `#060D0C` | gradasi latar bawah |
| `Aurora` | `#1F7A5C` (alpha 0.55 → 0) | cahaya sudut kanan atas |
| `Emerald` | `#34D399` | cincin, garis kartu aktif, badge centang |
| `EmeraldLight` | `#86EFAC` | ujung gradasi CTA |
| `OnEmerald` | `#052417` | teks/ikon di atas hijau |
| `HomeMuted` | `#93A39D` | teks sekunder |
| `HomeBody` | `#A9B8B2` | teks penjelasan hero |
| `CardFill` | putih 4–6 % | isi kartu |
| `CardBorder` | putih 8–10 % | garis tepi kartu |
| `Sun` | `#FACC15` | ikon cuaca cerah |

Catatan: `Dash.Accent` mengikuti `AccentPalette`. Kalau pengguna memilih aksen lain di Kustomisasi,
**`Emerald` diganti `Dash.Accent`** dan `EmeraldLight` diganti `Dash.AccentAlt`. Hijau status ("Siap", "Live")
tetap `StatusGreen` seperti sekarang.

Radius: hero 30, kartu mode 20, baris kualitas 22, CTA 30 (pill), tile logo 18, nav 35.
Tipografi: `Jakarta` (sudah ada). Skala di §3–§8 dalam sp.

---

## 3. Latar belakang

- `Modifier.dashGlow(...)` diganti latar baru:
  gradasi vertikal `HomeBgTop` → `HomeBgBottom`, lalu radial `Aurora` dari pojok kanan atas (radius ±90 % lebar).
- `festiveGlow(festive)` dan `skyGlow(sky)` **tetap dipasang di atasnya** (urutan sama seperti sekarang).
- `FestiveDecoration` dan `SkyAmbience` tetap. `SkyAmbience` (matahari/bulan di pojok) **dimatikan di Beranda v8**,
  karena posisinya ditempati pill cuaca. Tambahkan parameter `showSky: Boolean = true` lalu kirim `false` dari Beranda.

---

## 4. Header — `HomeHeader()`

Baris: `AppTile` · kolom nama · `WeatherPill`.

| Elemen | Spesifikasi |
|---|---|
| `AppTile` | 56 dp (sekarang 48), radius 18, gradasi `Accent`→`Teal`, bayangan 24 dp warna aksen 35 %, ikon `ic_car` 28 dp `OnEmerald` |
| Nama | "**AA** Bridge": `AnnotatedString`, "AA" warna `Dash.Accent`, sisanya `Dash.Text`; 24 sp, ExtraBold, letterSpacing −0.5 |
| Baris 2 | `"${carName} • v${VERSION_NAME}"`, 12.5 sp, `HomeMuted`, 1 baris ellipsize |
| `SupporterBadge` | tetap, di samping nama (kalau tidak muat, sembunyikan di layar < 360 dp) |
| Status | **dipindah** dari header ke chip di hero (§5). Header tidak lagi menampilkan "● Siap" |
| `WeatherPill` | baru, lihat bawah |

`WeatherPill` (composable baru di `HomeParts.kt`):
- Data: `PanelInfo.freshWeather(System.currentTimeMillis())`. Kalau `null`, **jangan tampilkan** pill (jangan isi placeholder).
- Tinggi 50 dp, radius 25, `CardFill` + `CardBorder`, padding 10/14.
- Ikon cuaca 26 dp: gambar vektor per `Weather.Sky` (jangan emoji). Minimal: CLEAR = matahari `Sun`, CLOUDY/FOG = awan,
  DRIZZLE/RAIN/HEAVY_RAIN = awan+hujan, THUNDER = awan+petir. Tambahkan drawable `ic_sky_*`.
- Teks: suhu `"%d°C"` 14 sp Bold; kondisi 11.5 sp `HomeMuted` dari string baru `sky_clear`, `sky_cloudy`, dst.
- `contentDescription`: "Cuaca: 32°C, cerah".

---

## 5. Salam — `GreetingCard()` (ui/Festive.kt)

Kartu salam berbingkai diganti teks dua baris tanpa kotak:
- Baris 1: salam waktu (`sky.greeting`) 16 sp SemiBold `Dash.Text`.
- Baris 2: `DailyGreeting.message(now)` kalau ada; kalau `null`, pakai string baru
  `greet_ready_hint` = "Satu langkah lagi sebelum berangkat" (hanya saat `HomeState.READY`), selain itu kosongkan baris.
  13 sp `HomeMuted`, **maks 2 baris** (wrap, bukan marquee).
- Hari raya: tetap pakai `FestiveGreeting` (judul emas) + tribute di baris 2; tombol tutup tetap.
  `FestiveCard` di bawah cincin **dihapus dari Beranda**, isinya pindah ke baris 2 ini.
- Hapus emoji `sky.emoji` dari baris ini (ikon cuaca sudah di pill).

---

## 6. Hero card — ganti `HomeStatus()` + bagian atas `HomeControls()`

Satu `Box` radius 30, `CardFill` gradasi (6 % → 2.5 %), border `CardBorder`, inner highlight 1 dp putih 10 % di atas.

### 6.1 Ilustrasi latar
Drawable vektor baru `bg_home_road.xml` (gunung 2 lapis `#1B2A27`, `#15221F`, jalan melengkung putih 20 %
dengan garis putus 35 %), tinggi ±200 dp, ditutup gradasi ke `#0D1715` di bawah supaya teks terbaca.
Boleh diganti foto nanti; gradasi penutup wajib dipertahankan.

### 6.2 Cincin
Pakai `HeroRing` yang ada, dengan:
- `size = 128.dp` (maks), tetap memakai `BoxWithConstraints` agar mengecil di layar pendek (min 96 dp).
- Ikon tengah putih (`Dash.Text`), bukan warna aksen.
- `progress`, `spinning`, `pulse`, `done` **tetap dari logika sekarang**.

### 6.3 Isi per state

| `HomeState` | Chip (teks · warna) | Judul | Penjelasan | CTA |
|---|---|---|---|---|
| `NEEDS_TAP` | `home_step_of(1, …)` · Orange | `home_needs_tap_title` | `home_needs_tap_body` | "Buka Android Auto" (`open_aa`), gaya Alert |
| `READY` | `home_step_of(2, …)` · netral | `home_ready_title_v8` = "Nyalakan hotspot HP" | `home_ready_body_v8` (lihat §11) | `home_connect_car` |
| `NOT_FOUND` | "Belum ditemukan" · Orange | `home_not_found_title` / `home_ports_busy_title` | body yang sama seperti sekarang | `home_connect_car` (coba lagi) |
| `WAITING_HOTSPOT` | `home_step_of(3, …)` · Teal | `home_hotspot_waiting_title` | subtitle `HotspotStatus` yang sama seperti sekarang | `home_disconnect` (GlassButton, Orange) |
| `CONNECTED` | `ring_connected` · `StatusGreen` | `ring_connected` | `home_connected_on` / `home_phone_on` | `home_disconnect` (GlassButton) |

Chip: tinggi 28, radius 14, titik 8 dp + teks 13 sp Bold. Latar netral = putih 7 %, warna teks `#D3DED9`;
saat terhubung latar hijau 16 %, teks `StatusGreen`.
**Teks chip pakai format tanpa bagian setelah "·"**: tambah string `home_step_n` = "Langkah %1$d dari 3".

Judul 26 sp ExtraBold, letterSpacing −0.6, rata tengah. Penjelasan 14.5 sp `HomeBody`, rata tengah, lebar maks 310 dp.

### 6.4 CTA utama (`PillCtaButton`, baru di HomeParts)
- Tinggi 60, pill, isi penuh lebar kartu.
- Susunan: ikon kiri 22 dp, garis pemisah 1×26 dp (warna teks 25 %), label rata tengah 17 sp ExtraBold, chevron kanan 20 dp.
- Ikon kiri: `ic_link` untuk "Sambungkan ke mobil" (**belum ada**, buat drawable baru: dua mata rantai, pasangan dari `ic_link_off`), `ic_open_in_new` untuk "Buka Android Auto", `ic_link_off` untuk "Putuskan".
  **Jangan pakai ikon USB di tombol ini**: tombol ini menunggu mobil lewat hotspot.
- Gaya Live: gradasi horizontal `Emerald`→`EmeraldLight`, teks `OnEmerald`, bayangan 28 dp aksen 35 %,
  highlight dalam 1 dp putih 45 %.
- Gaya Disconnect: latar putih 8 %, teks `Dash.Text`, tanpa bayangan.
- Aksi: sama persis dengan `when (state)` di `HomeControls` sekarang (termasuk gerbang `Donation.mustDonate`).

### 6.5 Baris di bawah CTA
- Saat `READY` / `NOT_FOUND`: teks 13 sp `HomeMuted` rata tengah: `home_usb_hint_v8` = "Atau colok kabel data USB, langsung tersambung".
  Bukan tombol (USB tidak butuh aksi).
- Tombol **Pengaturan hotspot** (`openHotspotSettings`) tetap ada: jadikan tombol teks kecil di baris yang sama
  ("Pengaturan hotspot ›"), 44 dp tinggi sentuh. Tampil saat `READY`, `NOT_FOUND`, `WAITING_HOTSPOT`.
- **Kirim log** dipindah ke tab Status (bagian bawah) atau menu Pengaturan; hapus dari Beranda.
- Peringatan latar belakang (`rememberBackgroundFix()`): tetap `InfoNote` amber, diletakkan **di atas hero card**
  (di bawah salam), karena memengaruhi keberhasilan koneksi.
- Saat `CONNECTED`: `NowPlayingPill` (belokan / lagu) tetap, diletakkan di bawah CTA di dalam hero.

### 6.6 `StepTrack`
Dihapus dari Beranda v8: progres sudah ditunjukkan cincin + chip "Langkah n dari 3".
Jangan hapus composable-nya (mungkin dipakai di tempat lain), cukup tidak dipanggil.

---

## 7. Mode tampilan di mobil

Judul bagian: ikon grid 18 dp warna aksen + "Mode tampilan di mobil" (`home_mode_title`) 16 sp Bold.
Tanpa teks bantuan di kanan.

Grid kartu sama lebar, gap 8, tinggi 100 dp, radius 20 (`ModeCard`, baru):
- Isi: tile ikon 40 dp (radius 12), label 14 sp Bold, sub-label 11.5 sp `HomeMuted`, semua 1 baris.
- Tidak dipilih: `CardFill` 3.5 %, border `CardBorder`, tile putih 6 %, ikon `#DCE5E1`.
- Dipilih: border 1.5 dp `Emerald`, latar gradasi aksen 14 % → 4 %, glow 22 dp aksen 25 %, tile `Emerald`
  dengan ikon `OnEmerald`, badge centang 20 dp di pojok kanan atas **di dalam** kartu (top/end 8 dp).
- `semantics { role = Role.RadioButton; selected = … }`.

| Kartu | Label | Sub-label | Ikon | Mode |
|---|---|---|---|---|
| 1 | `mode_aa` | `mode_aa_sub` = "Navigasi & hiburan" | `ic_car` (bukan logo Android) | `CarMode.AA` |
| 2 | `mode_phone` | `mode_phone_sub` = "Cermin semua aplikasi" | `ic_phone_android` | `CarMode.PHONE` |
| 3 | `mode_apps` = "Tanpa AA" | `mode_apps_sub` = "Aplikasi web ringan" | grid 2×2 | lihat catatan |

**Catatan kartu 3:** di repo publik `AppSettings.CarMode` baru berisi `AA, PHONE`. Kalau di branch lokal sudah ada
mode ketiga (layar Apps/web di headunit), sambungkan kartu ini ke mode tersebut. Kalau belum ada,
**tampilkan dua kartu saja** (grid 2 kolom) dan jangan menambah enum baru di tugas ini.

Perpindahan mode: pakai `setCarMode(context, mode)` yang ada. Kartu tetap bisa ditekan saat terhubung, sama seperti `SegmentedPicker` sekarang.

---

## 8. Kualitas video

Baris: radius 22, `CardFill` 4 %, border, padding 10/8/10/14.
- Kiri: lingkaran 38 dp border 1.5 dp `#C7D3CE` dengan ikon play 14 dp.
- Tengah: "Kualitas video" 14.5 sp Bold, di bawahnya keterangan 12 sp `HomeMuted`, 1 baris:
  Lancar = "Gerakan halus, HP lebih dingin", Jernih = "Gambar paling tajam".
- Kanan: segmented 3 opsi **langsung terlihat** (bukan dropdown), lebar 168 dp, tinggi tombol 36, latar hitam 30 %,
  opsi aktif putih 12 % teks putih.
- Tampil hanya saat `idle` (READY / NOT_FOUND), sama seperti sekarang.

**Opsi Auto:** `AppSettings.Quality` sekarang hanya `SMOOTH, CLEAR`. Pilih salah satu:
- (a) Tampilkan **dua opsi** (Lancar | Jernih) dengan segmented 2 kolom. **Default untuk tugas ini.**
- (b) Kalau Umar menyetujui, tambah `Quality.AUTO` di tugas terpisah: saat menyambung, pilih SMOOTH bila suhu HP
  (`PhoneHealth`) ≥ 40 °C atau baterai tidak sedang diisi, selain itu CLEAR. Keterangan: "Menyesuaikan suhu HP".

---

## 9. Navigasi bawah — `MainTabs` (portrait)

- Bar menempel penuh diganti **kapsul mengambang**: margin 12 dp kiri/kanan, 14 dp bawah (di atas inset navigasi),
  tinggi 70, radius 35, latar `#121E1B` 85 %, border putih 8 %.
- Item: ikon 22 dp + label 13 sp Bold. Aktif: warna aksen + garis bawah 44×3 dp radius 2 di dasar item.
  Tidak aktif: `HomeMuted`.
- Lencana jatuh tempo pada tab Status tetap (logika `ServiceBook.urgent`).
- Konten tab perlu `padding(bottom = 70 + 14 dp)` agar tidak tertutup kapsul.
- Landscape: rail kiri yang sekarang tetap; hanya warna aktif mengikuti aksen dan diberi garis kiri 3 dp.

**Landscape Beranda:** kolom kiri = header + salam + hero card; kolom kanan (scroll) = mode + kualitas.

---

## 10. Urutan pengerjaan

1. Token `Dash` baru + `bg_home_road.xml` + ikon cuaca (`ic_sky_*`) + string baru (§11). Build.
2. `WeatherPill`, `PillCtaButton`, `ModeCard`, `QualityRow` di `HomeParts.kt`, masing-masing dengan `@Preview`.
3. `HomeHeader` + `GreetingCard` (salam 2 baris).
4. Hero card: gabungkan `HomeStatus` + aksi utama `HomeControls` jadi `HomeHero(state, tone, connection, …)`.
   Pindahkan pemetaan teks per state ke fungsi murni `homeCopy(state, hotspotStatus, phoneMode, portsBusy): HomeCopy`
   (resource id saja) supaya bisa dites.
5. Bagian mode + kualitas.
6. Navigasi mengambang di `MainTabs` + padding konten.
7. Landscape.
8. Pembersihan: hapus pemanggilan `StepTrack`, `FestiveCard`, `SendLogsLink`/ikon kirim log dari Beranda
   (pindahkan Kirim log ke tab Status).

---

## 11. String baru

`values/strings.xml` (Bahasa Indonesia). Tambahkan padanan di `values-en/strings.xml`.

```xml
<string name="home_step_n">Langkah %1$d dari 3</string>
<string name="home_ready_title_v8">Nyalakan hotspot HP</string>
<string name="home_ready_body_v8">Suzuki XL7 akan menyambung ke Wi‑Fi HP Anda. Setelah hotspot menyala, tekan tombol di bawah.</string>
<string name="home_usb_hint_v8">Atau colok kabel data USB, langsung tersambung</string>
<string name="greet_ready_hint">Satu langkah lagi sebelum berangkat</string>
<string name="home_mode_title">Mode tampilan di mobil</string>
<string name="mode_aa_sub">Navigasi &amp; hiburan</string>
<string name="mode_phone_sub">Cermin semua aplikasi</string>
<string name="mode_apps">Tanpa AA</string>
<string name="mode_apps_sub">Aplikasi web ringan</string>
<string name="quality_title">Kualitas video</string>
<string name="quality_smooth_hint">Gerakan halus, HP lebih dingin</string>
<string name="quality_clear_hint">Gambar paling tajam</string>
<string name="sky_clear">Cerah</string>
<string name="sky_cloudy">Berawan</string>
<string name="sky_fog">Berkabut</string>
<string name="sky_drizzle">Gerimis</string>
<string name="sky_rain">Hujan</string>
<string name="sky_heavy_rain">Hujan lebat</string>
<string name="sky_thunder">Badai petir</string>
<string name="weather_cd">Cuaca: %1$d°C, %2$s</string>
```

Teks "Suzuki XL7" di `home_ready_body_v8` sebaiknya memakai `AppSettings.carName(context)` lewat placeholder
`%1$s` bila nama mobil bisa diubah pengguna.

---

## 12. Aksesibilitas & kualitas

- Semua target sentuh ≥ 48 dp (CTA 60, kartu mode 100, tombol kualitas 36 tinggi tapi area sentuh diperluas ke 48).
- Kontras teks ≥ 4.5:1 di atas latar gelap (cek `HomeMuted` di atas `CardFill`).
- `contentDescription` untuk ikon tanpa teks; ikon dekoratif `null`.
- Animasi cincin, glow, dan perubahan pilihan dimatikan saat `rememberReducedMotion()`.
- Font sistem besar (1.3×): cincin mengecil dulu (sudah lewat `BoxWithConstraints`), lalu halaman boleh scroll.
  Jangan memotong judul atau CTA.

---

## 13. Kriteria selesai

- [ ] Kelima `HomeState` menampilkan chip, judul, penjelasan, dan CTA sesuai tabel §6.3; tidak ada state dengan chip "Terhubung" sebelum mobil benar-benar tersambung.
- [ ] Tombol utama memanggil fungsi yang sama seperti sebelumnya (`startHotspot`, `AndroidAutoServer.openSettings`, `stopLink`), termasuk gerbang donasi.
- [ ] Pill cuaca tampil hanya bila `freshWeather` ada; tanpa data tidak ada ruang kosong.
- [ ] Salam hari raya tetap muncul (judul emas + tribute + tombol tutup), dan hiasan `FestiveBand` tidak menabrak header.
- [ ] Kartu mode hanya menampilkan mode yang benar-benar ada di `CarMode`.
- [ ] Portrait 412×860 dp: semua isi + nav terlihat tanpa scroll saat tidak ada `InfoNote`; dengan `InfoNote` boleh scroll.
- [ ] Landscape tetap dua kolom dan berfungsi.
- [ ] Unit test baru untuk `homeCopy()` mencakup kelima state dan semua `HotspotStatus`.
- [ ] `./gradlew testDebugUnitTest` dan `./gradlew assembleDebug` lulus.
