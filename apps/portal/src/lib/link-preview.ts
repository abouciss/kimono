import type { AppIdentity } from "@kimono/ui";
import { identityOf, ownApp } from "./kimono-apps";
import { getPlatformSettings, type PlatformSettings } from "./settings";

/*
 * What a Kimono link shows where it's pasted (Discord, iMessage, Slack…): a
 * card in the app's own accent, with the cover and name of what it opens when
 * that's catalog data anyone could look up (a song, an album, a film, a book).
 * Anything of someone's own (a note, a file, a chat, a private playlist) shows
 * only the app. The link bots never sign in, so src/proxy.ts sends them here.
 */

type Preview = { site: string; accent: string; title: string; description: string; image: string | null; wide?: boolean; type?: string };

const DEFAULT_ACCENT = "#9d5b4a";
const clip = (text: string, n = 220) => { const t = text.replace(/\s+/g, " ").trim(); return t.length > n ? `${t.slice(0, n - 1).trimEnd()}…` : t; };
const list = (names: string[]) => names.length <= 2 ? names.join(" & ") : `${names.slice(0, -1).join(", ")} & ${names.at(-1)}`;
const minutes = (s: number) => `${Math.floor(s / 60)}:${String(Math.round(s % 60)).padStart(2, "0")}`;
/* Lookups go out to Deezer, TMDB and the book catalogs: a card that waits too long is no card at all. */
const inTime = <T,>(work: Promise<T>, ms = 4000) => Promise.race([work.catch(() => null), new Promise<null>((done) => setTimeout(() => done(null), ms))]);
const tmdbImage = (path: string | null | undefined, size: string) => !path ? null : /^https?:/.test(path) ? path : `https://image.tmdb.org/t/p/${size}${path}`;

type AppKey = "music" | "watch" | "books" | "notes" | "drive" | "ai" | "times" | "vpn";
const appOfPath: Record<string, AppKey> = { music: "music", watch: "watch", books: "books", notes: "notes", drive: "drive", code: "ai", times: "times", prayer: "times", vpn: "vpn" };
const iconName: Partial<Record<AppKey, string>> = { music: "music", watch: "watch", books: "books", notes: "notes", drive: "drive", ai: "ai", vpn: "vpn" };
const taglines: Record<AppKey, string> = {
  music: "Listen on Kimono Music.",
  watch: "Watch on Kimono Watch.",
  books: "Read on Kimono Books.",
  notes: "A note on Kimono Notes.",
  drive: "Shared on Kimono Drive.",
  ai: "A chat on Kimono AI.",
  times: "Prayer times on Kimono.",
  vpn: "Kimono VPN.",
};

async function identity(app: AppKey, settings: PlatformSettings): Promise<AppIdentity | undefined> {
  switch (app) {
    case "music": return (await import("./music/config")).musicIdentity(settings);
    case "watch": return (await import("./watch/config")).watchIdentity(settings);
    case "books": return (await import("./books/config")).booksIdentity(settings);
    case "notes": return (await import("./notes/config")).notesIdentity(settings);
    case "drive": return (await import("./drive/config")).driveIdentity(settings);
    case "ai": return (await import("./code/config")).codeIdentity(settings);
    case "times": return (await import("./prayer/config")).prayerIdentity(settings);
    case "vpn": return identityOf(ownApp("kimono-vpn"));
  }
}

export async function previewOf(pathname: string, search: URLSearchParams, origin: string): Promise<Preview> {
  const settings = await getPlatformSettings();
  const parts = pathname.split("/").filter(Boolean).map((p) => { try { return decodeURIComponent(p); } catch { return p; } });
  const app = appOfPath[parts[0] ?? ""];
  const home: Preview = { site: "Kimono", accent: settings.brand?.colors?.[0] ?? DEFAULT_ACCENT, title: "Kimono", description: "One private place for your household.", image: null };
  if (!app) return home;
  const id = await identity(app, settings).catch(() => undefined);
  const site = id ? `Kimono ${id.name}` : "Kimono";
  const icon = iconName[app] ? `${origin}/app-icon/${iconName[app]}/180.png` : null;
  const base: Preview = { site, accent: id?.accent ?? home.accent, title: site, description: taglines[app], image: icon };
  const found = await inTime(detail(app, parts.slice(1), search, settings), 4500).catch(() => null);
  return found ? { ...base, ...found, image: found.image ?? icon } : base;
}

