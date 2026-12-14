# SidePanel v2 — spesifikasi font, ukuran & skala responsif

Untuk: `app/src/main/kotlin/dev/caraalink/video/SidePanel.kt` (+ `Glass.kt`).
Acuan visual: canvas "Redesign Panel Kanan Headunit XL7" (artboard Main, panel info v2).

## 0. Fakta layar (dari kode, jangan diubah)

- Layar mobil CarbitLink: **1920×720 px**, `CarDisplay.dpiFor()` → **213 dpi** (density ≈ 1,33).
  Jadi layar = **1440×540 dp**. Tinggi panel selalu ±540 dp (dikurangi padding).
- Lebar panel = `(1 − splitRatio) × 1440dp − 16dp` (divider).
  `splitRatio` 0,4–0,8 (default 0,6) → **lebar panel ±272–848 dp, default ±560 dp**.
- Lebar panel berubah **live** saat divider di-drag (`SplitLayout` → `onMeasure` panel dipanggil tiap gerak).

Konversi dari canvas desain: angka di canvas adalah px fisik pada tinggi 720 px →
**dp = px desain × 0,75**. Semua angka di bawah sudah dalam dp/sp.

## 1. Font

- Keluarga: **Plus Jakarta Sans** (sudah ada: `res/font/plus_jakarta_sans.ttf`, variable,
  dimuat lewat `Glass.font(context, weight)`). Pakai weight variabel apa adanya:
  400, 600, 700, 800. Tambahkan dukungan weight 600 dan 800 di `label()`
  (sekarang hanya 400/700).
- Semua angka (jam, kecepatan, durasi, jarak, waktu lagu, suhu, jam sholat):
  `fontFeatureSettings = "tnum"` supaya lebar digit tetap dan angka tidak goyang tiap detik.
- **Hapus semua glow/shadow pada teks** (`setShadowLayer`, blur, dsb). Glow hanya boleh di:
  tombol play, cincin kecepatan, ikon belok. Teks harus tajam.
- `includeFontPadding = false` di semua label (sudah begitu, pertahankan).

## 2. Tabel ukuran (skala 1,0 = panel acuan 330×540 dp)

`base` = ukuran pada skala 1,0. `min` = batas bawah autosize (`fitOneLine`).
Warna mengacu konstanta `Glass` (lihat §5).

### Header (tinggi 76 dp, 2 baris, jarak antarbaris 8 dp)

| Elemen | sp base | min | weight | warna | catatan |
|---|---|---|---|---|---|
| Jam (`TextClock`) | **36** | 26 | 600 | TEXT | letterSpacing −0,03; 1 baris |
| Ikon cuaca | 28 dp | – | – | #E6E2F2 | stroke ikon |
| Suhu "25°" | **24** | 18 | 700 | TEXT | sejajar kanan dengan jam |
| Kondisi "Berawan" | 11 | – | 600 | #C9C4DC | di bawah suhu |
| Tanggal | 11 | – | 600 | MUTED | baris 2 kiri; di-hide pada squeeze step 1 |
| Kapsul sholat: nama+jam | 11 | – | 700 | AMBER | pill tinggi 24 dp, padding-x 10 dp, radius 12 |
| Kapsul sholat: sisa "· 7j 22m" | 10 | – | 600 | #C9A98A | format `Xj Ym`, bukan "in 442 min" |

### Kartu statistik (1 kartu, 3 kolom, tinggi 72 dp, radius 15 dp)

| Elemen | sp base | min | weight | warna | catatan |
|---|---|---|---|---|---|
| Cincin kecepatan | 56 dp | – | – | gradasi aksen | stroke 5 dp, track putih 9% |
| Angka kecepatan | **20** | 14 | 800 | TEXT | di tengah cincin |
| "KM/H" | 10 | – | 700 | ACCENT_TEXT | letterSpacing 0,08 |
| Label "DURASI"/"JARAK" | 10 | – | 700 | FAINT | uppercase, letterSpacing 0,12 |
| Nilai durasi/jarak | **20** | 14 | 800 | TEXT | angka saja |
| Satuan "mnt"/"km" | 10 | – | 600 | MUTED | baseline-aligned di kanan angka |
| Divider antarkolom | 1×36 dp | – | – | putih 10% | |

