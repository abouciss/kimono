"use client";

import { useEffect, useId, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { blotPath, inkFilters, inkRandom, InkBlot } from "@kimono/ui";
import { LineIcon, type LineIconName } from "./line-icon";
import { useAppTint } from "./app-tint";

function seedOf(text: string) {
  let hash = 2166136261;
  for (let i = 0; i < text.length; i++) { hash ^= text.charCodeAt(i); hash = Math.imul(hash, 16777619); }
  return hash >>> 0;
}

/**
 * 墨 Kimono's dialog on the web, as on the phone (InkDialog.kt): a sheet of
 * paper with a wash of colour bled in from its top corner, the subject's mark
 * in its own puddle, a Mincho title, and its seals along the foot.
 */
export function InkSheet({ title, icon, tint: given, onClose, actions, children, className }: {
  title: string;
  icon?: LineIconName;
  /** The wash and the mark's colour: the app's own, unless one is given. */
  tint?: string;
  className?: string;
  onClose: () => void;
  actions?: ReactNode;
  children: ReactNode;
}) {
  const app = useAppTint();
  const tint = given ?? app;
  const unique = useId().replaceAll(":", "");
  const random = inkRandom(seedOf(`bleed:${title}`));
  useEffect(() => {
    const key = (e: KeyboardEvent) => { if (e.key === "Escape") onClose(); };
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  }, [onClose]);
  /* The wash is the tint bled into the sheet's own paper, so it reads by day and by night. */
  const bleed = `<defs>${inkFilters(unique, 13)}</defs>`
    + `<path d="${blotPath(random, 22, 20, 30)}" style="fill: color-mix(in srgb, ${tint} 10%, var(--sc-low))" filter="url(#ink-wash-${unique})"></path>`
    + `<path d="${blotPath(random, 14, 12, 19)}" style="fill: color-mix(in srgb, ${tint} 16%, var(--sc-low))" filter="url(#ink-wash-${unique})" opacity=".8"></path>`;
  /* On the page's own top layer: opened from inside a row, it was drawn under the rows after it. */
  const sheet = <div className="scrim open ink-scrim" onMouseDown={(e) => { if (e.target === e.currentTarget) onClose(); }}>
    <div className={["sheet ink-sheet", className].filter(Boolean).join(" ")} role="dialog" aria-modal="true" aria-label={title}>
      <svg className="ink-sheet-bleed" viewBox="0 0 100 100" aria-hidden="true" dangerouslySetInnerHTML={{ __html: bleed }} />
      <span className="handle" />
      <div className="ink-sheet-head">
        {icon ? <InkBlot tint={tint} seed={`head:${title}`}><LineIcon name={icon} /></InkBlot> : null}
        <h3>{title}</h3>
        <button type="button" className="ink-sheet-x" aria-label="Close" onClick={onClose}><LineIcon name="close" /></button>
      </div>
      <div className="ink-sheet-body">{children}</div>
      {actions ? <div className="ink-sheet-actions">{actions}</div> : null}
    </div>
  </div>;
  /* Into the app's own frame where there is one, so the sheet wears the app's colour. */
  return typeof document === "undefined" ? sheet : createPortal(sheet, document.querySelector(".app-frame") ?? document.body);
}
