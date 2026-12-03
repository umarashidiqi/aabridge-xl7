# Jawaban formulir Data Safety (Play Console)

Isi berdasarkan versi `play`. Perbarui jika fitur Radio atau lokasi parkir ikut dirilis (lihat catatan
di bawah).

**Apakah aplikasi mengumpulkan atau membagikan data pengguna?** Ya.
**Semua data dienkripsi saat dikirim?** Ya (HTTPS ke server masa coba).
**Pengguna bisa meminta penghapusan data?** Ya, lewat email (lihat kebijakan privasi).

| Jenis data (kategori Play) | Dikumpulkan | Dibagikan | Wajib/opsional | Tujuan |
|---|---|---|---|---|
| Device or other IDs | Ya (kode perangkat hash) | Tidak | Wajib | App functionality (masa coba), Fraud prevention |
| Purchase history | Ya (oleh Google Play Billing) | Tidak | Opsional | App functionality |
| Location: approximate/precise | **Tidak dikumpulkan** (diproses di HP saja, "processed ephemerally") | Tidak | — | — |
| Audio (voice) | **Tidak dikumpulkan** (diteruskan ke Android Auto di HP yang sama) | Tidak | — | — |
| Crash logs / diagnostics | Tidak otomatis. Hanya dikirim pengguna sendiri lewat Bagikan | Tidak | Opsional | — |

Catatan Play: data yang hanya diproses di perangkat dan tidak dikirim keluar tidak perlu dilaporkan
sebagai "dikumpulkan".

**Kalau Radio dirilis:** nama stasiun yang dicari dikirim ke Radio Browser (api.radio-browser.info).
Laporkan sebagai "App activity → Other actions", tidak dibagikan, opsional.
**Kalau lokasi parkir dirilis:** lokasi tetap di HP. Tombol Bagikan dipicu pengguna sendiri, jadi
tidak perlu dilaporkan.
