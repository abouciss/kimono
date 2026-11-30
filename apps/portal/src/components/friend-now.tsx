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

/** Whether a friend's activity is on right now, so it's worth a card of its own. */
export const isLiveNow = (a: Pick<FriendNowActivity, "kind" | "live">) => Boolean(a.live) && (a.kind === "listening" || a.kind === "watching");

/**
 * 今 A friend, on something right now: the thing itself beside their name.
 * Listening, the record slides out of its sleeve and turns over a wash of the
 * cover's colours; watching, a small screen holds the show's still with how
 * far they are. Their portrait opens their profile, the rest the title.
 * The phone draws the same card (apps/compose ui/FriendNow.kt).
 */
export function FriendNow({ activity: a }: { activity: FriendNowActivity }) {
  const who = a.from.name.split(" ")[0] || a.from.username;
  const profile = `/account/people/${encodeURIComponent(a.from.username)}`;
  const music = a.kind === "listening";
  const art = music ? a.cover : a.wide || a.cover;
  return <div className={`k-now is-${music ? "music" : "watch"}`} style={art ? { "--now-art": `url("${art}")` } as CSSProperties : undefined}>
    {music && art ? <span className="k-now-wash" aria-hidden="true" /> : null}
    <Crossing kind="kakejiku" href={a.href ?? profile} className="k-now-link" aria-label={`${who} is ${music ? "listening to" : "watching"} ${a.title}`}>
      {music
        ? <span className="k-now-sleeve" aria-hidden="true">
            <span className="k-now-record"><span className="k-now-label" /></span>
            <span className="k-now-cover">{a.cover ? <img src={a.cover} alt="" /> : null}</span>
          </span>
        : <span className="k-now-screen" aria-hidden="true">
            {art ? <img src={art} alt="" /> : null}
            <span className="k-now-scrub"><i style={{ width: `${Math.round((a.progress ?? 0) * 100)}%` }} /></span>
          </span>}
      <span className="k-now-words">
        <small><span className="k-now-bars" aria-hidden="true"><i /><i /><i /></span>{who} · {music ? "Listening" : "Watching"}</small>
        <b>{a.title}</b>
        {(music ? a.subtitle : a.label) ? <em>{music ? a.subtitle : a.label}</em> : null}
      </span>
    </Crossing>
    <Crossing kind="kakejiku" href={profile} className="k-now-face" aria-label={a.from.name || a.from.username}>
      <Portrait name={a.from.name} username={a.from.username} picture={a.from.picture} size={26} />
    </Crossing>
  </div>;
}
