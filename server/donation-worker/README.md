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
