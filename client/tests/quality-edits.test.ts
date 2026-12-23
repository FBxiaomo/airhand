import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { QualityEdits } from "../src/lib/quality-edits.ts";
import type { QualitySettings } from "../src/lib/api.ts";
import { matchPreset, presetSettings } from "../src/lib/presets.ts";

const baseline: QualitySettings = { codec: "h264", fps: 30, bitrateKbps: 4000, maxShort: 1080, adaptive: true };

function harness(t: TestContext) {
  t.mock.timers.enable({ apis: ["setTimeout"] });
  let settings = { ...baseline };
  let open = true;
  const writes: QualitySettings[] = [];
  const edits = new QualityEdits(() => settings, (next) => { settings = next; writes.push(next); }, () => open);
  return { edits, writes, close: () => { open = false; }, external: (next: QualitySettings) => { settings = next; } };
}

test("拖动码率只提交最后一次，读最新外部配置", (t) => {
  const { edits, writes, external } = harness(t);
  for (let i = 1; i <= 100; i++) edits.stageBitrate(4000 + i * 100);
  external({ ...baseline, codec: "av1" });
  t.mock.timers.tick(249);
  assert.equal(writes.length, 0);
  t.mock.timers.tick(1);
  assert.deepEqual(writes, [{ ...baseline, bitrateKbps: 14000, codec: "av1" }]);
});

test("选预设取消旧的码率拖动，避免随后覆盖预设", (t) => {
  const { edits, writes } = harness(t);
  edits.stageBitrate(12000);
  const smooth = presetSettings("smooth", "h264");
  edits.replace(smooth);
  t.mock.timers.tick(1000);
  assert.deepEqual(writes, [smooth]);
});

test("拖动后改帧率，合并为一次画质提交", (t) => {
  const { edits, writes } = harness(t);
  edits.stageBitrate(8000);
  edits.patch({ fps: 60 });
  t.mock.timers.tick(1000);
  assert.deepEqual(writes, [{ ...baseline, bitrateKbps: 8000, fps: 60 }]);
});

test("关闭面板立即提交，重复清理无副作用，结束会话不发送", (t) => {
  const { edits, writes, close } = harness(t);
  edits.stageBitrate(9000);
  edits.flush();
  edits.flush();
  edits.stageBitrate(15000);
  close();
  edits.flush();
  t.mock.timers.tick(1000);
  assert.deepEqual(writes, [{ ...baseline, bitrateKbps: 9000 }]);
});

test("固定码率不误标为自适应预设", () => {
  assert.equal(matchPreset(baseline), "balanced");
  assert.equal(matchPreset({ ...baseline, adaptive: false }), null);
});
