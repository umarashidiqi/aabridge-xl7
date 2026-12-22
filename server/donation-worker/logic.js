// Pure parts of the donation Worker, shared with its tests (node --test). Web Crypto only, so the
// same code runs on Cloudflare Workers and on Node.

/** XL7-4F2A-91C3 and anything a donor might type for it ("xl7 4f2a91c3") read as XL74F2A91C3. */
export function normalizeCode(raw) {
  if (!raw) return null;
  const m = String(raw).toUpperCase().match(/XL7[\s\-_.]*([0-9A-F]{4})[\s\-_.]*([0-9A-F]{4})/);
  return m ? `XL7-${m[1]}-${m[2]}` : null;
}

/** The first device code in a donation message, or null. */
export function findCode(message) {
  return normalizeCode(message);
}

/** What the token signs; the app checks exactly this string. */
export function unlockMessage(code) {
  return `aabridge-xl7:unlock:v1:${code}`;
}

/**
 * Saweria signs version+id+amount_raw+donator_name+donator_email, joined with nothing between,
 * with HMAC-SHA256 keyed by the streaming key, sent hex in Saweria-Callback-Signature
 * (https://saweria.co/docs/webhook).
 */
export function hmacData(p) {
  return ["version", "id", "amount_raw", "donator_name", "donator_email"].map((k) => p[k] ?? "").join("");
}

export async function hmacHex(key, data) {
  const k = await crypto.subtle.importKey("raw", new TextEncoder().encode(key), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", k, new TextEncoder().encode(data)));
  return [...sig].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export function timingSafeEqual(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

/** Whether a webhook body is a donation that unlocks a phone; the reason when it is not. */
export function judgeDonation(body, minAmount) {
  // Saweria's documented body has no `type`; anything else that ever arrives with one is not a donation.
  if (!body || (body.type !== undefined && body.type !== "donation")) return { ok: false, reason: "not a donation" };
  const code = findCode(body.message);
  if (!code) return { ok: false, reason: "no device code in the message" };
  const amount = Number(body.amount_raw);
  if (!(amount >= minAmount)) return { ok: false, reason: `amount ${amount} below ${minAmount}`, code };
  return { ok: true, code, amount };
}

/**
 * When this phone's trial began: the earlier of what the server already holds and now. The first
 * connection sets it; nothing later, a reinstall included, moves it forward.
 */
export function trialStart(existingIso, nowIso) {
  if (!existingIso || Number.isNaN(Date.parse(existingIso))) return nowIso;
  return Date.parse(existingIso) <= Date.parse(nowIso) ? existingIso : nowIso;
}

/** ECDSA P-256 over [unlockMessage], base64 of the raw r||s (the app turns it into DER). */
export async function signUnlock(privateJwk, code) {
  const key = await crypto.subtle.importKey("jwk", privateJwk, { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(unlockMessage(code)));
  return btoa(String.fromCharCode(...new Uint8Array(sig)));
}

/** An email as Saweria's form might hold it, trimmed and lower case; null when it is not one. */
export function normalizeEmail(raw) {
  const e = String(raw ?? "").trim().toLowerCase();
  return /^[^\s@]+@[^\s@]+$/.test(e) ? e : null;
}

/** SHA-256 hex of the normalized email, so KV never holds the address itself; null without one. */
export async function emailHash(raw) {
  const e = normalizeEmail(raw);
  if (!e) return null;
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(e)));
  return [...digest].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** "Rp 25.000", "25000" and 25000 all read as 25000; null when there is no whole amount. */
export function parseAmount(raw) {
  const digits = String(raw ?? "").replace(/[^0-9]/g, "");
  const n = digits ? Number(digits) : NaN;
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

/** What a donation that unlocked nothing keeps, for its donor to claim later. */
export function orphanRecord(body, minAmount, hash) {
  const amount = Number(body.amount_raw);
  return {
    name: body.donator_name ?? "",
    amount,
    at: body.created_at ?? new Date().toISOString(),
    emailHash: hash,
    short: !(amount >= minAmount),
  };
}

/** The first claimable record ({key, value}) for this amount: not claimed, not short. */
export function pickClaim(records, amount) {
  return records.find((r) => r.value && !r.value.claimed && !r.value.short && r.value.amount === amount) ?? null;
}

// ---- BorderPay (https://borderpay.id/docs) ----

/**
 * The BorderPay reference_id of a QRIS charge for this phone: the device code, so the webhook knows whom
 * it unlocks without anything typed, and the time in base 36, so each new QR is a new charge. Letters,
 * digits and "-" only, well under BorderPay's 64.
 */
export function bpReference(code, nowMs = Date.now()) {
  return `AAB-${code}-${nowMs.toString(36).toUpperCase()}`;
}

/** The device code a reference_id from [bpReference] carries; null for any other. */
export function codeFromReference(ref) {
  const m = String(ref ?? "").match(/^AAB-(XL7-[0-9A-F]{4}-[0-9A-F]{4})-[0-9A-Z]+$/);
  return m ? normalizeCode(m[1]) : null;
}

/**
 * Whether a BorderPay webhook body is a paid charge that unlocks a phone; the reason when it is not.
 * [expectedMode] is "live" in production: anyone can create a test charge and mark it paid.
 */
export function judgeBorderpay(body, expectedMode, minAmount) {
  const data = body?.data;
  if (!data) return { ok: false, reason: "no data" };
  const ref = data.reference_id ?? data.order_id;
  const mode = data.mode ?? body.mode;
  if (mode !== expectedMode) return { ok: false, reason: `mode ${mode}, expected ${expectedMode}`, ref };
  if (body.event !== "payment.paid" || data.status !== "paid") return { ok: false, reason: `${body.event} ${data.status}`, ref };
  const code = codeFromReference(ref);
  if (!code) return { ok: false, reason: `no device code in ${ref}`, ref };
  const amount = Number(data.amount);
  if (!(amount >= minAmount)) return { ok: false, reason: `amount ${amount} below ${minAmount}`, ref, code };
  return { ok: true, ref, code, amount };
}

/** The same check on BorderPay's own GET /payments/{ref} answer, so a forged webhook cannot unlock. */
export function confirmBorderpay(payment, expectedMode, minAmount) {
  if (payment?.status !== "paid") return `status ${payment?.status}`;
  if (payment.mode !== undefined && payment.mode !== expectedMode) return `mode ${payment.mode}`;
  // order_amount is what we asked for; amount is what the buyer paid with any fee.
  const amount = Number(payment.order_amount ?? payment.amount);
  if (!(amount >= minAmount)) return `amount ${amount} below ${minAmount}`;
  return null;
}

/** BorderPay's QRIS ceiling, in rupiah. */
export const QRIS_MAX = 10_000_000;

/**
 * The amount of a QRIS charge the buyer picked: a preset or typed by hand, at least [min] (MIN_AMOUNT) and
 * at most QRIS_MAX. No amount at all means [min], as apps from before the choice ask.
 */
export function payAmount(raw, min, max = QRIS_MAX) {
  if (raw === undefined || raw === null || raw === "") return { amount: min };
  const amount = parseAmount(raw);
  const rp = (n) => `Rp ${n.toLocaleString("id-ID")}`;
  if (!amount || amount < min) return { error: `Minimal ${rp(min)}.` };
  if (amount > max) return { error: `Maksimal ${rp(max)} untuk QRIS.` };
  return { amount };
}
