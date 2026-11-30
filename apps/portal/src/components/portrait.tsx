"use client";

import { useState, type CSSProperties, type ReactNode } from "react";
import { initialOf } from "@kimono/account";
import { cx, InkPortraitFrame } from "@kimono/ui";
import "./friend-now.css";

/** Each person's own colour, the same everywhere (Watch's profile tiles wear it). */
const tints = ["#7E3448", "#3E5236", "#5B3F45", "#8A5A2B", "#3F4A5B", "#5A4A2B"];
export const tintOf = (username: string) => tints[[...username].reduce((h, c) => (h * 31 + c.charCodeAt(0)) >>> 0, 7) % tints.length];

/** What a face shows on its corner while they're on something: the record (the album for its label) or a screen (the still, how far). */
export type OnNow = { kind: "listening" | "watching"; art: string | null; progress?: number | null };

/**
 * 肖 A person, the same in every app: their picture, or the first letter of
 * their name in ink when they have none (or it won't load), drawn by Kimono
 * rather than taken from the identity provider. From 24px up it sits in its
 * ink-and-wash frame, a heavier ring the smaller it is; `frame={false}` only
 * where the face fills something of its own (a profile tile). While they're
 * on something (`now`), a moss ring takes the frame's place and the thing
 * itself sits on its corner. The phone draws the same (apps/compose ui/Portrait.kt).
 */
export function Portrait({ name, username, picture, size = 34, frame = size >= 24, now, title, className }: {
  name?: string | null;
  username?: string | null;
  picture?: string | null;
  size?: number;
  frame?: boolean;
  now?: OnNow | null;
  title?: string;
  className?: string;
}) {
  const [broken, setBroken] = useState<string | null>(null);
  const framed = frame && !now;
  /* `size` is the whole face: framed, the picture sits inside the ring at 84%. */
  const inner = framed ? Math.round(size * .84) : size;
  const style = { "--portrait-size": `${inner}px` } as CSSProperties;
  const label = name?.trim() || username || "Someone";
  const face = picture && broken !== picture
    // eslint-disable-next-line @next/next/no-img-element -- a 512px square served by the Portal itself
    ? <img className={cx("portrait", !framed && !now && className)} style={style} src={picture} alt={label} title={title} data-name={label} width={inner} height={inner} onError={() => setBroken(picture)} />
    : <span className={cx("portrait portrait-initial", !framed && !now && className)} style={style} role="img" aria-label={label} title={title} data-name={label}>{initialOf(name, username)}</span>;
  if (now) return <span className={cx("k-now-face is-on", className)} style={{ "--now-size": `${size}px` } as CSSProperties}>{face}<OnNowMark now={now} /></span>;
  if (!framed) return face;
  return <span className={cx("portrait-frame", className)} style={{ width: size, height: size }}>
    <InkPortraitFrame seed={username || label} weight={size < 30 ? 6 : size < 48 ? 5 : size < 80 ? 4 : 3}>{face}</InkPortraitFrame>
  </span>;
}

/** The thing on a face's corner. */
function OnNowMark({ now }: { now: OnNow }): ReactNode {
  return now.kind === "listening"
    ? <span className="k-now-record" aria-hidden="true"><span className="k-now-label" style={now.art ? { backgroundImage: `url("${now.art}")` } : undefined} /></span>
    : <span className="k-now-screen" aria-hidden="true">
        {/* eslint-disable-next-line @next/next/no-img-element -- the title's still, served by the Portal */}
        {now.art ? <img src={now.art} alt="" /> : null}
        <span className="k-now-scrub"><i style={{ width: `${Math.round((now.progress ?? 0) * 100)}%` }} /></span>
      </span>;
}
