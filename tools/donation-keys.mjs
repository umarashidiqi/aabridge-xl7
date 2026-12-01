// Makes the key pair that signs donation unlocks, once. The private key goes to the Worker
// (wrangler secret put SIGNING_KEY) and stays outside the repo; the public key is built into the app.
//
//   node tools/donation-keys.mjs [~/.aabridge-xl7-release/donation-signing.jwk]

import { existsSync, readFileSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

const path = process.argv[2] ?? join(homedir(), ".aabridge-xl7-release", "donation-signing.jwk");
let jwk;
if (existsSync(path)) {
  jwk = JSON.parse(readFileSync(path, "utf8"));
  console.error(`Using the existing key in ${path}`);
} else {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  jwk = await crypto.subtle.exportKey("jwk", pair.privateKey);
  writeFileSync(path, JSON.stringify(jwk), { mode: 0o600 });
  console.error(`New private key written to ${path} -- keep it, it cannot be recovered`);
}
const { d, key_ops, ext, ...pub } = jwk;
const publicKey = await crypto.subtle.importKey("jwk", { ...pub, key_ops: ["verify"] }, { name: "ECDSA", namedCurve: "P-256" }, true, ["verify"]);
const spki = Buffer.from(await crypto.subtle.exportKey("spki", publicKey)).toString("base64");
console.log(spki);
