import type { CSSProperties } from "react";
import { Crossing } from "./crossing";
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

/**
 * 今 A friend, on something right now, the size of their portrait: the thing
 * itself sits on its corner (listening, the record turning with the album for
 * its label; watching, a small screen with the still and how far), and under
 * their name what it is. It opens the title; the phone draws the same
 * (apps/compose ui/FriendNow.kt).
 */
export function FriendNow({ activity: a, size = 64 }: { activity: FriendNowActivity; size?: number }) {
  const who = a.from.name.split(" ")[0] || a.from.username;
  const music = a.kind === "listening";
  const art = music ? a.cover : a.wide || a.cover;
  return <Crossing kind="kakejiku" href={a.href ?? `/account/people/${encodeURIComponent(a.from.username)}`}
    className={`k-now is-${music ? "music" : "watch"}`} style={{ "--now-size": `${size}px` } as CSSProperties}
    aria-label={`${who} is ${music ? "listening to" : "watching"} ${a.title}`}>
    <span className="k-now-face">
      <Portrait name={a.from.name} username={a.from.username} picture={a.from.picture} size={size} />
      {music
        ? <span className="k-now-record" aria-hidden="true"><span className="k-now-label" style={art ? { backgroundImage: `url("${art}")` } : undefined} /></span>
        : <span className="k-now-screen" aria-hidden="true">
            {art ? <img src={art} alt="" /> : null}
            <span className="k-now-scrub"><i style={{ width: `${Math.round((a.progress ?? 0) * 100)}%` }} /></span>
          </span>}
    </span>
    <span className="k-now-name">{who}</span>
    <span className="k-now-what"><span className="k-now-bars" aria-hidden="true"><i /><i /><i /></span><span>{a.title}</span></span>
  </Crossing>;
}