Durasi: tampilkan `m` menit (< 60 mnt) atau `h:mm` (≥ 60 mnt). **Jangan detik** (`0:00:53` terlalu ramai).

### Kartu navigasi (hanya saat memandu, tinggi 48 dp, radius 15 dp)

| Elemen | sp base | weight | warna |
|---|---|---|---|
| Tile ikon belok | 34 dp, radius 10 | – | gradasi aksen, ikon 18 dp ON_ACCENT |
| Jarak "300 m" | **15** | 800 | TEXT |
| Nama jalan | 11 | 600 | #D8D4E8, 1 baris, ellipsize END |
| Jam tiba "20:41" | 12 | 800 | TEXT, rata kanan |
| "tiba · 3,2 km" | 10 | 600 | MUTED |

### Kartu musik (mengisi sisa tinggi, `weight = 1`, radius 15 dp, padding 12 dp)

| Elemen | ukuran base | weight | warna |
|---|---|---|---|
| Sampul album | 54 dp, radius 11 | – | – |
| Judul lagu | **13 sp** | 800 | TEXT, 1 baris, ellipsize END |
| Artis | 11 sp | 600 | MUTED |
| Progress bar | tinggi 3 dp | – | gradasi aksen, track putih 10% |
| Waktu "0:23"/"4:39" | 10 sp | 700 | MUTED, di bawah bar, kiri & kanan |
| Prev / Next | 36 dp, ikon 14 dp | – | putih 6% + hairline putih 10% |
| Play/Pause | 42 dp, ikon 16 dp | – | gradasi aksen + glow |
| Jarak antartombol | 24 dp | – | – |

### Dock aplikasi (5 slot, tinggi 52 dp, gap 6 dp, radius 12 dp)

| Elemen | ukuran base | weight | warna |
|---|---|---|---|
| Ikon aplikasi | 22 dp | – | ikon asli dari `PackageManager.getApplicationIcon(pkg)` |
| Nama aplikasi | 10 sp | 600 | #C9C4DC, 1 baris; dari `getApplicationLabel()` |

### Spasi umum

Padding panel 14 dp kiri/kanan, 12 dp atas/bawah. Gap antarbagian 10 dp. Kartu: putih 5% +
hairline putih 9%.

## 3. Skala responsif saat divider digeser

Tujuan: ukuran font & elemen ikut lebar panel secara mulus, tanpa melompat dan tanpa overflow.

### 3a. Faktor skala

```kotlin
// dipanggil di onMeasure sebelum loop squeeze
val wDp = MeasureSpec.getSize(widthMeasureSpec) / density
val hDp = MeasureSpec.getSize(heightMeasureSpec) / density
val twoCol = wDp >= 600f
val colW = if (twoCol) (wDp - 28f - 12f) / 2f else wDp      // 28 = padding, 12 = gap antarkolom
val ref = if (twoCol) 300f else 330f
val heightCap = if (twoCol) 1.35f else (hDp / 540f) * 1.15f  // satu kolom dibatasi tinggi
val raw = (colW / ref).coerceIn(0.85f, minOf(1.35f, heightCap))
val scale = (raw * 20f).roundToInt() / 20f                   // dibulatkan ke 0,05
```

Contoh hasil (tinggi 540 dp):

| Lebar panel | Layout | Skala | Jam | Kecepatan | Judul lagu |
|---|---|---|---|---|---|
| 272 dp (paling sempit) | 1 kolom | 0,85 | 31 sp | 17 sp | 11 sp |
| 330 dp | 1 kolom | 1,00 | 36 sp | 20 sp | 13 sp |
| 380–599 dp | 1 kolom | 1,15 | 41 sp | 23 sp | 15 sp |
| 600 dp | 2 kolom | 0,95 | 34 sp | 19 sp | 12 sp |
| 848 dp (paling lebar) | 2 kolom | 1,35 | 49 sp | 27 sp | 18 sp |

