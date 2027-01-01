import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { createPublicKey, generateKeyPairSync, verify } from "node:crypto";
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import { manifest } from "./sign-update.mjs";

const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "prime256v1" });
const repo = "sqlpxc/airhand";
const asset = () => Buffer.from("abc");

test("the publisher signs Motide installers and preserves every legacy fixture entry", () => {
  const current = JSON.parse(readFileSync(new URL("test-update-motide.json", import.meta.url)));
  const legacy = JSON.parse(readFileSync(new URL("test-update.json", import.meta.url)));
  for (const fixture of [current, legacy]) {
    const key = createPublicKey({ key: Buffer.from(fixture.key, "base64"), format: "der", type: "spki" });
    assert.ok(verify("sha256", Buffer.from(fixture.payload), key, Buffer.from(fixture.signature, "base64")));
  }
  assert.equal(manifest(repo, "1.2.3", privateKey, asset).payload, current.payload);
  const signed = JSON.parse(current.payload);
  for (const name of Object.keys(signed.assets)) {
    if (name.startsWith("Motide_")) delete signed.assets[name];
  }
  assert.equal(JSON.stringify(signed), legacy.payload);
});

test("release metadata and every installer are covered by the signature", () => {
  const { payload, signature } = manifest(repo, "1.2.3-rc.4", privateKey, asset);
  const signed = JSON.parse(payload);
  assert.equal(signed.prerelease, true);
  assert.equal(signed.assets["Airhand_1.2.3-rc.4_android.apk"].size, 3);
  assert.deepEqual(signed.assets["Motide_1.2.3-rc.4_android.apk"], signed.assets["Airhand_1.2.3-rc.4_android.apk"]);
  assert.throws(() => manifest(repo, "1.2.3", privateKey, name =>
    name.startsWith("Airhand_") ? Buffer.from("xyz") : asset()), /alias mismatch/);
  const valid = (value) => verify("sha256", Buffer.from(value), publicKey, Buffer.from(signature, "base64"));
  assert.ok(valid(payload));
  assert.ok(!valid(payload.replace("true", "false")));
  assert.ok(!valid(payload.replace("ba78", "ffff")));
  assert.throws(() => manifest(repo, "1.2.3", privateKey, () => Buffer.alloc(0)));
});

test("release CLI: unsigned builds, mismatched keys and signing with a new key", (t) => {
  const tmp = mkdtempSync(join(tmpdir(), "airhand-sign-"));
  t.after(() => rmSync(tmp, { recursive: true, force: true }));
  const script = fileURLToPath(new URL("sign-update.mjs", import.meta.url));
  const env = { ...process.env, AIRHAND_UPDATE_REPO: repo, VERSION: "1.2.3",
    AIRHAND_UPDATE_PUBLIC_KEY: "", AIRHAND_UPDATE_PRIVATE_KEY: "" };
  const run = (...args) => execFileSync(process.execPath, [script, ...args], { env, stdio: "pipe", encoding: "utf8" });
  const output = join(tmp, "Airhand-update.json");
  run("sign", tmp);
  assert.ok(!existsSync(output));
  const pem = join(tmp, "private.pem");
  env.AIRHAND_UPDATE_PUBLIC_KEY = run("keygen", pem).trim();
  assert.throws(() => run("keygen", pem)); // Never silently replace the previous key.
  run("check");
  for (const name of Object.keys(JSON.parse(manifest(repo, env.VERSION, privateKey, asset).payload).assets)) {
    writeFileSync(join(tmp, name), asset());
  }
  assert.throws(() => run("sign", tmp));
  env.AIRHAND_UPDATE_PRIVATE_KEY = privateKey.export({ type: "pkcs8", format: "pem" });
  assert.throws(() => run("sign", tmp));
  env.AIRHAND_UPDATE_PRIVATE_KEY = readFileSync(pem, "utf8");
  run("sign", tmp);
  const { payload, signature } = JSON.parse(readFileSync(output));
  const key = createPublicKey({ key: Buffer.from(env.AIRHAND_UPDATE_PUBLIC_KEY, "base64"), format: "der", type: "spki" });
  assert.ok(verify("sha256", Buffer.from(payload), key, Buffer.from(signature, "base64")));
});

test("core signs four client installers under both names and requires every input", () => {
  const names = ["windows-x64-setup.exe", "linux-x64.deb", "linux-arm64.deb", "android.apk"]
    .flatMap(n => [`Motide_1.2.3_${n}`, `Airhand_1.2.3_${n}`]);
  const read = (n) => { assert.ok(names.includes(n), n); return asset(); };
  const {payload, signature} = manifest(repo, "1.2.3", privateKey, read, "core");
  assert.deepEqual(Object.keys(JSON.parse(payload).assets).sort(), [...names].sort());
  assert.ok(verify("sha256", Buffer.from(payload), publicKey, Buffer.from(signature, "base64")));
  assert.throws(() => manifest(repo, "1.2.3", privateKey, read, "full"));
  assert.throws(() => manifest(repo, "1.2.3", privateKey, n => n.endsWith("android.apk") ? Buffer.alloc(0) : read(n), "core"));
  assert.throws(() => manifest(repo, "1.2.3", privateKey, read, "unknown"));
});
