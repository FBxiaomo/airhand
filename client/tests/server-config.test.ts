import assert from "node:assert/strict";
import { test } from "node:test";
import { normalizeFingerprint, parseLanSetup, validServer } from "../src/lib/server-config.ts";

test("服务器地址：和 Rust 的 config::check_server 相同的规则", () => {
  // 与 client/src-tauri/src/config.rs 的 server_address_rules 相同
  for (const ok of ["relay.example.com:4433", "127.0.0.1:1", "[2001:db8::1]:65535", "中转.example:4433", " relay:4433 "]) {
    assert.ok(validServer(ok), ok);
  }
  for (const bad of [
    "",
    "relay.example.com",
    ":4433",
    "relay:",
    "relay:0",
    "relay:65536",
    "relay:+443",
    "relay:44a",
    "re lay:4433",
    "2001:db8::1:4433",
    "[2001:db8::1:4433",
  ]) {
    assert.ok(!validServer(bad), bad);
  }
});

test("证书指纹：整理成 64 位小写十六进制，空的是不固定", () => {
  const hex = "ab".repeat(32);
  assert.equal(normalizeFingerprint(hex), hex);
  assert.equal(normalizeFingerprint(Array(32).fill("AB").join(":")), hex);
  assert.equal(normalizeFingerprint(` ${hex.slice(0, 32)}\n${hex.slice(32)} `), hex);
  assert.equal(normalizeFingerprint(""), "");
  assert.equal(normalizeFingerprint("  "), "");
  assert.equal(normalizeFingerprint("ab".repeat(31)), null);
  assert.equal(normalizeFingerprint(`sha256: ${hex}`), null);
  assert.equal(normalizeFingerprint("é"), null);
});

test("LAN import fills only private IPv4 and a complete certificate pin", () => {
  const fp = "ab".repeat(32);
  for (const server of ["10.0.1.2:4433", "172.31.2.3:1", "192.168.1.25:65535"]) {
    assert.deepEqual(parseLanSetup(" airhand-lan-v1 " + server + " " + fp.toUpperCase() + "\n"), {
      server, fingerprint: fp,
    });
  }
  for (const server of ["8.8.8.8:4433", "172.32.1.1:4433", "172.15.1.1:4433", "192.168.1.256:4433",
    "192.168.01.2:4433", "192.168.1.2:0", "192.168.1.2:65536", "192.168.1.2:04433", "127.0.0.1:4433",
    "[::1]:4433", "relay.example:4433"]) {
    assert.equal(parseLanSetup("airhand-lan-v1 " + server + " " + fp), null, server);
  }
  for (const invalid of ["192.168.1.25:4433", "airhand-lan-v1 192.168.1.25:4433 ",
    "airhand-lan-v1 192.168.1.25:4433 " + fp.slice(2),
    "airhand-lan-v1 192.168.1.25:4433 " + fp + " 123456",
    "airhand-lan-v1 192.168.1.25:4433\n" + fp,
    "airhand-lan-v2 192.168.1.25:4433 " + fp]) {
    assert.equal(parseLanSetup(invalid), null, invalid);
  }
});
