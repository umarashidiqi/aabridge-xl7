// Cloudflare Worker between Saweria and AA Bridge XL7. Saweria posts each donation here; a donation
// whose message carries the phone's device code unlocks that phone for good. The app then fetches a
// signed token it can check offline with the public key built into it.
//
// Routes:
//   POST /saweria?secret=WEBHOOK_SECRET   Saweria's webhook
//   GET  /unlock?device=XL7-XXXX-XXXX     the app: token if this phone has donated
//   POST /grant?secret=ADMIN_SECRET&device=XL7-XXXX-XXXX   by hand, for a donor who forgot the code
//   GET  /trial?device=XL7-XXXX-XXXX      the app: when this phone's 15-day trial began, and the server's now
//   POST /trial?device=XL7-XXXX-XXXX      the app, at the first car connection: start it if not started
//   POST /claim  {device, email, amount}  the app: a donor who forgot the code proves the donation by
//                                         the email used on Saweria and the exact amount
//   GET  /orphans?secret=ADMIN_SECRET     donations that unlocked nothing, newest first
//   POST /pay  {device, amount?, again?}  the app: a QRIS charge on BorderPay for this phone (the amount the buyer
//                                         picked, at least QRIS_MIN_AMOUNT, that floor without one), its QR and pay page; `again` for a phone
//                                         that is already unlocked and gives once more
//   GET  /paid?ref=AAB-…                  the app: whether that charge has been paid (a donor's thank-you)
//   POST /borderpay                       BorderPay's webhook (x-borderpay-token), payment.paid unlocks the phone
//                                         its reference_id names, once BorderPay itself confirms it
//
// KV DONATIONS: "device:<code>" -> {id, amount, name, at}; "donation:<id>" -> "<code>" (idempotency);
// "trial:<code>" -> ISO time the trial began, so a reinstall does not start it over;
// "orphan:<emailHash|none>:<id>" -> {name, amount, at, emailHash, short, claimed?} for 30 days;
// "claimtry:<code>" -> claim attempts this hour; "bp:<reference_id>" -> "<code>" (BorderPay idempotency);
// "paytry:<code>" -> QRIS charges made this hour.

import {
  bpReference, codeFromReference, confirmBorderpay, emailHash, findCode, hmacData, hmacHex, judgeBorderpay, judgeDonation, normalizeCode, orphanRecord, parseAmount, payAmount, pickClaim, signUnlock,
  timingSafeEqual, trialStart,
} from "./logic.js";

const ORPHAN_TTL = 30 * 24 * 3600;
const CLAIM_TRIES_PER_HOUR = 5;
const PAY_TRIES_PER_HOUR = 5;
const BORDERPAY_API = "https://borderpay.id/api/v1";

const json = (status, body) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json; charset=utf-8" } });

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    try {
      if (request.method === "POST" && url.pathname === "/saweria") return await webhook(request, env, url);
      if (request.method === "GET" && url.pathname === "/unlock") return await unlock(env, url);
      if (request.method === "POST" && url.pathname === "/grant") return await grant(env, url);
      if (request.method === "POST" && url.pathname === "/claim") return await claim(request, env);
      if (request.method === "GET" && url.pathname === "/orphans") return await orphans(env, url);
      if (request.method === "POST" && url.pathname === "/pay") return await pay(request, env);
      if (request.method === "GET" && url.pathname === "/paid") return await paid(env, url);
      if (request.method === "POST" && url.pathname === "/borderpay") return await borderpayWebhook(request, env);
      if (url.pathname === "/trial" && (request.method === "GET" || request.method === "POST")) {
        return await trial(env, url, request.method === "POST");
      }
      return json(404, { error: "not found" });
    } catch (e) {
      console.log("error", url.pathname, String(e));
      return json(500, { error: "server error" });
    }
  },
};

async function webhook(request, env, url) {
  if (!timingSafeEqual(url.searchParams.get("secret") ?? "", env.WEBHOOK_SECRET ?? "")) {
    return json(403, { error: "bad secret" });
  }
  const body = await request.json();
  // Two locks: the secret in the URL, and Saweria's own signature once the streaming key is set.
  const sent = request.headers.get("Saweria-Callback-Signature");
  if (env.SAWERIA_STREAM_KEY) {
    const expected = await hmacHex(env.SAWERIA_STREAM_KEY, hmacData(body));
    if (!sent || !timingSafeEqual(expected, sent.toLowerCase())) {
      console.log("saweria signature MISMATCH for", body.id, "sent", sent, "fields", JSON.stringify(hmacData({ ...body, donator_email: body.donator_email ? "<email>" : "" })));
      return json(401, { error: "bad signature" });
    }
  } else {
    console.log("saweria signature not checked: SAWERIA_STREAM_KEY not set");
  }

  const verdict = judgeDonation(body, minAmount(env));
  console.log("donation", body.id, body.amount_raw, verdict.ok ? `unlocks ${verdict.code}` : verdict.reason);
  if (!verdict.ok) {
    if (body?.id != null && !(await env.DONATIONS.get(`donation:${body.id}`))) {
      const hash = await emailHash(body.donator_email);
      await env.DONATIONS.put(`orphan:${hash ?? "none"}:${body.id}`, JSON.stringify(orphanRecord(body, minAmount(env), hash)), {
        expirationTtl: ORPHAN_TTL,
      });
    }
    return json(200, { unlocked: false, reason: verdict.reason });
  }

  const seen = await env.DONATIONS.get(`donation:${body.id}`);
  if (!seen) {
    await env.DONATIONS.put(`donation:${body.id}`, verdict.code);
    await env.DONATIONS.put(
      `device:${verdict.code}`,
      JSON.stringify({ id: body.id, amount: verdict.amount, name: body.donator_name ?? "", at: body.created_at ?? new Date().toISOString() }),
    );
  }
  return json(200, { unlocked: true, device: verdict.code });
}

