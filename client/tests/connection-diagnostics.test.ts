import assert from "node:assert/strict";
import { test } from "node:test";
import { connectionReport } from "../src/lib/connection-diagnostics.ts";

const home = {
  frontend: "desktop", clientVersion: "0.6.1-rc.3", mode: "desktop",
  relayState: "connected", relayProblem: null, problem: null, policy: "auto",
} as const;

test("reports relay, pairing and reconnect stages from the observed state", () => {
  assert.equal(connectionReport({ ...home, relayState: "connecting", relayProblem: "serverUnreachable" }).stage, "relay");
  assert.equal(connectionReport({ ...home, problem: "pairingRequired" }).stage, "pairing");
  const reconnect = connectionReport({
    ...home, problem: "hostOffline", session: { state: "waiting", lastInterruption: "serverLost" },
  });
  assert.equal(reconnect.stage, "waiting");
  assert.equal(reconnect.problem, "hostOffline");
  assert.equal(reconnect.session?.lastInterruption, "serverLost");
});

test("distinguishes permissions, a missing first frame and an active stream", () => {
  assert.equal(connectionReport({ ...home, session: { state: "live", notice: "missingPermissions" } }).stage, "permission");
  assert.equal(connectionReport({ ...home, session: { state: "live", firstFrameMs: null } }).stage, "firstFrame");
  assert.equal(connectionReport({
    ...home, mode: "application", session: { state: "live", waitingForWindow: true },
  }).stage, "application");
  const report = connectionReport({ ...home, session: { state: "live", firstFrameMs: 444.449 } });
  assert.equal(report.stage, "streaming");
  assert.equal(report.session?.firstFrameMs, 444.4);
});

test("reports only allowed fields and recognised codes from untrusted input", () => {
  const privateText = "PRIVATE 123456 host.test:4433";
  const data = {
    ...home, server: privateText, pairing: privateText, detail: privateText,
    session: {
      state: "live", version: privateText, hostName: privateText, hostKey: privateText, notice: privateText,
      stats: {
        fps: 59.9, kbps: 4600, width: 1920, height: 1080, rttMs: 15.44, direct: false, decodeMs: Infinity,
        route: { policy: "auto", state: "lost", round: 2, family: 6, relayMs: 18.9, directMs: NaN, address: privateText },
      },
      encoder: { codec: "h265", hardware: true, name: privateText },
    },
  };
  const report = connectionReport(data as unknown as Parameters<typeof connectionReport>[0]);
  const serialized = JSON.stringify(report);
  assert.doesNotMatch(serialized, /PRIVATE|123456|host\.test|hostKey|pairing|detail|address|decodeMs|directMs|hostVersion/);
  assert.equal(report.route.active, "relay");
  assert.equal(report.route.rttMs, 15.4);
  assert.equal(report.route.state, "lost");
  assert.equal(report.video?.codec, "h265");
  assert.equal(report.video?.hardwareEncoder, true);
});
