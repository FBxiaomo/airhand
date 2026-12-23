import { useEffect, useRef, useState } from "react";
import { api, type HostState, type PairingMode } from "../lib/api";
import { validCustomPairing } from "../lib/connection-form";
import { useT } from "../lib/i18n";

/** Fixed-code contents are loaded only on an explicit local reveal and never put in the shared store. */
export function PairingPolicy({ host }: { host: HostState }) {
  const t = useT();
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
  if (remotelyControlled) return <p className="field-hint">{t("security.pairingRemoteLock")}</p>;
  return (
    <div className="form" aria-label={t("security.pairingMode")}>
      <div className="field">
        <label className="field-label" htmlFor="pairing-mode">{t("security.pairingMode")}</label>
        <select className="text-input" id="pairing-mode" value={mode} disabled={busy}
          onChange={(e) => { setMode(e.currentTarget.value as PairingMode); setCustom(""); setConfirm(""); hide(); }}>
          <option value="temporary">{t("security.pairingTemporary")}</option>
          <option value="custom">{t("security.pairingCustom")}</option>
          <option value="both">{t("security.pairingBoth")}</option>
        </select>
        <p className="field-hint">{t("security.pairingPolicyHint")}</p>
      </div>
      {fixed && <>
        <div className="field">
          <label className="field-label" htmlFor="custom-pairing">{t("security.customCode")}</label>
          <input id="custom-pairing" aria-invalid={!!custom && !validCustomPairing(custom)}
            type="password" className="text-input" autoComplete="new-password" autoCapitalize="characters" maxLength={16}
            value={custom} disabled={busy} placeholder={host.hasCustomPairing ? "••••••••" : ""}
            onChange={(e) => setCustom(e.currentTarget.value.toUpperCase())} />
          <p className="field-hint">{t("security.customCodeHint")}</p>
        </div>
        {!!custom && <div className="field">
          <label className="field-label" htmlFor="confirm-custom-pairing">{t("security.confirmCustomCode")}</label>
          <input id="confirm-custom-pairing" aria-invalid={!!confirm && confirm !== custom}
            type="password" className="text-input" autoComplete="new-password" autoCapitalize="characters"
            maxLength={16} disabled={busy} value={confirm} onChange={(e) => setConfirm(e.currentTarget.value.toUpperCase())} />
        </div>}
        {host.hasCustomPairing && !host.pairingLocked && <div className="form-actions">
          <button className="ghost-btn small" type="button" disabled={busy} onClick={() => void reveal()}>
            {t(revealed ? "host.hidePairing" : "host.showPairing")}
          </button>
          {revealed && <span className="mono" aria-live="polite">{revealed}</span>}
        </div>}
      </>}
      <div className="form-actions">
        <button type="button" className="primary-btn small" disabled={busy || !valid || !changed} onClick={() => void save()}>
          {t("security.savePairingPolicy")}
        </button>
      </div>
      {error && <p className="field-error" role="alert">{t("security.pairingPolicyError")}</p>}
    </div>
  );
}