async function unlock(env, url) {
  const code = normalizeCode(url.searchParams.get("device"));
  if (!code) return json(400, { error: "kode HP tidak valid" });
  const record = await env.DONATIONS.get(`device:${code}`);
  if (!record) return json(404, { error: "Donasi untuk kode ini belum diterima. Pastikan kode HP ditulis di pesan donasi." });
  const token = await signUnlock(JSON.parse(env.SIGNING_KEY), code);
  return json(200, { device: code, token });
}

/** The server's clock is the one that counts, so the app also learns "now" from here. */
async function trial(env, url, start) {
  const code = normalizeCode(url.searchParams.get("device"));
  if (!code) return json(400, { error: "kode HP tidak valid" });
  const now = new Date().toISOString();
  const existing = await env.DONATIONS.get(`trial:${code}`);
  if (!start) return json(200, { device: code, start: existing, now });
  const begun = trialStart(existing, now);
  if (begun !== existing) await env.DONATIONS.put(`trial:${code}`, begun);
  return json(200, { device: code, start: begun, now });
}

async function grant(env, url) {
  if (!timingSafeEqual(url.searchParams.get("secret") ?? "", env.ADMIN_SECRET ?? "")) return json(403, { error: "bad secret" });
  const code = findCode(url.searchParams.get("device"));
  if (!code) return json(400, { error: "kode HP tidak valid" });
  await env.DONATIONS.put(`device:${code}`, JSON.stringify({ id: "manual", amount: 0, name: "manual", at: new Date().toISOString() }));
  return json(200, { unlocked: true, device: code });
}

const minAmount = (env) => Number(env.MIN_AMOUNT ?? 5000);

/** A donor who forgot the code: the email used on Saweria and the exact amount unlock this phone once. */
async function claim(request, env) {
  const body = await request.json().catch(() => null);
  const code = normalizeCode(body?.device);
  if (!code) return json(400, { error: "kode HP tidak valid" });
  const hash = await emailHash(body?.email);
  const amount = parseAmount(body?.amount);
  if (!hash || !amount) return json(400, { error: "Isi email dan jumlah donasi." });

  const triesKey = `claimtry:${code}`;
  const tries = Number((await env.DONATIONS.get(triesKey)) ?? 0);
  if (tries >= CLAIM_TRIES_PER_HOUR) return json(429, { error: "Terlalu banyak percobaan. Coba lagi satu jam lagi." });
  await env.DONATIONS.put(triesKey, String(tries + 1), { expirationTtl: 3600 });

  const { keys } = await env.DONATIONS.list({ prefix: `orphan:${hash}:` });
  const records = await Promise.all(keys.map(async (k) => ({ key: k.name, value: JSON.parse((await env.DONATIONS.get(k.name)) ?? "null") })));
  const match = pickClaim(records, amount);
  if (!match) return json(404, { error: "Donasi dengan email dan jumlah itu tidak ditemukan, atau sudah dipakai." });

  const id = match.key.split(":").pop();
  await env.DONATIONS.put(`orphan:${hash}:${id}`, JSON.stringify({ ...match.value, claimed: code }), { expirationTtl: ORPHAN_TTL });
  await env.DONATIONS.put(`donation:${id}`, code);
  await env.DONATIONS.put(`device:${code}`, JSON.stringify({ id, amount, name: match.value.name, at: match.value.at, claimed: true }));
  console.log("claim", id, amount, "unlocks", code);
  return json(200, { unlocked: true, device: code });
}

async function orphans(env, url) {
  if (!timingSafeEqual(url.searchParams.get("secret") ?? "", env.ADMIN_SECRET ?? "")) return json(403, { error: "bad secret" });
  const { keys } = await env.DONATIONS.list({ prefix: "orphan:" });
  const list = await Promise.all(keys.map(async (k) => ({ id: k.name.split(":").pop(), ...JSON.parse((await env.DONATIONS.get(k.name)) ?? "{}") })));
  list.sort((a, b) => String(b.at).localeCompare(String(a.at)));
  return json(200, list.map(({ emailHash: _, ...rest }) => rest));
}

// ---- BorderPay ----

