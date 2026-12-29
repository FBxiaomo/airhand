import { useEffect, useId, useRef, useState } from "react";
import { api } from "../lib/api";
import { connectionReport } from "../lib/connection-diagnostics";
import { useT } from "../lib/i18n";
import { isDesktop, selectedRelay, store, useStore, type Session } from "../lib/store";
import { IconCopy, IconInfo } from "./Icons";
import "./ConnectionDiagnostics.css";

export function showConnectionDiagnostics(session?: Session) {
  const state = store.get();
  const relay = session ? state.servers.find((r) => r.server === session.server) : selectedRelay(state);
  const desktop = session && isDesktop(session) ? session : undefined;
  const snapshot = connectionReport({
    frontend: api.kind,
    clientVersion: state.app?.version,
    mode: desktop?.mode ?? (session ? "terminal" : state.draft.mode),
    relayState: relay?.status.state ?? "disconnected",
    relayProblem: relay?.problem?.kind ?? null,
    problem: (session ? session.closedReason : state.draft.error)?.kind ?? null,
    policy: state.route,
    connecting: !session && state.draft.busy,
    session: session && {
      state: session.state,
      lastInterruption: desktop?.lastInterruption,
      firstFrameMs: desktop?.firstFrameMs,
      waitingForWindow: desktop?.application && !desktop.appWindow,
      viewOnly: desktop?.viewOnly,
      notice: desktop?.notice?.kind,
      platform: desktop?.hostPlatform,
      version: desktop?.hostVersion,
      stats: desktop?.stats,
      encoder: desktop?.encoder,
    },
  });
  store.setConnectionReport(snapshot);
}

export function ConnectionDiagnosticsButton({ session, iconOnly = false, preview = false }: {
  session?: Session;
  iconOnly?: boolean;
  preview?: boolean;
}) {
  const t = useT();
  const label = t(preview ? "diagnostics.preview" : "diagnostics.title");
  return (
    <button type="button" className={iconOnly ? "tb-btn icon" : "text-btn"} aria-haspopup="dialog"
      aria-label={iconOnly ? label : undefined} title={iconOnly ? label : undefined}
      onClick={() => showConnectionDiagnostics(session)}>
      {iconOnly ? <IconInfo size={16} /> : label}
    </button>
  );
}

export function ConnectionDiagnosticsDialog() {
  const t = useT();
  const report = useStore((state) => state.connectionReport);
  const dialog = useRef<HTMLDialogElement>(null);
  const preview = useRef<HTMLTextAreaElement>(null);
  const [copyStatus, setCopyStatus] = useState<"copied" | "failed" | null>(null);
  const id = useId();
  const text = report ? JSON.stringify(report, null, 2) : "";

  useEffect(() => {
    const node = dialog.current;
    if (report && node && !node.open) node.showModal();
  }, [report]);

  const copy = async () => {
    let copied = false;
    try {
      await navigator.clipboard.writeText(text);
      copied = true;
    } catch {
      if (store.get().connectionReport === report) {
        preview.current?.focus();
        preview.current?.select();
      }
    }
    if (store.get().connectionReport === report) setCopyStatus(copied ? "copied" : "failed");
  };

  return (
    <dialog ref={dialog} className="dialog connection-diagnostics"
      aria-labelledby={`${id}-title`} aria-describedby={`${id}-summary`}
      onClose={() => { setCopyStatus(null); store.setConnectionReport(null); }} data-tauri-drag-region="false">
      {report && (
        <>
          <h2 id={`${id}-title`} className="dialog-title">{t("diagnostics.title")}</h2>
          <p id={`${id}-summary`} className="dialog-body">{t(`diagnostics.stage.${report.stage}`)}</p>
          <label className="visually-hidden" htmlFor={`${id}-preview`}>{t("diagnostics.preview")}</label>
          <textarea id={`${id}-preview`} className="connection-report-text" ref={preview} rows={12}
            readOnly spellCheck={false} value={text} />
          <div className="dialog-actions connection-report-actions">
            <span className="muted small" role="status">
              {copyStatus && t(copyStatus === "copied" ? "common.copied" : "common.copyFailed")}
            </span>
            <button type="button" className="ghost-btn" autoFocus onClick={() => dialog.current?.close()}>
              {t("session.close")}
            </button>
            <a className="ghost-btn" download="motide-connection-report.json"
              href={`data:application/json;charset=utf-8,${encodeURIComponent(text + "\n")}`}>
              {t("diagnostics.save")}
            </a>
            <button type="button" className="primary-btn" onClick={() => void copy()}>
              <IconCopy size={16} />{t("diagnostics.copy")}
            </button>
          </div>
        </>
      )}
    </dialog>
  );
}
