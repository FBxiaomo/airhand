import { useEffect, useRef, useState } from "react";
import type { FileEntry } from "../lib/api";
import { LocalFiles } from "../lib/files";
import { filePathKey, type RemoteFileOffer } from "../lib/file-center";
import { useT } from "../lib/i18n";
import type { RemoteSession } from "../lib/session";
import { useSession } from "../lib/store";

const size = (bytes: number) => bytes < 1024 ? bytes + " B"
  : bytes < 1024 ** 2 ? (bytes / 1024).toFixed(1) + " KiB"
  : bytes < 1024 ** 3 ? (bytes / 1024 ** 2).toFixed(1) + " MiB"
  : (bytes / 1024 ** 3).toFixed(2) + " GiB";

type PickerTarget = { session: RemoteSession; sid: number; epoch: number };
export function FileTransferCenter({ s, onClose }: { s: RemoteSession; onClose: () => void }) {
  useSession(s);
  const t = useT();
  const enabled = s.canTransferFiles;
  const epoch = s.fileTransferEpoch;
  const sid = s.sid;
  const offer = s.remoteFiles;
  const picker = useRef<HTMLInputElement>(null);
  const pickerTarget = useRef<PickerTarget | null>(null);
  const request = useRef(0);
  const dialog = useRef<HTMLDivElement>(null);
  const closed = useRef(false);
  const [local, setLocal] = useState<LocalFiles | null>(null);
  const [localState, setLocalState] = useState<"ready" | "offering" | "offered" | "failed">("ready");
  const [folder, setFolder] = useState<string[]>([]);
  const [rows, setRows] = useState<FileEntry[]>([]);
  const [visibleRows, setVisibleRows] = useState(200);
  const [loadedOffer, setLoadedOffer] = useState<RemoteFileOffer | null>(null);
  const [checked, setChecked] = useState<Set<string>>(new Set());
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(false);
  const [dragging, setDragging] = useState(false);

  function release() {
    if (closed.current) return;
    closed.current = true;
    request.current++;
    pickerTarget.current = null;
    s.closeFileTransferCenter();
  }
  function close() {
    release();
    onClose();
  }
  useEffect(() => {
    closed.current = false;
    dialog.current?.focus();
    return release;
  }, [s]);
  useEffect(() => {
    pickerTarget.current = null;
    setLocal(null);
    setLocalState("ready");
    setDragging(false);
  }, [s, sid, epoch, enabled]);

  async function navigate(current: RemoteFileOffer, path: string[]) {
    const token = ++request.current;
    setLoading(true);
    setError(false);
    setChecked(new Set());
    setRows([]);
    setVisibleRows(200);
    setLoadedOffer(null);
    setFolder(path);
    try {
      const result = await s.listOfferedFolder(current, path);
      if (token !== request.current || s.remoteFiles !== current || !s.canTransferFiles) return;
      setRows(result);
      setLoadedOffer(current);
    } catch {
      if (token === request.current) setError(true);
    } finally {
      if (token === request.current) setLoading(false);
    }
  }
  useEffect(() => {
    request.current++;
    setRows([]);
    setVisibleRows(200);
    setLoadedOffer(null);
    setFolder([]);
    setChecked(new Set());
    setError(false);
    setLoading(false);
    if (offer && enabled) void navigate(offer, []);
    return () => { request.current++; };
    // The token is tied to the live server offer, not its numeric code alone.
  }, [s, sid, epoch, offer, enabled]);

  const current = Boolean(offer && loadedOffer === offer && enabled);
  const selected = current ? rows.filter((row) => checked.has(filePathKey(row.path))) : [];
  function stage(files: LocalFiles | null) {
    if (!enabled || !files || localState === "offering") return;
    setLocal(files);
    setLocalState("ready");
  }
  function choose() {
    if (!enabled || sid === null) return;
    pickerTarget.current = { session: s, sid, epoch };
    picker.current?.click();
  }
  async function send() {
    if (!local || !enabled || localState === "offering") return;
    const identity = { sid: s.sid, epoch: s.fileTransferEpoch };
    setLocalState("offering");
    const offered = await s.offerSelectedFiles(local);
    if (s.sid !== identity.sid || s.fileTransferEpoch !== identity.epoch || !s.canTransferFiles) return;
    setLocalState(offered ? "offered" : "failed");
  }
  function toggle(row: FileEntry) {
    const key = filePathKey(row.path);
    setChecked((previous) => {
      const next = new Set(previous);
      if (next.has(key)) next.delete(key); else next.add(key);
      return next;
    });
  }
  const download = s.download;
  const result = s.fileTransferResult;
  const localItems = local?.items() ?? [];
  return <div className="transfer-center-backdrop" onMouseDown={(e) => { if (e.target === e.currentTarget) close(); }}>
    <div ref={dialog} className="transfer-center" role="dialog" aria-modal="true" aria-label={t("transfer.title")} tabIndex={-1}
      onKeyDown={(e) => {
        // Keep file/keyboard interactions in this workspace, away from the remote screen.
        e.stopPropagation();
        if (e.key === "Escape") { e.preventDefault(); close(); }
        if (e.key === "Tab") {
          const focusable = Array.from(dialog.current?.querySelectorAll<HTMLElement>("button:not([disabled]), input:not([hidden]):not([disabled])") ?? []);
          const first = focusable[0], last = focusable[focusable.length - 1];
          if (e.shiftKey && (document.activeElement === first || document.activeElement === dialog.current)) { e.preventDefault(); last?.focus(); }
          else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first?.focus(); }
        }
      }}>
      <header className="transfer-center-head">
        <div><h2>{t("transfer.title")}</h2><p>{t("transfer.scope")}</p></div>
        <button type="button" className="ghost-btn" onClick={close} aria-label={t("confirm.cancel")}>×</button>
      </header>
      {!enabled && <div className="transfer-center-message">{t("session.fileTransferDisabled")}</div>}
      <div className="transfer-center-panes">
        <section className="transfer-center-pane" aria-label={t("transfer.local")}>
          <header><h3>{t("transfer.local")}</h3><button type="button" className="ghost-btn small" disabled={!enabled || localState === "offering"} onClick={choose}>{t("session.chooseFiles")}</button></header>
          <input type="file" multiple hidden ref={picker} onChange={(e) => {
            const target = pickerTarget.current;
            pickerTarget.current = null;
            const files = LocalFiles.fromFiles(Array.from(e.currentTarget.files ?? []));
            e.currentTarget.value = "";
            if (target?.session === s && target.sid === s.sid && target.epoch === s.fileTransferEpoch && s.canTransferFiles) stage(files);
          }} />
          <div className={"transfer-list transfer-drop" + (dragging ? " active" : "")}
            onDragOver={(e) => { if (enabled && e.dataTransfer.types.includes("Files")) { e.preventDefault(); e.stopPropagation(); setDragging(true); } }}
            onDragLeave={(e) => { e.stopPropagation(); setDragging(false); }}
            onDrop={(e) => {
              e.preventDefault(); e.stopPropagation(); setDragging(false);
              if (s.canTransferFiles) stage(LocalFiles.fromDataTransfer(e.dataTransfer));
            }}>
            {!localItems.length && <p className="transfer-empty">{t("transfer.chooseDrop")}</p>}
            {localItems.map((row) => <div className="transfer-row" key={filePathKey(row.path)}>
              <span className="transfer-file-icon" aria-hidden="true">{row.kind === "dir" ? "▱" : "▤"}</span>
              <span className="transfer-file-name" title={row.path.join("/")}>{row.path.at(-1)}</span>
              <span className="transfer-file-size">{row.kind === "dir" ? t("transfer.folder") : size(row.size)}</span>
            </div>)}
          </div>
          <footer>
            <button type="button" className="primary-btn small" disabled={!enabled || !local || localState === "offering" || localState === "offered"} onClick={() => void send()}>
              {t(localState === "failed" ? "transfer.retryOffer" : localState === "offering" ? "transfer.offering" : "transfer.offer")}
            </button>
            <button type="button" className="ghost-btn small" disabled={!local || localState === "offering"} onClick={() => { setLocal(null); setLocalState("ready"); }}>{t("transfer.clearSelection")}</button>
            {s.localFileOffer && <button type="button" className="ghost-btn small" disabled={!enabled || localState === "offering"}
              onClick={() => { void s.revokeProvidedFiles().then(() => setLocalState("ready")); }}>{t("transfer.revokeOffers")}</button>}
          </footer>
          <p className="transfer-center-hint">{t(localState === "offered" ? "session.fileOfferQueued" : localState === "failed" ? "transfer.failedOffer" : "session.chooseFilesHint")}</p>
        </section>
        <section className="transfer-center-pane" aria-label={t("transfer.remote")}>
          <header><h3>{t("transfer.remote")}</h3><button type="button" className="ghost-btn small" disabled={!offer || !enabled || loading || !!download}
            onClick={() => { if (offer) void navigate(offer, folder); }}>{t("transfer.refresh")}</button></header>
          <div className="transfer-path">
            <button type="button" className="ghost-btn small" disabled={!offer || !folder.length || !!download} onClick={() => { if (offer) void navigate(offer, folder.slice(0, -1)); }}>↑</button>
            <span title={folder.join("/")}>{folder.length ? folder.join(" / ") : t("transfer.offerRoot")}</span>
            <button type="button" className="ghost-btn small" disabled={!current || !rows.length || !!download} onClick={() => setChecked(new Set(rows.map((row) => filePathKey(row.path))))}>{t("transfer.selectAll")}</button>
          </div>
          <div className="transfer-list">
            {loading && <p className="transfer-empty">{t("transfer.loading")}</p>}
            {error && <p className="transfer-empty">{t("transfer.unavailable")}</p>}
            {!loading && !error && (!current || !rows.length) && <p className="transfer-empty">{t(offer ? "transfer.empty" : "session.receiveFilesHint")}</p>}
            {current && rows.slice(0, visibleRows).map((row) => <div className="transfer-row" key={filePathKey(row.path)}>
              <input type="checkbox" aria-label={row.path.join("/")} checked={checked.has(filePathKey(row.path))} disabled={!!download} onChange={() => toggle(row)} />
              <span className="transfer-file-icon" aria-hidden="true">{row.kind === "dir" ? "▱" : "▤"}</span>
              {row.kind === "dir" ? <button type="button" className="transfer-file-name transfer-folder-link" disabled={!!download} title={row.path.join("/")}
                onClick={() => { if (offer) void navigate(offer, row.path); }}>{row.path.at(-1)} ›</button>
                : <span className="transfer-file-name" title={row.path.join("/")}>{row.path.at(-1)}</span>}
              <span className="transfer-file-size">{row.kind === "dir" ? t("transfer.folder") : size(row.size)}</span>
            </div>)}
            {current && rows.length > visibleRows && <button type="button" className="ghost-btn small" onClick={() => setVisibleRows((n) => n + 200)}>{t("transfer.showMore", {n: rows.length - visibleRows})}</button>}
          </div>
          <footer>
            <button type="button" className="primary-btn small" disabled={!current || !selected.length || !!download}
              onClick={() => { if (offer) void s.downloadRemoteFiles(selected.map((row) => row.path), offer); }}>
              {t(result?.state === "failed" || result?.state === "canceled" ? "transfer.retryDownload" : "session.download")} ({selected.length})
            </button>
            <button type="button" className="ghost-btn small" disabled={!offer || !!download} onClick={() => s.dismissRemoteFiles()}>{t("session.dismissOffer")}</button>
          </footer>
          <p className="transfer-center-hint">{t("transfer.receiveHint")}</p>
        </section>
      </div>
      <section className="transfer-center-tasks" aria-label={t("transfer.tasks")} aria-live="polite">
        <h3>{t("transfer.tasks")}</h3>
        {!local && s.localFileOffer && <div className="transfer-task"><span>{t("transfer.sendBatch", { n: s.localFileOffer.count })}</span><span>{t("transfer.waitPaste")}</span></div>}
        {local && <div className="transfer-task"><span>{t("transfer.sendBatch", { n: localItems.length })}</span><span>{t(localState === "offered" ? "transfer.waitPaste" : localState === "offering" ? "transfer.offering" : localState === "failed" ? "transfer.failedOffer" : "transfer.staged")}</span></div>}
        {download && <div className="transfer-task">
          <span>{t(download.canceling ? "session.cancelingTransfer" : "session.downloading", { pct: download.total ? Math.floor(download.done * 100 / download.total) : 0 })}</span>
          <progress max={Math.max(1, download.total)} {...download.total > 0 ? { value: download.done } : {}} />
          <span>{size(download.done)} / {size(download.total)}</span>
          <button type="button" className="ghost-btn small" disabled={download.canceling} onClick={() => s.cancelDownload()}>{t("confirm.cancel")}</button>
        </div>}
        {!download && result && <div className="transfer-task">
          <span title={result.names.join(" · ")} className="transfer-file-name">{result.names.join(" · ")}</span>
          <span>{t(result.state === "complete" ? "session.fileReceived" : result.state === "failed" ? "transfer.failedDownload" : "transfer.canceled")}</span>
        </div>}
        {!local && !s.localFileOffer && !download && !result && <p className="transfer-empty">{t("transfer.noTasks")}</p>}
      </section>
    </div>
  </div>;
}
