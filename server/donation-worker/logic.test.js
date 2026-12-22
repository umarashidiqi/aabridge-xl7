import assert from "node:assert/strict";
import { test } from "node:test";
import {
  bpReference, codeFromReference, confirmBorderpay, emailHash, findCode, judgeBorderpay, hmacData, hmacHex, judgeDonation, normalizeCode, normalizeEmail, orphanRecord, parseAmount, payAmount, pickClaim, signUnlock,
  trialStart, unlockMessage,
} from "./logic.js";

test("device codes are read however the donor typed them", () => {
  assert.equal(normalizeCode("XL7-4F2A-91C3"), "XL7-4F2A-91C3");
  assert.equal(normalizeCode("xl7 4f2a91c3"), "XL7-4F2A-91C3");
  assert.equal(findCode("Semangat bang! kode: xl7-4f2a-91c3 makasih"), "XL7-4F2A-91C3");
  assert.equal(findCode("donasi tanpa kode"), null);
});

test("Saweria's documented body, which has no type field, is a donation", () => {
  const body = {
    version: "2022.01", created_at: "2026-12-01T10:00:00+00:00", id: "d1", amount_raw: 15000, cut: 750,
    donator_name: "Budi", donator_email: "budi@example.com", donator_is_user: false, message: "XL7-C360-1990 mantap",
  };
  assert.deepEqual(judgeDonation(body, 10000), { ok: true, code: "XL7-C360-1990", amount: 15000 });
});

test("a donation needs the code and the minimum amount", () => {
  assert.equal(judgeDonation({ type: "donation", amount_raw: 10000, message: "XL7-4F2A-91C3" }, 10000).ok, true);
  assert.equal(judgeDonation({ type: "donation", amount_raw: 5000, message: "XL7-4F2A-91C3" }, 10000).ok, false);
  assert.equal(judgeDonation({ type: "donation", amount_raw: 50000, message: "hai" }, 10000).ok, false);
});

test("the HMAC covers the fields Saweria's docs list, in their order", async () => {
  const body = { version: "2021.07", id: "abc", amount_raw: 69420, donator_name: "Someguy", donator_email: null };
  assert.equal(hmacData(body), "2021.07abc69420Someguy");
  assert.match(await hmacHex("secret", hmacData(body)), /^[0-9a-f]{64}$/);
});

test("a trial keeps its earliest start", () => {
  assert.equal(trialStart(null, "2026-12-01T00:00:00.000Z"), "2026-12-01T00:00:00.000Z");
  assert.equal(trialStart("2026-11-20T00:00:00.000Z", "2026-12-01T00:00:00.000Z"), "2026-11-20T00:00:00.000Z");
  assert.equal(trialStart("rubbish", "2026-12-01T00:00:00.000Z"), "2026-12-01T00:00:00.000Z");
});

test("the unlock token verifies with the public key", async () => {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  const jwk = await crypto.subtle.exportKey("jwk", pair.privateKey);
  const token = await signUnlock(jwk, "XL7-4F2A-91C3");
  const sig = Uint8Array.from(atob(token), (c) => c.charCodeAt(0));
  assert.equal(sig.length, 64);
  const ok = await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, pair.publicKey, sig, new TextEncoder().encode(unlockMessage("XL7-4F2A-91C3")));
  assert.equal(ok, true);
});

test("emails read the same however they were typed, and only their hash is kept", async () => {
  assert.equal(normalizeEmail("  Budi@Example.COM "), "budi@example.com");
  assert.equal(normalizeEmail("bukan email"), null);
  assert.equal(normalizeEmail(null), null);
  assert.equal(await emailHash("Budi@Example.com"), await emailHash("budi@example.com "));
  assert.match(await emailHash("budi@example.com"), /^[0-9a-f]{64}$/);
  assert.equal(await emailHash(""), null);
});

test("amounts read the way a donor types them", () => {
  assert.equal(parseAmount("Rp 25.000"), 25000);
  assert.equal(parseAmount(25000), 25000);
  assert.equal(parseAmount("abc"), null);
  assert.equal(parseAmount("0"), null);
});

