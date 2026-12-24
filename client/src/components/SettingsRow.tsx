import type { ReactNode } from "react";

/** Shared settings row: consistent spacing, labels and controls in every group. */
export function Row({ title, desc, children, stack, className = "", labelFor, descId }: {
  title: ReactNode;
  desc?: ReactNode;
  children?: ReactNode;
  stack?: boolean;
  className?: string;
  labelFor?: string;
  descId?: string;
}) {
  return (
    <div className={["row", stack && "stack", className].filter(Boolean).join(" ")}>
      <div className="row-text">
        {labelFor ? <label className="row-title" htmlFor={labelFor}>{title}</label> : <div className="row-title">{title}</div>}
        {desc && <div className="row-desc" id={descId}>{desc}</div>}
      </div>
      {children && <div className="row-control">{children}</div>}
    </div>
  );
}
