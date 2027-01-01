import assert from "node:assert/strict";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";
import { runTauri } from "../scripts/tauri.mjs";

test("desktop packaging renames only freshly built installers and preserves their bytes", async (t) => {
  const target = mkdtempSync(join(tmpdir(), "motide-packaging-"));
  t.after(() => rmSync(target, { recursive: true, force: true }));
  for (const [folder, name, triple] of [
    ["nsis", "Airhand_0.6.2_x64-setup.exe", ""],
    ["deb", "airhand_0.6.2_amd64.deb", ""],
    ["dmg", "Airhand_0.6.2-rc.1_aarch64.dmg", "aarch64-apple-darwin"],
  ]) {
    const dir = join(target, triple, "release", "bundle", folder);
    mkdirSync(dir, { recursive: true });
    const old = join(dir, name.replace("0.6.2", "0.6.1"));
    writeFileSync(old, "earlier build");
    const args = triple ? ["build", "--target", triple] : ["build"];
    await runTauri(args, async (forwarded: string[]) => {
      assert.deepEqual(forwarded, args);
      writeFileSync(join(dir, name), "signed package");
    }, target);
    assert.equal(readFileSync(join(dir, name.replace(/^airhand_/i, "Motide_")), "utf8"), "signed package");
    assert.equal(readFileSync(old, "utf8"), "earlier build");
    assert.equal(existsSync(join(dir, name)), false);
  }
});
