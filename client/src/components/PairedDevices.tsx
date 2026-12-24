import { useEffect, useId, useRef, useState } from "react";
import { api, type HostState, type PairedDevice } from "../lib/api";
import { useLang, useT } from "../lib/i18n";
import { store } from "../lib/store";
import { IconChevron, IconMonitor, IconTrash } from "./Icons";
import { Row } from "./SettingsRow";
import "./paired-devices.css";

export function PairedDevices({ host }: { host: HostState }) {
  const t = useT();
  const lang = useLang();
  const listId = useId();
  const dialog = useRef<HTMLDialogElement>(null);
  const [expanded, setExpanded] = useState(false);
  const [selected, setSelected] = useState<PairedDevice | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const devices = host.pairedDevices;
  const available = Array.isArray(devices);
  useEffect(() => {
    if (selected && !dialog.current?.open) dialog.current?.showModal();
    else if (!selected && dialog.current?.open) dialog.current.close();
  }, [selected]);

  const select = (device: PairedDevice) => {
    setFailed(false);
    setSelected(device);
  };
  const remove = async () => {
    if (!selected || busy || !api.host || !devices?.some(d => d.key === selected.key && d.since === selected.since)) return;
    setBusy(true);
    setFailed(false);
    try {
      await api.host.forgetPairedDevice(selected.key, selected.since);
      setSelected(null);
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  };
  const current = selected && devices?.some(d => d.key === selected.key && d.since === selected.since);
  const formatDate = (since: number) => {
    const d = new Date(since);
    return since > 0 && Number.isFinite(d.getTime()) ? new Intl.DateTimeFormat(lang === "zh" ? "zh-CN" : "en", { dateStyle: "medium", timeStyle: "short" }).format(d) : t("security.pairedUnknownTime");
  };
  return <>
    <Row title={t("security.paired")} desc={host.paired > 0 ? t("security.pairedCount", { n: host.paired }) : t("security.pairedNone")} className="paired-devices-summary">
      {available && <button type="button" className="ghost-btn small paired-devices-expand" aria-expanded={expanded} aria-controls={listId}
        onClick={() => setExpanded(v => !v)}>{t(expanded ? "security.pairedCollapse" : "security.pairedView")}<IconChevron size={14} /></button>}
      <button type="button" className="danger-ghost small" disabled={host.paired === 0}
        onClick={() => store.setConfirm({ kind: "forgetPaired", n: host.paired })}>{t("security.forget")}</button>
    </Row>
    {available && expanded && <div className="row stack paired-devices-list" id={listId}>
      {devices.length === 0 ? <div className="row-desc">{t("security.pairedNone")}</div> :
        <ul className="paired-device-items" aria-label={t("security.paired")}>
          {[...devices].sort((a,b) => b.since - a.since).map(d => <li className="paired-device" key={d.key}>
            <span className="paired-device-icon" aria-hidden="true"><IconMonitor size={20} /></span>
            <div className="paired-device-content">
              <div className="row-title paired-device-name">{d.name || t("security.pairedUnnamed")}</div>
              <div className="row-desc">{t("security.pairedSince", { date: formatDate(d.since) })}<span className="paired-device-id"> · ID {d.key.slice(-8).toUpperCase()}</span></div>
            </div>
            <button type="button" className="danger-ghost small" aria-label={t("security.pairedRemoveLabel", { name: d.name || t("security.pairedUnnamed") })} onClick={() => select(d)}>
              <IconTrash size={14} />{t("security.pairedRemove")}
            </button>
          </li>)}
        </ul>}
    </div>}
    <dialog ref={dialog} className="dialog paired-device-dialog" aria-labelledby={listId + "-title"} aria-describedby={listId + "-body"}
      onCancel={e => { if (busy) e.preventDefault(); }}
      onClose={() => { if (!busy) setSelected(null); }} data-tauri-drag-region="false">
      {selected && <>
        <div className="dialog-icon danger"><IconTrash size={20} /></div>
        <h1 id={listId + "-title"} className="dialog-title">{t("security.pairedRemoveTitle")}</h1>
        <p id={listId + "-body"} className="dialog-body">{t("security.pairedRemoveBody", { name: selected.name || t("security.pairedUnnamed") })}</p>
        <div className="row-desc">ID {selected.key.slice(-8).toUpperCase()} · {formatDate(selected.since)}</div>
        {(!current || failed) && <p className="field-error" role="alert">{t(!current ? "security.pairedChanged" : "security.pairedRemoveError")}</p>}
        <div className="dialog-actions">
          <button type="button" className="ghost-btn" autoFocus disabled={busy} onClick={() => setSelected(null)}>{t("confirm.cancel")}</button>
          <button type="button" className="danger-btn" disabled={busy || !current} aria-busy={busy} onClick={() => void remove()}>{t("security.pairedRemove")}</button>
        </div>
      </>}
    </dialog>
  </>;
}
