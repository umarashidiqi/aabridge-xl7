# Izin dan foreground service: justifikasi untuk Play Console

Play Console meminta alasan dan **video demo** (unggah ke YouTube sebagai unlisted) untuk setiap tipe
foreground service. Rekam di mobil: sambungkan, tunjukkan layar mobil, lalu tunjukkan notifikasi
AA Bridge di HP.

| Tipe / izin | Alasan (untuk formulir) | Video |
|---|---|---|
| `connectedDevice` | Menjaga sambungan ke head unit mobil (CarbitLink) lewat hotspot Wi-Fi atau kabel USB selama berkendara, termasuk saat layar HP mati. | Sambungkan ke mobil, kunci HP, tunjukkan Android Auto tetap tampil di mobil. |
| `microphone` | Head unit tidak punya mikrofon untuk Android Auto; aplikasi meneruskan mikrofon HP ke Android Auto agar Google Assistant dan telepon berfungsi saat HP terkunci. | Ucapkan "Ok Google" dari tombol mikrofon di layar mobil saat HP terkunci. |
| `mediaProjection` | Mode Layar HP: menampilkan layar HP di layar mobil saat parkir, hanya setelah pengguna menyetujui dialog Android. | Pilih Layar HP di Beranda, ketuk Mulai, tunjukkan layar HP di mobil. |
| `location` | Pengaman mode Layar HP: membaca kecepatan GPS dan mengembalikan mobil ke Android Auto saat berjalan di atas 10 km/jam. (Juga lokasi parkir bila fitur itu dirilis.) | Tunjukkan pengaturan "Batasi layar HP saat berjalan". |
| `mediaPlayback` (bila Radio dirilis) | Memutar radio internet di Android Auto saat layar HP mati. | Putar stasiun dari launcher Android Auto. |
| `ACCESS_FINE_LOCATION` | Sama dengan `location` di atas; hanya saat aplikasi atau sambungan mobil aktif, **tanpa** lokasi latar belakang. | — |
| `RECORD_AUDIO` | Sama dengan `microphone`. | — |
| `BLUETOOTH_CONNECT` | Meminta head unit memakai audio Bluetooth HP dan meneruskan tombol media setir. | — |

Tidak dipakai di versi Play: `REQUEST_INSTALL_PACKAGES` (hanya versi GitHub, untuk update sendiri).
