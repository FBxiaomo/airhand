import assert from "node:assert/strict";
import { test } from "node:test";
import fs from "node:fs";
import vm from "node:vm";
import { stripTypeScriptTypes } from "node:module";

function loadMic(env: {
  initialState?: AudioContextState;
  resumeResult?: "running" | "stay" | "reject";
}) {
  const source = fs.readFileSync(new URL("../src/lib/mic.ts", import.meta.url), "utf8")
    .replace(/^import[\s\S]*?from "[^"]+";\r?\n/gm, "");
  const js = stripTypeScriptTypes(source).replace(/\bexport\s+/g, "") +
    "\nglobalThis.MicCapture = MicCapture; globalThis.ensureAudioRunning = ensureAudioRunning;";

  let trackStopped = false;
  let ctxClosed = false;
  let resumeCalls = 0;
  let lastCtx: any = null;
  let nodeDisconnected = false;
  const attached: any[] = [];

  class FakeAudioContext {
    state: AudioContextState = env.initialState ?? "suspended";
    destination = {};
    onstatechange: (() => void) | null = null;
    audioWorklet = { addModule: async () => {} };
    constructor() {
      lastCtx = this;
    }
    createMediaStreamSource() {
      return { connect() {} };
    }
    async resume() {
      resumeCalls++;
      if (env.resumeResult === "reject") throw new Error("blocked");
      if ((env.resumeResult ?? "running") === "running") this.state = "running";
    }
    async close() {
      ctxClosed = true;
      this.state = "closed";
    }
  }

  class FakeAudioWorkletNode {
    port = {
      onmessage: null as any,
      postMessage() {},
    };
    connect() {}
    disconnect() {
      nodeDisconnected = true;
    }
  }

  class FakeMessageChannel {
    port1 = { closed: false, close() { this.closed = true; } };
    port2 = {};
  }

  const track = {
    stop() { trackStopped = true; },
    addEventListener() {},
  };

  const sandbox: any = {
    workletUrl: "blob:mic-worklet",
    console,
    setTimeout,
    clearTimeout,
    DOMException,
    AudioContext: FakeAudioContext,
    AudioWorkletNode: FakeAudioWorkletNode,
    MessageChannel: FakeMessageChannel,
    navigator: {
      mediaDevices: {
        getUserMedia: async () => ({
          getTracks: () => [track],
          getAudioTracks: () => [track],
        }),
      },
    },
  };
  vm.runInNewContext(js, sandbox);
  return {
    MicCapture: sandbox.MicCapture as any,
    ensureAudioRunning: sandbox.ensureAudioRunning as (ctx: any, timeoutMs?: number) => Promise<boolean>,
    attached,
    state: () => ({ trackStopped, ctxClosed, resumeCalls, nodeDisconnected, lastCtx }),
  };
}

test("ensureAudioRunning 正确处理已运行、恢复成功、拒绝与超时", async () => {
  const { ensureAudioRunning } = loadMic({});
  assert.equal(await ensureAudioRunning({ state: "running", resume: async () => {} }), true);
  assert.equal(await ensureAudioRunning({ state: "closed", resume: async () => {} }), false);

  const okCtx = {
    state: "suspended",
    async resume() { this.state = "running"; },
  };
  assert.equal(await ensureAudioRunning(okCtx), true);

  const stuckCtx = {
    state: "suspended",
    async resume() {},
  };
  assert.equal(await ensureAudioRunning(stuckCtx, 20), false);

  const hangingCtx = {
    state: "suspended",
    resume: () => new Promise<void>(() => {}),
  };
  assert.equal(await ensureAudioRunning(hangingCtx, 20), false);
});

test("MicCapture：AudioContext 无法恢复时不伪装成功并回收流与上下文", async () => {
  const h = loadMic({ initialState: "suspended", resumeResult: "stay" });
  const mic = new h.MicCapture((p: any) => h.attached.push(p));
  await assert.rejects(() => mic.start(), (e: unknown) => e === "failed");
  assert.equal(mic.running, false);
  assert.deepEqual(h.attached, []);
  const s = h.state();
  assert.equal(s.trackStopped, true);
  assert.equal(s.ctxClosed, true);
  assert.equal(s.nodeDisconnected, true);
});

test("MicCapture：恢复成功后正常挂载并在中途再次挂起时自动恢复", async () => {
  const h = loadMic({ initialState: "suspended", resumeResult: "running" });
  const mic = new h.MicCapture((p: any) => h.attached.push(p));
  await mic.start();
  assert.equal(mic.running, true);
  assert.equal(h.attached.length, 1);
  assert.equal(h.state().resumeCalls, 1);

  h.state().lastCtx.state = "suspended";
  h.state().lastCtx.onstatechange?.();
  assert.equal(h.state().resumeCalls, 2);
  mic.stop();
  assert.equal(mic.running, false);
});
