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
//
// KV DONATIONS: "device:<code>" -> {id, amount, name, at}; "donation:<id>" -> "<code>" (idempotency);
// "trial:<code>" -> ISO time the trial began, so a reinstall does not start it over.

import { findCode, hmacData, hmacHex, judgeDonation, normalizeCode, signUnlock, timingSafeEqual, trialStart } from "./logic.js";

const json = (status, body) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json; charset=utf-8" } });

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    try {
      if (request.method === "POST" && url.pathname === "/saweria") return await webhook(request, env, url);
      if (request.method === "GET" && url.pathname === "/unlock") return await unlock(env, url);
      if (request.method === "POST" && url.pathname === "/grant") return await grant(env, url);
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
      console.log("saweria signature MISMATCH for", body.id, "sent", sent, "fields", JSON.stringify(hmacData(body)));
      return json(401, { error: "bad signature" });
    }
  } else {
    console.log("saweria signature not checked: SAWERIA_STREAM_KEY not set");
  }

  const verdict = judgeDonation(body, Number(env.MIN_AMOUNT ?? 5000));
  console.log("donation", body.id, body.amount_raw, verdict.ok ? `unlocks ${verdict.code}` : verdict.reason);
  if (!verdict.ok) return json(200, { unlocked: false, reason: verdict.reason });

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
