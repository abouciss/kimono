import { Crossing } from "./crossing";
import { Portrait, type OnNow } from "./portrait";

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

export type { OnNow };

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
    <Portrait name={a.from.name} username={a.from.username} picture={a.from.picture} now={onNowOf(a)} size={size} frame={false} />
    <span className="k-now-name">{who}</span>
    <NowLine title={a.title} />
  </Crossing>;
}