### 3b. Dua kolom saat panel ≥ 600 dp

- Kolom kiri: header, kartu statistik, kartu navigasi.
- Kolom kanan: kartu musik (mengisi), dock.
- Kembali ke satu kolom saat < 580 dp (hysteresis 20 dp supaya tidak bolak-balik saat jari
  berhenti di sekitar 600).

### 3c. Cara menerapkan di View (bukan Compose)

1. Buat registry ukuran dasar:
   ```kotlin
   private data class Scaled(val view: TextView, val baseSp: Float, val minSp: Int?)
   private val scaledTexts = ArrayList<Scaled>()
   private fun label(baseSp: Float, color: Int, weight: Int, minSp: Int? = null) =
       TextView(context).apply { /* seperti sekarang */ }.also { scaledTexts += Scaled(it, baseSp, minSp) }
   ```
   Lakukan hal yang sama untuk dimensi (tinggi kartu, ukuran sampul, tombol, cincin, ikon):
   simpan `baseDp`, hitung `dp(baseDp * scale)`.
2. Di `onMeasure`: hitung `scale`. Kalau `scale` atau `twoCol` berubah dari nilai terakhir,
   terapkan ke semua `scaledTexts` dan dimensi, **lalu** jalankan loop `squeezeTo()` yang sudah ada.
   Kalau tidak berubah, jangan sentuh apa pun (hindari relayout tiap frame drag).
3. Teks dengan `min` memakai autosize:
   `setAutoSizeTextTypeUniformWithConfiguration(minSp, (baseSp * scale).roundToInt(), 1, SP)`.
   Teks lain cukup `textSize = baseSp * scale`.
4. Squeeze tetap jadi pengaman terakhir, urutannya: tanggal hilang → label dock hilang →
   sampul 54→44 dp dan kartu statistik 72→64 dp → dock hilang.
5. Saat jari diangkat (`onRatioChanged`), tidak perlu kerja tambahan: skala sudah benar dari
   drag terakhir.

## 4. Kriteria selesai

- [ ] Di semua lebar 272–848 dp, tidak ada yang terpotong dan tidak perlu scroll (dock selalu terlihat).
- [ ] Saat divider digeser pelan, ukuran teks berubah halus per langkah 0,05, tanpa kedip.
- [ ] Angka jam, kecepatan, durasi, waktu lagu tidak bergeser lebar saat digitnya berubah (`tnum`).
- [ ] Tidak ada teks ber-glow/shadow.
- [ ] Teks terkecil (base 10 sp) tetap ≥ 8,5 sp pada skala 0,85; tidak ada teks base di bawah 10 sp.
- [ ] Unit test untuk fungsi skala (mis. di `SplitLayoutTest`/test baru): 272→0,85; 330→1,0;
      500→1,15; 600→2 kolom; 848→1,35.

## 5. Warna tema violet (konstanta `Glass`)

| Nama | Nilai |
|---|---|
| Latar panel | gradasi vertikal #2B1D4E → #17122B (45%) → #0B0A13 |
| TEXT | #F7F5FC |
| MUTED | #A9A3C2 |
| FAINT | #A9A3C2 (label uppercase) |
| ACCENT_1 → ACCENT_2 | #A78BFA → #F0ABFC (gradasi 135°) |
| ACCENT_TEXT | #C4B5FD |
| ON_ACCENT | #2A0F45 (ikon di atas gradasi) |
| AMBER (sholat) | #FDBA74, latar oranye 12%, garis oranye 40% |
| Kartu | putih 5%, hairline putih 9% |
| Glow tombol play | 0 0 18dp rgba(192,132,252,0.45) |

Tema emerald (opsional): ACCENT #2DD4BF → #22C55E, ACCENT_TEXT #5EEAD4, ON_ACCENT #052E22.
