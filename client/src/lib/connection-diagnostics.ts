import type { Codec, Platform, Problem, RoutePolicy, RouteStats, ServerState } from "./api";
import type { DesktopMode, EncoderState, SessionState, Stats } from "./session";

type FailureStage = "console" | "relay" | "pairing" | "host";
const FAILURE_STAGES: Partial<Record<Problem["kind"], FailureStage>> = {
  consoleLost: "console",
  serverUnreachable: "relay", serverLost: "relay", notConnected: "relay",
  serverTimeout: "relay", certMismatch: "relay", incompatible: "relay",
  pairingRequired: "pairing", pairingFailed: "pairing", pairingUnavailable: "pairing", hostKeyChanged: "pairing",
  hostOffline: "host", codeNotFound: "host", hostBusy: "host", peerIncompatible: "host",
};
const OTHER_PROBLEMS = new Set<Problem["kind"]>([
  "invalidCode", "rateLimited", "terminalUnavailable", "applicationUnavailable",
  "extensionUnavailable", "hostEnded", "hostUnresponsive", "kicked",
  "codeChanged", "sessionEnded", "noSession", "failed",
]);
const ROUTE_POLICIES: RoutePolicy[] = ["auto", "preferDirect", "relayOnly"];
const ROUTE_STATES: RouteStats["state"][] = [
  "waiting", "punching", "punchFailed", "handshakeFailed", "measuring", "relayFaster",
  "direct", "lost", "relayOnly", "noAnswer", "unavailable", "standby",
];
const CODECS: Codec[] = ["h264", "h265", "av1", "av1High", "riv"];
const PLATFORMS: Platform[] = ["windows", "mac", "linux", "android", "ios"];
const MODES: (DesktopMode | "terminal")[] = ["desktop", "viewOnly", "extension", "application", "terminal"];
const SESSION_STATES: SessionState[] = ["connecting", "live", "waiting", "reconnecting", "closed"];
const RELAY_STATES: ServerState["state"][] = ["connecting", "connected", "disconnected"];
type VideoIssue = "noDisplays" | "wayland" | "captureFailed" | "missingPermissions" | "androidNoInput" | "noCommonCodec";
const VIDEO_ISSUES: VideoIssue[] = [
  "noDisplays", "wayland", "captureFailed", "missingPermissions", "androidNoInput", "noCommonCodec",
];
export type DiagnosticStage = FailureStage | "idle" | "connecting" | "waiting" | "reconnecting" | "ended"
  | "permission" | "capture" | "decode" | "application" | "firstFrame" | "streaming" | "terminal";

interface DiagnosticInput {
  frontend: "desktop" | "web";
  clientVersion?: string;
  mode: DesktopMode | "terminal";
  relayState: ServerState["state"];
  relayProblem: Problem["kind"] | null;
  problem: Problem["kind"] | null;
  policy: RoutePolicy;
  connecting?: boolean;
  session?: {
    state: SessionState;
    lastInterruption?: Problem["kind"] | null;
    firstFrameMs?: number | null;
    waitingForWindow?: boolean;
    viewOnly?: boolean;
    notice?: string;
    platform?: Platform | null;
    version?: string;
    stats?: Stats;
    encoder?: EncoderState | null;
  };
}

function known<T extends string>(values: readonly T[], value: string | null | undefined): T | undefined {
  return values.find((candidate) => candidate === value);
}

function problemCode(kind: Problem["kind"] | null | undefined): string | undefined {
  if (!kind) return undefined;
  return Object.hasOwn(FAILURE_STAGES, kind) || OTHER_PROBLEMS.has(kind) ? kind : "unknown";
}

function version(value: string | undefined) {
  return typeof value === "string" && value.match(/^\d{1,3}\.\d{1,3}\.\d{1,3}(?:-rc\.\d{1,3})?$/)?.[0] === value
    ? value : undefined;
}

function metric(value: number | null | undefined, max: number) {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 && value <= max
    ? Math.round(value * 10) / 10 : undefined;
}

function reportStage(input: DiagnosticInput, issue: VideoIssue | undefined): DiagnosticStage {
  const session = input.session;
  const failure = input.problem ?? (input.relayState !== "connected" ? input.relayProblem : null);
  const failedAt = failure && Object.hasOwn(FAILURE_STAGES, failure) ? FAILURE_STAGES[failure] : undefined;
  if (!session) return failedAt ?? (failure ? "ended" : input.relayState !== "connected" ? "relay"
    : input.connecting ? "connecting" : "idle");
  const state = known(SESSION_STATES, session.state);
  if (state === "closed" || !state) return failedAt ?? "ended";
  if (state !== "live") return state;
  if (input.mode === "terminal") return "terminal";
  if (issue === "missingPermissions" || issue === "androidNoInput") return "permission";
  if (issue === "captureFailed" || issue === "noDisplays" || issue === "wayland") return "capture";
  if (issue === "noCommonCodec") return "decode";
  if (session.waitingForWindow) return "application";
  return session.firstFrameMs == null ? "firstFrame" : "streaming";
}

/** Only copy bounded measurements and recognized codes. Never serialize source objects. */
export function connectionReport(input: DiagnosticInput) {
  const s = input.session;
  const stats = s?.stats;
  const route = stats?.route;
  const issue = known(VIDEO_ISSUES, s?.notice);
  return {
    schema: 1,
    stage: reportStage(input, issue),
    frontend: input.frontend === "desktop" ? "desktop" : "web",
    clientVersion: version(input.clientVersion),
    mode: known(MODES, input.mode),
    relay: { state: known(RELAY_STATES, input.relayState), problem: problemCode(input.relayProblem) },
    problem: problemCode(input.problem),
    session: s && {
      state: known(SESSION_STATES, s.state),
      viewOnly: typeof s.viewOnly === "boolean" ? s.viewOnly : undefined,
      lastInterruption: problemCode(s.lastInterruption),
      firstFrameMs: metric(s.firstFrameMs, 3_600_000),
      notice: issue,
      hostPlatform: known(PLATFORMS, s.platform),
      hostVersion: version(s.version),
    },
    route: {
      policy: known(ROUTE_POLICIES, route?.policy ?? input.policy),
      state: known(ROUTE_STATES, route?.state),
      active: stats?.direct === true ? "direct" : stats?.direct === false ? "relay" : undefined,
      round: metric(route?.round, 1_000_000),
      family: route?.family === 4 || route?.family === 6 ? route.family : undefined,
      relayMs: metric(route?.relayMs, 60_000),
      directMs: metric(route?.directMs, 60_000),
      rttMs: metric(stats?.rttMs, 60_000),
    },
    video: stats && {
      codec: known(CODECS, s?.encoder?.codec),
      hardwareEncoder: typeof s?.encoder?.hardware === "boolean" ? s.encoder.hardware : undefined,
      width: metric(stats.width || undefined, 32_768),
      height: metric(stats.height || undefined, 32_768),
      fps: metric(stats.fps, 1_000),
      kbps: metric(stats.kbps, 10_000_000),
      decodeMs: metric(stats.decodeMs, 60_000),
    },
  };
}

export type ConnectionReport = ReturnType<typeof connectionReport>;