test("a donation below the minimum is kept but cannot be claimed", () => {
  const short = orphanRecord({ donator_name: "Budi", amount_raw: 2000, created_at: "2026-12-01T00:00:00Z" }, 5000, "h");
  assert.deepEqual(short, { name: "Budi", amount: 2000, at: "2026-12-01T00:00:00Z", emailHash: "h", short: true });
  assert.equal(orphanRecord({ amount_raw: 5000 }, 5000, "h").short, false);
});

test("a claim needs the exact amount and an unclaimed, full donation", () => {
  const records = [
    { key: "orphan:h:a", value: { amount: 20000, short: false, claimed: "XL7-0000-0000" } },
    { key: "orphan:h:b", value: { amount: 2000, short: true } },
    { key: "orphan:h:c", value: { amount: 20000, short: false } },
    { key: "orphan:h:d", value: null },
  ];
  assert.equal(pickClaim(records, 20000).key, "orphan:h:c");
  assert.equal(pickClaim(records, 2000), null);
  assert.equal(pickClaim(records, 25000), null);
  assert.equal(pickClaim([], 20000), null);
});

test("a BorderPay reference carries the device code and nothing else reads as one", () => {
  const ref = bpReference("XL7-4F2A-91C3", 1766400000000);
  assert.match(ref, /^AAB-XL7-4F2A-91C3-[0-9A-Z]+$/);
  assert.ok(ref.length <= 64);
  assert.equal(codeFromReference(ref), "XL7-4F2A-91C3");
  assert.equal(codeFromReference("INV-1001"), null);
  assert.equal(codeFromReference("AAB-XL7-ZZZZ-91C3-1"), null);
});

test("only a paid charge in the expected mode unlocks", () => {
  const ref = bpReference("XL7-4F2A-91C3", 1766400000000);
  const paid = (mode, extra = {}) => ({
    event: "payment.paid", mode,
    data: { slug: "silvanix", mode, reference_id: ref, order_id: ref, status: "paid", amount: 5000, fee: 335, merchant_receives: 4665, method: "qris", ...extra },
  });
  assert.deepEqual(judgeBorderpay(paid("live"), "live", 5000), { ok: true, ref, code: "XL7-4F2A-91C3", amount: 5000 });
  // A test charge anyone can simulate never unlocks in production.
  assert.equal(judgeBorderpay(paid("test"), "live", 5000).ok, false);
  assert.equal(judgeBorderpay(paid("test"), "test", 5000).ok, true);
  assert.equal(judgeBorderpay({ ...paid("live"), event: "payment.expired", data: { ...paid("live").data, status: "expired" } }, "live", 5000).ok, false);
  assert.equal(judgeBorderpay(paid("live", { amount: 4000 }), "live", 5000).ok, false);
  assert.equal(judgeBorderpay(paid("live", { reference_id: "INV-1", order_id: "INV-1" }), "live", 5000).ok, false);
  assert.equal(judgeBorderpay({}, "live", 5000).ok, false);
});

test("BorderPay's own answer must agree before a phone unlocks", () => {
  assert.equal(confirmBorderpay({ status: "paid", mode: "live", order_amount: 5000, amount: 5000 }, "live", 5000), null);
  assert.notEqual(confirmBorderpay({ status: "pending", mode: "live", order_amount: 5000 }, "live", 5000), null);
  assert.notEqual(confirmBorderpay({ status: "paid", mode: "test", order_amount: 5000 }, "live", 5000), null);
  assert.notEqual(confirmBorderpay({ status: "paid", mode: "live", order_amount: 1000 }, "live", 5000), null);
});

test("the buyer picks the QRIS amount, within MIN_AMOUNT and the QRIS ceiling", () => {
  assert.deepEqual(payAmount(undefined, 5000), { amount: 5000 });
  assert.deepEqual(payAmount(25000, 5000), { amount: 25000 });
  assert.deepEqual(payAmount("Rp 100.000", 5000), { amount: 100000 });
  assert.ok(payAmount(4000, 5000).error.includes("5.000"));
  assert.ok(payAmount("abc", 5000).error);
  assert.ok(payAmount(10_000_001, 5000).error);
});
