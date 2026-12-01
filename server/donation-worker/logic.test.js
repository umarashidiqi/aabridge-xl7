import assert from "node:assert/strict";
import { test } from "node:test";
import { findCode, hmacData, hmacHex, judgeDonation, normalizeCode, signUnlock, trialStart, unlockMessage } from "./logic.js";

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
