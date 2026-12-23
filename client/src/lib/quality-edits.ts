import type { QualitySettings } from "./api";

type Clock = { setTimeout: (fn: () => void, ms: number) => unknown; clearTimeout: (timer: unknown) => void };
const clock: Clock = {
  setTimeout: (fn, ms) => setTimeout(fn, ms),
  clearTimeout: (timer) => clearTimeout(timer as ReturnType<typeof setTimeout>),
};

/**
 * One pending bitrate per quality panel/session. Dragging batches writes, but a
 * later preset wins over an older drag; other edits merge into the pending
 * bitrate instead of reconfiguring the encoder twice. Read the current settings
 * at commit time, not the render that created the timer.
 */
export class QualityEdits {
  private timer: unknown = null;
  private pending: number | null = null;
  private readonly read: () => QualitySettings;
  private readonly write: (settings: QualitySettings) => void;
  private readonly canWrite: () => boolean;
  private readonly scheduler: Clock;
  constructor(
    read: () => QualitySettings,
    write: (settings: QualitySettings) => void,
    canWrite: () => boolean,
    scheduler: Clock = clock,
  ) {
    this.read = read;
    this.write = write;
    this.canWrite = canWrite;
    this.scheduler = scheduler;
  }

  stageBitrate(kbps: number) {
    this.cancelTimer();
    this.pending = kbps;
    this.timer = this.scheduler.setTimeout(() => this.flush(), 250);
  }

  patch(patch: Partial<QualitySettings> = {}) {
    const bitrate = this.takePending();
    const current = this.read();
    const next = { ...current, ...(bitrate === null ? {} : { bitrateKbps: bitrate }), ...patch };
    return this.commit(current, next);
  }

  replace(next: QualitySettings) {
    this.takePending();
    return this.commit(this.read(), next);
  }

  flush() {
    if (this.pending !== null) this.patch();
  }

  private cancelTimer() {
    if (this.timer !== null) this.scheduler.clearTimeout(this.timer);
    this.timer = null;
  }

  private takePending() {
    this.cancelTimer();
    const value = this.pending;
    this.pending = null;
    return value;
  }

  private commit(current: QualitySettings, next: QualitySettings): QualitySettings {
    if (!this.canWrite()) return current;
    if (Object.keys({ ...current, ...next }).some((k) =>
      current[k as keyof QualitySettings] !== next[k as keyof QualitySettings])) this.write(next);
    return next;
  }
}
