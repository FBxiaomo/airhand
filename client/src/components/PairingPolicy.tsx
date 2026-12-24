import { useEffect, useId, useRef, useState } from "react";
import { api, type HostState, type PairingMode } from "../lib/api";
import { validCustomPairing } from "../lib/connection-form";
import { useT } from "../lib/i18n";
import { GlassSelect } from "./LiquidGlass";
import { IconKey, IconCheck } from "./Icons";
import { Row } from "./SettingsRow";
import { PairingCodeButton } from "./PairingCode";

/** Fixed-code contents are loaded only on an explicit local reveal and never put in the shared store. */
export function PairingPolicy({ host }: { host: HostState }) {
  const t = useT();
  const id = useId();
  const modeId = id + "-mode";
  const customId = id + "-custom";
  const confirmId = id + "-confirm";
  const settings = api.host;
  const active = host.pairingMode ?? "temporary";
  const remotelyControlled = host.controllers.length > 0;
  const [mode, setMode] = useState<PairingMode>(active);
  const [custom, setCustom] = useState("");
  const [confirm, setConfirm] = useState("");
  const [revealed, setRevealed] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const token = useRef(0);
  const timer = useRef<number | null>(null);

  const hide = () => {
    token.current += 1;
    if (timer.current !== null) window.clearTimeout(timer.current);
    timer.current = null;
    setRevealed(null);
  };
  useEffect(() => {
    setMode(active);
    setCustom("");
    setConfirm("");
    hide();
  }, [active, host.hasCustomPairing, host.pairingLocked, remotelyControlled]);
  useEffect(() => {
    window.addEventListener("blur", hide);
    return () => {
      token.current += 1;
      if (timer.current !== null) window.clearTimeout(timer.current);
      window.removeEventListener("blur", hide);
    };
  }, []);

  const fixed = mode !== "temporary";
  const valid = !fixed || (custom ? validCustomPairing(custom) && custom === confirm : !!host.hasCustomPairing);
  const changed = mode !== active || !!custom;
  const save = async () => {
    if (!settings || !valid || !changed || busy || remotelyControlled) return;
    hide();
    setBusy(true);
    setError(false);
    try {
      await settings.setPairingPolicy(mode, fixed && custom ? custom : null);
      setCustom("");
      setConfirm("");
    } catch {
      setError(true);
    } finally {
      setBusy(false);
    }
  };
  const reveal = async () => {
    if (!settings || busy || host.pairingLocked || remotelyControlled) return;
    if (revealed) { hide(); return; }
    const nonce = ++token.current;
    setError(false);
    try {
      const value = await settings.revealCustomPairing();
      if (nonce !== token.current || !document.hasFocus()) return;
      if (!value) { setError(true); return; }
      setRevealed(value);
      timer.current = window.setTimeout(hide, 30000);
    } catch {
      if (nonce === token.current) setError(true);
    }
  };
  if (!host.customPairingSupported || !settings) return null;
  if (remotelyControlled) {
    return <Row title={t("security.pairingMode")} desc={t("security.pairingRemoteLock")} />;
  }
  const saveButton = (
    <button type="button" className="primary-btn small" disabled={busy || !valid || !changed}
      aria-busy={busy} onClick={() => void save()}>
      <IconCheck size={14} /> {t("security.savePairingPolicy")}
    </button>
  );
  const errorText = error ? <span className="field-error" role="alert">{t("security.pairingPolicyError")}</span> : null;
  return (
    <>
      <Row title={t("security.pairingMode")} labelFor={modeId} descId={modeId + "-hint"}
        desc={<>{t("security.pairingPolicyHint")}{!fixed && errorText && <><br />{errorText}</>}</>}
        className="pairing-policy-options">
        <GlassSelect icon={IconKey} id={modeId} name="pairingMode" value={mode} disabled={busy}
          aria-describedby={modeId + "-hint"}
          onChange={(e) => { setMode(e.currentTarget.value as PairingMode); setCustom(""); setConfirm(""); setError(false); hide(); }}>
          <option value="temporary">{t("security.pairingTemporary")}</option>
          <option value="custom">{t("security.pairingCustom")}</option>
          <option value="both">{t("security.pairingBoth")}</option>
        </GlassSelect>
        {!fixed && saveButton}
      </Row>
      {fixed && <div className="row stack pairing-policy-edit" aria-label={t("security.customCode")}>
        <div className="row-text">
          <label className="row-title" htmlFor={customId}>{t("security.customCode")}</label>
          <div className="row-desc" id={customId + "-hint"}>{t("security.customCodeHint")}</div>
        </div>
        <div className="form">
          <input id={customId} aria-invalid={!!custom && !validCustomPairing(custom)}
            aria-describedby={customId + "-hint"} type="password" className="text-input"
            autoComplete="new-password" autoCapitalize="characters" maxLength={16} spellCheck={false}
            value={custom} disabled={busy} placeholder={host.hasCustomPairing ? "••••••••" : ""}
            onChange={(e) => { setCustom(e.currentTarget.value.toUpperCase()); setError(false); hide(); }} />
          {!!custom && <div className="field">
            <label className="field-label" htmlFor={confirmId}>{t("security.confirmCustomCode")}</label>
            <input id={confirmId} aria-invalid={!!confirm && confirm !== custom}
              type="password" className="text-input" autoComplete="new-password" autoCapitalize="characters"
              maxLength={16} disabled={busy} value={confirm} spellCheck={false}
              onChange={(e) => setConfirm(e.currentTarget.value.toUpperCase())} />
          </div>}
          <div className="form-actions pairing-policy-actions">
            {host.hasCustomPairing && !host.pairingLocked && <PairingCodeButton value={revealed}
              action={t(revealed ? "host.hidePairing" : "host.showPairing")}
              masked="•••• ••••" disabled={busy} onClick={() => void reveal()} />}
            <div className="pairing-policy-save">{saveButton}</div>
          </div>
          {errorText}
        </div>
      </div>}
    </>
  );
}
