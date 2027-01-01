// Keep Tauri's installed product identity stable for upgrades. Only rename the
// installers produced by this invocation, after bundling and code signing.
import { existsSync, readdirSync, renameSync, statSync } from "node:fs";
import { join, resolve } from "node:path";
import { pathToFileURL } from "node:url";

function installers(bundle) {
  const files = new Map();
  for (const folder of ["nsis", "deb", "dmg", "msi"]) {
    const dir = join(bundle, folder);
    if (!existsSync(dir)) continue;
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      if (!entry.isFile() || !/^airhand_.+(-setup\.exe|\.deb|\.dmg|\.msi)$/i.test(entry.name)) continue;
      const file = join(dir, entry.name);
      const stat = statSync(file, { bigint: true });
      files.set(file, { dir, name: entry.name, modified: stat.ctimeNs });
    }
  }
  return files;
}

export async function runTauri(args, run, targetDir) {
  const options = args.includes("--") ? args.slice(0, args.indexOf("--")) : args;
  if (!["build", "bundle"].includes(options[0]) || options.includes("--no-bundle")) {
    return run(args);
  }
  const index = options.findIndex(arg => arg === "--target" || arg === "-t");
  const target = index >= 0 ? options[index + 1] : options.find(arg => arg.startsWith("--target="))?.slice(9);
  const profile = options.includes("--debug") || options.includes("-d") ? "debug" : "release";
  const bundle = join(targetDir, target ?? "", profile, "bundle");
  const before = installers(bundle);
  await run(args);
  for (const [file, { dir, name, modified }] of installers(bundle)) {
    if (before.get(file)?.modified === modified) continue;
    const output = join(dir, name.replace(/^airhand_/i, "Motide_"));
    renameSync(file, output);
    console.log(`Installer: ${output}`);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const { default: cli } = await import("@tauri-apps/cli");
  const targetDir = resolve(process.env.CARGO_TARGET_DIR || "src-tauri/target");
  await runTauri(process.argv.slice(2), args => cli.run(args, "npm run tauri"), targetDir);
}
