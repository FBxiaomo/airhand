import { useEffect, useState } from "react";
import { fmtCode } from "../lib/devices";
import { useT } from "../lib/i18n";

/** 只在用户主动查看时显示。窗口失焦、换码或 30 秒后自动遮挡。 */
export function PairingCode({ value }: { value: string }) {
  const t = useT();
  const [visibleValue, setVisibleValue] = useState<string | null>(null);
  const revealed = visibleValue === value;
  useEffect(() => {
    if (!revealed) {
      setVisibleValue(null);
      return;
    }
    const hide = () => setVisibleValue(null);
    const timer = window.setTimeout(hide, 30000);
    window.addEventListener("blur", hide);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("blur", hide);
    };
  }, [revealed]);
  const action = t(revealed ? "host.hidePairing" : "host.showPairing");
  return <PairingCodeButton value={revealed ? fmtCode(value) : null} action={action}
    onClick={() => setVisibleValue(revealed ? null : value)} />;
}

/** Visual control shared by temporary and fixed codes. The caller owns reveal timing. */
export function PairingCodeButton({ value, action, masked = "••• •••", disabled, onClick }: {
  value: string | null;
  action: string;
  masked?: string;
  disabled?: boolean;
  onClick: () => void;
}) {
  const revealed = value !== null;
  return (
    <button type="button" className="pairing-code" title={action} disabled={disabled} onClick={onClick}>
      <span aria-hidden={!revealed}>{revealed ? value : masked}</span>
      <span className="visually-hidden">{action}</span>
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" aria-hidden>
        <path d="M2 12S5.5 5 12 5s10 7 10 7-3.5 7-10 7S2 12 2 12Z" />
        <circle cx="12" cy="12" r="3" />
        {revealed && <path d="M3 3l18 18" />}
      </svg>
    </button>
  );
}