const borderpayMode = (env) => env.BORDERPAY_MODE ?? "test";
/** The QRIS floor: QRIS_MIN_AMOUNT, never below MIN_AMOUNT. */
const qrisMinAmount = (env) => Math.max(minAmount(env), Number(env.QRIS_MIN_AMOUNT ?? 0));

async function borderpay(env, method, path, body) {
  const response = await fetch(`${BORDERPAY_API}${path}`, {
    method,
    headers: { authorization: `Bearer ${env.BORDERPAY_API_KEY}`, "content-type": "application/json" },
    body: body ? JSON.stringify(body) : undefined,
  });
  const json = await response.json().catch(() => null);
  return { status: response.status, json };
}

/** A new QRIS charge for this phone at the amount the buyer picked; the device code rides in its reference_id. */
async function pay(request, env) {
  if (!env.BORDERPAY_API_KEY) return json(503, { error: "Pembayaran QRIS belum aktif." });
  const body = await request.json().catch(() => null);
  const code = normalizeCode(body?.device);
  if (!code) return json(400, { error: "kode HP tidak valid" });
  if (body?.again !== true && (await env.DONATIONS.get(`device:${code}`))) {
    return json(409, { error: "HP ini sudah terbuka.", unlocked: true });
  }

  const picked = payAmount(body?.amount, qrisMinAmount(env));
  if (picked.error) return json(400, { error: picked.error });

  const triesKey = `paytry:${code}`;
  const tries = Number((await env.DONATIONS.get(triesKey)) ?? 0);
  if (tries >= PAY_TRIES_PER_HOUR) return json(429, { error: "Terlalu banyak QR dibuat. Coba lagi satu jam lagi." });
  await env.DONATIONS.put(triesKey, String(tries + 1), { expirationTtl: 3600 });

  const reference = bpReference(code);
  const { status, json: payment } = await borderpay(env, "POST", "/payments", {
    amount: picked.amount,
    method: "qris",
    reference_id: reference,
    ...(env.BORDERPAY_RETURN_URL ? { return_url: env.BORDERPAY_RETURN_URL } : {}),
  });
  if (status !== 200 && status !== 201) {
    console.log("borderpay create failed", reference, status, JSON.stringify(payment));
    return json(502, { error: payment?.error?.message ?? `BorderPay ${status}` });
  }
  console.log("borderpay charge", reference, payment.customer_pays ?? payment.amount);
  return json(200, {
    reference,
    qr: payment.qr_string,
    payUrl: payment.pay_url,
    amount: payment.customer_pays ?? payment.amount,
    expiresAt: payment.expires_at,
  });
}

/**
 * BorderPay's webhook. It is not signed, only carries the project's token, so a paid event unlocks
 * nothing until BorderPay's own GET /payments/{ref} says paid in the expected mode.
 */
async function borderpayWebhook(request, env) {
  if (!timingSafeEqual(request.headers.get("x-borderpay-token") ?? "", env.BORDERPAY_WEBHOOK_TOKEN ?? "")) {
    return json(401, { error: "bad token" });
  }
  const body = await request.json().catch(() => null);
  const verdict = judgeBorderpay(body, borderpayMode(env), minAmount(env));
  console.log("borderpay", body?.event, verdict.ref, verdict.ok ? `pays for ${verdict.code}` : verdict.reason);
  if (!verdict.ok) return json(200, { unlocked: false, reason: verdict.reason });

  if (await env.DONATIONS.get(`bp:${verdict.ref}`)) return json(200, { unlocked: true, device: verdict.code });
  const { status, json: payment } = await borderpay(env, "GET", `/payments/${encodeURIComponent(verdict.ref)}`);
  const refusal = status === 200 ? confirmBorderpay(payment, borderpayMode(env), minAmount(env)) : `lookup ${status}`;
  if (refusal) {
    console.log("borderpay NOT confirmed", verdict.ref, refusal);
    // Not a 2xx, so the delivery shows as failed in BorderPay's log and can be sent again.
    return json(409, { unlocked: false, reason: refusal });
  }
  await env.DONATIONS.put(`bp:${verdict.ref}`, verdict.code);
  // A donor giving again keeps the record of what unlocked the phone first.
  if (await env.DONATIONS.get(`device:${verdict.code}`)) {
    console.log("borderpay again from", verdict.code, verdict.amount);
    return json(200, { unlocked: true, device: verdict.code, again: true });
  }
  await env.DONATIONS.put(
    `device:${verdict.code}`,
    JSON.stringify({ id: `bp:${verdict.ref}`, amount: verdict.amount, name: "BorderPay", at: new Date().toISOString(), via: "borderpay" }),
  );
  console.log("borderpay unlocks", verdict.code);
  return json(200, { unlocked: true, device: verdict.code });
}

/** Whether a charge made by /pay has been paid and confirmed: the webhook's own mark, no call to BorderPay. */
async function paid(env, url) {
  const ref = url.searchParams.get("ref") ?? "";
  if (!codeFromReference(ref)) return json(400, { error: "referensi tidak valid" });
  return json(200, { reference: ref, paid: Boolean(await env.DONATIONS.get(`bp:${ref}`)) });
}
