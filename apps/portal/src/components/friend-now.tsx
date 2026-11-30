import { Crossing } from "./crossing";
import type { CSSProperties } from "react";
import { cx } from "@kimono/ui";
import { Portrait } from "./portrait";
import "./friend-now.css";

/** What a friend is on right now, as lib/friends activityOf (and /api/v1/friends/activity) give it. */
export type FriendNowActivity = {
  kind: string; app: string; title: string; subtitle: string | null; cover: string | null; href: string | null;
  progress?: number | null; label?: string | null; live?: boolean; wide?: string | null;
  from: { username: string; name: string; picture: string | null };
};

/** Whether a friend's activity is on right now, so their portrait shows it. */
export const isLiveNow = (a: Pick<FriendNowActivity, "kind" | "live">) => Boolean(a.live) && (a.kind === "listening" || a.kind === "watching");

/** An activity as what its face shows. */
export const onNowOf = (a: FriendNowActivity): OnNow | null => isLiveNow(a)
  ? { kind: a.kind as OnNow["kind"], art: a.kind === "listening" ? a.cover : a.wide || a.cover, progress: a.progress } : null;

/** What a face shows on its corner while they're on something: the record (the album for its label) or a screen (the still, how far). */
export type OnNow = { kind: "listening" | "watching"; art: string | null; progress?: number | null };

/**
 * 今 A friend's face in a friends list: their portrait (components/portrait),
 * and while they're on something, a moss ring in place of the ink frame and
 * the thing itself on its corner (the record turning, or a small screen with
 * the still and how far). Only friends lists show it; everywhere else a face
 * is just a Portrait. The phone draws the same (apps/compose ui/FriendNow.kt).
 */
export function FriendFace({ person, now, size = 64, className }: { person: { username: string; name?: string | null; picture?: string | null }; now?: OnNow | null; size?: number; className?: string }) {
  if (!now) return <Portrait name={person.name} username={person.username} picture={person.picture} size={size} className={className} />;
  return <span className={cx("k-now-face is-on", className)} style={{ "--now-size": `${size}px` } as CSSProperties}>
    <Portrait name={person.name} username={person.username} picture={person.picture} size={size} frame={false} />
    {now.kind === "listening"
      ? <span className="k-now-record" aria-hidden="true"><span className="k-now-label" style={now.art ? { backgroundImage: `url("${now.art}")` } : undefined} /></span>
      : <span className="k-now-screen" aria-hidden="true">
          {/* eslint-disable-next-line @next/next/no-img-element -- the title's still, served by the Portal */}
          {now.art ? <img src={now.art} alt="" /> : null}
          <span className="k-now-scrub"><i style={{ width: `${Math.round((now.progress ?? 0) * 100)}%` }} /></span>
        </span>}
  </span>;
}

/** The little bars and the title, under a name (with a face that has `now`, components/portrait). */
export function NowLine({ title }: { title: string }) {
  return <span className="k-now-what"><span className="k-now-bars" aria-hidden="true"><i /><i /><i /></span><span>{title}</span></span>;
}

/** A friend on something right now, as a tile the size of a portrait tile: their face, their name, what it is. It opens the title. */
export function FriendNow({ activity: a, size = 64 }: { activity: FriendNowActivity; size?: number }) {
  const who = a.from.name.split(" ")[0] || a.from.username;
  const music = a.kind === "listening";
  return <Crossing kind="kakejiku" href={a.href ?? `/account/people/${encodeURIComponent(a.from.username)}`} className="k-now"
    aria-label={`${who} is ${music ? "listening to" : "watching"} ${a.title}`}>
    <FriendFace person={a.from} now={onNowOf(a)} size={size} />
    <span className="k-now-name">{who}</span>
    <NowLine title={a.title} />
  </Crossing>;
}
