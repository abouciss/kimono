"use client";

import { useState, type CSSProperties } from "react";
import { initialOf } from "@kimono/account";
import { cx, InkPortraitFrame } from "@kimono/ui";

/** Each person's own colour, the same everywhere (Watch's profile tiles wear it). */
const tints = ["#7E3448", "#3E5236", "#5B3F45", "#8A5A2B", "#3F4A5B", "#5A4A2B"];
export const tintOf = (username: string) => tints[[...username].reduce((h, c) => (h * 31 + c.charCodeAt(0)) >>> 0, 7) % tints.length];

/**
 * 肖 A person, the same in every app: their picture, or the first letter of
 * their name in ink when they have none (or it won't load), drawn by Kimono
 * rather than taken from the identity provider. From 24px up it sits in its
 * ink-and-wash frame, a heavier ring the smaller it is; `frame={false}` only
 * where the face fills something of its own (a profile tile). Just the face:
 * what a friend is on shows only in friends lists (components/friend-now
 * FriendFace). The phone draws the same (apps/compose ui/Portrait.kt).
 */
export function Portrait({ name, username, picture, size = 34, frame = size >= 24, title, className }: {
  name?: string | null;
  username?: string | null;
  picture?: string | null;
  size?: number;
  frame?: boolean;
  title?: string;
  className?: string;
}) {
  const [broken, setBroken] = useState<string | null>(null);
  const framed = frame;
  /* `size` is the whole face: framed, the picture sits inside the ring at 84%. */
  const inner = framed ? Math.round(size * .84) : size;
  const style = { "--portrait-size": `${inner}px` } as CSSProperties;
  const label = name?.trim() || username || "Someone";
  const face = picture && broken !== picture
    // eslint-disable-next-line @next/next/no-img-element -- a 512px square served by the Portal itself
    ? <img className={cx("portrait", !framed && className)} style={style} src={picture} alt={label} title={title} data-name={label} width={inner} height={inner} onError={() => setBroken(picture)} />
    : <span className={cx("portrait portrait-initial", !framed && className)} style={style} role="img" aria-label={label} title={title} data-name={label}>{initialOf(name, username)}</span>;
  if (!framed) return face;
  return <span className={cx("portrait-frame", className)} style={{ width: size, height: size }}>
    <InkPortraitFrame seed={username || label} weight={size < 30 ? 6 : size < 48 ? 5 : size < 80 ? 4 : 3}>{face}</InkPortraitFrame>
  </span>;
}
