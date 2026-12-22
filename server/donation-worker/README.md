# Worker donasi AA Bridge XL7

Penghubung antara Saweria dan aplikasi. Saweria mengirim setiap donasi ke Worker ini. Donasi yang
pesannya berisi **kode HP** (mis. `XL7-4F2A-91C3`) membuka kunci HP itu selamanya. Aplikasi lalu
mengambil token bertanda tangan dan memeriksanya sendiri dengan kunci publik yang ada di APK.

Jalan di Cloudflare Workers + KV (gratis).

## Rute

| Rute | Untuk |
|---|---|
| `POST /saweria?secret=WEBHOOK_SECRET` | Webhook Saweria |
| `GET /unlock?device=XL7-XXXX-XXXX` | Aplikasi: token kalau HP ini sudah donasi |
| `POST /grant?secret=ADMIN_SECRET&device=XL7-XXXX-XXXX` | Buka kunci manual (donatur lupa menulis kode) |
| `POST /claim` body `{device, email, amount}` | Aplikasi: donatur yang lupa menulis kode membuka kunci sendiri dengan email Saweria dan jumlah persis |
| `GET /orphans?secret=ADMIN_SECRET` | Daftar donasi yang tidak membuka HP mana pun (30 hari terakhir) |
| `POST /pay` body `{device, amount, again?}` | Aplikasi: tagihan QRIS BorderPay untuk HP ini sebesar nominal pilihan pembeli (min. `QRIS_MIN_AMOUNT` Rp 10.000, maks. Rp 10 juta) |
| `GET /paid?ref=AAB-…` | Aplikasi: apakah tagihan itu sudah dibayar (ucapan terima kasih untuk donatur yang mendukung lagi) |
| `POST /borderpay` | Webhook BorderPay (`payment.paid` membuka HP yang kodenya ada di `reference_id`) |

Donasi tanpa kode HP (atau di bawah `MIN_AMOUNT`) disimpan 30 hari sebagai `orphan:<hash email>:<id>`.
Email tidak disimpan, hanya SHA-256-nya. Satu donasi hanya bisa diklaim sekali, donasi di bawah minimum
tidak bisa diklaim, dan setiap kode HP maksimal 5 kali mencoba klaim per jam.

## Pasang (sekali)

```bash
cd server/donation-worker
npx wrangler login
npx wrangler kv namespace create DONATIONS        # salin id-nya ke wrangler.toml
openssl rand -hex 24 | npx wrangler secret put WEBHOOK_SECRET
openssl rand -hex 24 | npx wrangler secret put ADMIN_SECRET
npx wrangler secret put SAWERIA_STREAM_KEY         # tempel stream key dari dasbor Saweria
npx wrangler secret put SIGNING_KEY < ~/.aabridge-xl7-release/donation-signing.jwk
npx wrangler deploy                                # mencetak URL https://aabridge-xl7-donation.<akun>.workers.dev
```

Simpan `WEBHOOK_SECRET` dan `ADMIN_SECRET` (mis. di `~/.aabridge-xl7-release/`); Cloudflare tidak
menampilkannya lagi.

Lalu:

1. **Saweria** → dasbor → Integrasi/Webhook → nyalakan, URL:
   `https://aabridge-xl7-donation.<akun>.workers.dev/saweria?secret=<WEBHOOK_SECRET>`
2. **Aplikasi**: set URL Worker sebagai `donationApi` di `app/build.gradle.kts` (atau `-PdonationApi=…`)
   lalu rilis. Selama `donationApi` kosong, gerbang donasi mati.

## Kunci tanda tangan

`node tools/donation-keys.mjs` membuat pasangan kunci sekali, menyimpan kunci privat di
`~/.aabridge-xl7-release/donation-signing.jwk` dan mencetak kunci publik untuk `donationPubkey`.
Kunci privat hilang = semua token baru tidak cocok dengan APK lama; simpan cadangannya.

## Sehari-hari