/** The thing itself, when it's something anyone could look up; null keeps the app's own card. */
async function detail(app: AppKey, rest: string[], search: URLSearchParams, settings: PlatformSettings): Promise<Partial<Preview> | null> {
  if (app === "music") {
    const music = await import("./music");
    const { musicConfig } = await import("./music/config");
    if (!musicConfig(settings).enabled) return null;
    const [kind, id] = rest;
    if (kind === "song" && id && /^(\d{1,20}|yt-[A-Za-z0-9_-]{11})$/.test(id)) {
      const t = await music.getTrack(id.startsWith("yt-") ? `yt:${id.slice(3)}` : `dz:${id}`);
      if (!t) return null;
      const by = list(t.artists.map((a) => a.name));
      return { title: t.title, description: [by, t.album?.title, t.duration ? minutes(t.duration) : null].filter(Boolean).join(" · "), image: t.album?.cover ?? null, type: "music.song" };
    }
    if (kind === "album" && id && /^\d{1,20}$/.test(id)) {
      const a = await music.getAlbum(`dz:${id}`);
      if (!a) return null;
      const kindName = { album: "Album", single: "Single", ep: "EP", compile: "Compilation" }[a.kind];
      return { title: a.title, description: [a.artist?.name, kindName, a.year, a.tracks?.length ? `${a.tracks.length} ${a.tracks.length === 1 ? "song" : "songs"}` : null].filter(Boolean).join(" · "), image: a.cover, type: "music.album" };
    }
    if (kind === "artist" && id && /^\d{1,20}$/.test(id)) {
      const page = await music.getArtist(musicConfig(settings), `dz:${id}`);
      if (!page) return null;
      const a = page.artist;
      return { title: a.name, description: ["Artist", a.tags.slice(0, 3).join(", ") || null, a.fans ? `${a.fans.toLocaleString("en")} fans` : null].filter(Boolean).join(" · "), image: a.picture, type: "music.musician" };
    }
    if (kind === "playlist" && id && /^[\w-]{1,64}$/.test(id)) {
      /* Only one its owner shows to friends: a private playlist's name stays private. */
      const row = music.playlistRow(id);
      if (!row || row.public !== 1) return { title: "A playlist", description: "Listen on Kimono Music." };
      const view = music.playlistView(row, row.username);
      const covers = view.tracks.map((t) => t.album?.cover).filter((c): c is string => Boolean(c));
      return { title: view.name, description: `Playlist · ${view.tracks.length} ${view.tracks.length === 1 ? "song" : "songs"}`, image: covers[0] ?? null, type: "music.playlist" };
    }
    if (kind === "party") return { title: "Listen together", description: "Join in on Kimono Music." };
    return null;
  }
  if (app === "watch") {
    if (search.get("party")) return { title: "Watch together", description: "Join in on Kimono Watch." };
    if (rest[0] !== "title" || !rest[1]) return null;
    const { watchConfig } = await import("./watch/config");
    const cfg = watchConfig(settings);
    if (!cfg.enabled) return null;
    const { ensureTitle } = await import("./watch");
    const t = await ensureTitle(cfg, rest[1]);
    const ep = /^s(\d+)e(\d+)$/i.exec(rest[2] ?? "");
    const what = [ep ? `S${ep[1]}:E${ep[2]}` : null, t.year, t.kind === "movie" ? "Film" : t.kind === "series" ? "Series" : null].filter(Boolean).join(" · ");
    const wide = tmdbImage(t.backdrop, "w1280");
    return { title: t.name, description: clip([what, t.overview].filter(Boolean).join(" — ")), image: wide ?? tmdbImage(t.poster, "w500"), wide: Boolean(wide), type: t.kind === "movie" ? "video.movie" : "video.tv_show" };
  }
  if (app === "books") {
    if (rest[0] !== "book" || !rest[1]) return null;
    const { booksConfig } = await import("./books/config");
    if (!booksConfig(settings).enabled) return null;
    const { bookPage, booksSettings } = await import("./books");
    const { book } = await bookPage(await booksSettings(), rest[1]);
    return { title: book.title, description: clip([list(book.authors), book.year, book.description].filter(Boolean).join(" · ")), image: book.cover, type: "book" };
  }
  return null;
}

const escape = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

/** The page a link bot reads: only the tags, and a line for anything that shows the body. */
export function previewHtml(p: Preview, url: string) {
  const tags: [string, string, string][] = [
    ["property", "og:site_name", p.site],
    ["property", "og:title", p.title],
    ["property", "og:description", p.description],
    ["property", "og:url", url],
    ["property", "og:type", p.type ?? "website"],
    ["name", "theme-color", p.accent],
    ["name", "twitter:card", p.wide ? "summary_large_image" : "summary"],
    ["name", "twitter:title", p.title],
    ["name", "twitter:description", p.description],
    ["name", "description", p.description],
    ["name", "robots", "noindex"],
  ];
  if (p.image) tags.push(["property", "og:image", p.image], ["name", "twitter:image", p.image]);
  const meta = tags.map(([attr, key, value]) => `<meta ${attr}="${key}" content="${escape(value)}">`).join("\n");
  return `<!doctype html><html><head><meta charset="utf-8"><title>${escape(p.title === p.site ? p.site : `${p.title} · ${p.site}`)}</title>\n${meta}\n<link rel="canonical" href="${escape(url)}"></head><body><p>${escape(p.title)}</p></body></html>`;
}