- Log langsung: `npx wrangler tail` (setiap donasi: id, jumlah, kode yang dibuka atau alasannya).
- Donasi tanpa kode: `curl -s "https://…/orphans?secret=<ADMIN_SECRET>"`.
- Buka manual: `curl -X POST "https://…/grant?secret=<ADMIN_SECRET>&device=XL7-XXXX-XXXX"`.
- Ubah minimal donasi: `MIN_AMOUNT` di `wrangler.toml`, lalu `npx wrangler deploy`.
- Tes logika: `node --test`.

Keamanan webhook: dua lapis, `secret` di URL dan tanda tangan `Saweria-Callback-Signature`
(HMAC-SHA256 dengan streaming key atas `version+id+amount_raw+donator_name+donator_email`, sesuai
https://saweria.co/docs/webhook). Begitu `SAWERIA_STREAM_KEY` diset, donasi tanpa tanda tangan yang
cocok ditolak (401) dan dicatat di `npx wrangler tail`. Kalau ada donasi sah yang tertolak, buka
manual dengan `/grant`.

## BorderPay (QRIS)

Jalur kedua di samping Saweria. Aplikasi meminta `POST /pay` → Worker membuat tagihan QRIS di BorderPay
sebesar nominal yang dipilih pembeli (Rp 10.000 / 25.000 / 50.000 / 100.000 atau isi sendiri, minimal
`QRIS_MIN_AMOUNT` Rp 10.000, maksimal Rp 10 juta; Saweria tetap memakai `MIN_AMOUNT`) dengan `reference_id` = `AAB-<kode HP>-<waktu>` → pembeli membayar QR → BorderPay
mengirim `payment.paid` ke `/borderpay` → Worker membuka `device:<kode>` → aplikasi yang sedang memeriksa
`/unlock` terbuka sendiri. Pembeli tidak perlu mengetik kode apa pun.

Webhook BorderPay **tidak ditandatangani**, hanya membawa token tetap (`x-borderpay-token`). Karena itu
Worker selalu menanyakan ulang `GET /payments/{ref}` ke BorderPay dan hanya membuka HP kalau statusnya
`paid` dengan mode yang sama dengan `BORDERPAY_MODE`. Event mode `test` tidak pernah membuka HP saat
`BORDERPAY_MODE = "live"` (siapa pun bisa mensimulasikan pembayaran test).

### Pasang (mode test)

1. Dasbor BorderPay → project → buat key test (`bp_test_…`). Key hanya tampil sekali.
2. Webhook → **Endpoint Test**: `https://aabridge-xl7-donation.<akun>.workers.dev/borderpay` → Simpan,
   lalu salin token verifikasinya (`bpt_…`). Menyimpan ulang endpoint membuat token baru.
3. ```bash
   npx wrangler secret put BORDERPAY_API_KEY        # bp_test_…
   npx wrangler secret put BORDERPAY_WEBHOOK_TOKEN  # bpt_… endpoint test
   npx wrangler deploy                              # BORDERPAY_MODE = "test" di wrangler.toml
   ```
4. Tes:
   ```bash
   curl -s -X POST https://…/pay -H 'content-type: application/json' -d '{"device":"XL7-0000-0001"}'
   curl -s -X POST https://borderpay.id/api/v1/payments/<reference>/simulate -H "Authorization: Bearer bp_test_…"
   curl -s "https://…/unlock?device=XL7-0000-0001"   # token
   ```
   `npx wrangler tail` mencatat `borderpay unlocks XL7-0000-0001`; "Log pengiriman" di dasbor menunjukkan 200.

### Pindah ke live (setelah KYC disetujui)

1. Buat key live (`bp_live_…`) dan isi **Endpoint Live** dengan URL yang sama; salin token live-nya.
2. `npx wrangler secret put BORDERPAY_API_KEY` dan `BORDERPAY_WEBHOOK_TOKEN` dengan nilai live.
3. `BORDERPAY_MODE = "live"` di `wrangler.toml`, `npx wrangler deploy`.
4. Bayar sekali sungguhan dari HP sendiri.

Whitelist IP payout tidak perlu: Worker tidak memakai `/v1/disbursements`. Tarik dana lewat dasbor.
Pembayaran yang tidak membuka HP (mis. tertolak konfirmasi) bisa dibuka manual dengan `/grant`, dan
webhook bisa dikirim ulang dari dasbor BorderPay.
