import "server-only";

import { randomBytes } from "node:crypto";
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import tzlookup from "@photostructure/tz-lookup";
import { apiError } from "../api-v1";
import { getPlatformSettings } from "../settings";
import { stateDir } from "../state";
import { prayerConfig, type PrayerConfig } from "./config";
import { PrayerProblem, type Place, type Timetable } from "./model";
import {
  calculatedAt, calculatedPlace, calculatedTimes, distance, findMosques, isoDay, linkOf, masjidboxFind, masjidboxFromLink, masjidboxMatch, masjidboxTimes, mawaqitFromLink, words, whereIs, masjidboxZone,
  mawaqitMatch, mawaqitTimes, mosquesAround, mosquesNamedAround, parseCalculatedId, townAt, townNamed, validZone, type Fetched, type Found, type PlaceRecord, type Town,
} from "./sources";

export * from "./model";

/*
 * 礼 Kimono Times, server side. Everyone picks a place (a Mawaqit mosque, a
 * MasjidBox masjid, or times calculated for where they are), kept here so the
 * website, the phone, its widgets and the menu bar app all show the same one.
 * A place's timetable is fetched when someone needs it and kept: half a day
 * for MasjidBox, which only gives a week, a day for the rest. When a source is
 * down, the last timetable is served.
 */

const root = join(stateDir, "prayer");
const g = globalThis as unknown as { kimonoPrayer?: DatabaseSync };
const HOUR = 60 * 60 * 1000;

/* The schema, brought up to date whenever new code meets an open database (a hot reload keeps the connection). */
let migrated: DatabaseSync | null = null;
function db() {
  if (!g.kimonoPrayer) {
    mkdirSync(root, { recursive: true });
    g.kimonoPrayer = new DatabaseSync(join(root, "prayer.db"));
  }
  const database = g.kimonoPrayer;
  if (migrated === database) return database;
  database.exec(`
PRAGMA journal_mode = WAL;
CREATE TABLE IF NOT EXISTS places (id TEXT PRIMARY KEY, data TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS timetables (id TEXT PRIMARY KEY, data TEXT NOT NULL, fetched_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS choices (username TEXT NOT NULL, place TEXT NOT NULL, chosen_at INTEGER NOT NULL, PRIMARY KEY (username, place));
CREATE INDEX IF NOT EXISTS choices_recent ON choices (username, chosen_at DESC);
CREATE TABLE IF NOT EXISTS guesses (slug TEXT PRIMARY KEY, found INTEGER NOT NULL, checked_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS links (token TEXT PRIMARY KEY, username TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS areas (key TEXT PRIMARY KEY, data TEXT NOT NULL, fetched_at INTEGER NOT NULL);
`);
  migrated = database;
  return database;
}

const publicPlace = ({ id, kind, name, detail, url }: PlaceRecord): Place => ({ id, kind, name, detail, url });

function rememberPlace(place: PlaceRecord) {
  db().prepare("INSERT INTO places (id, data) VALUES (?, ?) ON CONFLICT (id) DO UPDATE SET data = excluded.data").run(place.id, JSON.stringify(place));
  return place;
}

function knownPlace(id: string): PlaceRecord | null {
  const row = db().prepare("SELECT data FROM places WHERE id = ?").get(id) as { data: string } | undefined;
  return row ? JSON.parse(row.data) as PlaceRecord : parseCalculatedId(id);
}

/* ---------- search ---------- */

export type SearchQuery = { q?: string; lat?: number; lon?: number; tz?: string; near?: { lat: number; lon: number }; username?: string; nearMine?: boolean };

/* Names compared without case or accents: "Mosquée" finds "MOSQUEE". */
const fold = (text: string) => text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();

/* Whether a guessed Mawaqit address was a mosque, remembered for a month. */
const guessed = (slug: string) => {
  const row = db().prepare("SELECT found, checked_at FROM guesses WHERE slug = ?").get(slug) as { found: number; checked_at: number } | undefined;
  return row && Date.now() - row.checked_at < 30 * 24 * HOUR ? row.found === 1 : undefined;
};
const noteGuess = (slug: string, found: boolean) => {
  db().prepare("INSERT INTO guesses (slug, found, checked_at) VALUES (?, ?, ?) ON CONFLICT (slug) DO UPDATE SET found = excluded.found, checked_at = excluded.checked_at").run(slug, found ? 1 : 0, Date.now());
};

/** The mosques found, each with its Mawaqit or MasjidBox page when it has one (Mawaqit first), else times calculated where it stands; the whole lot waits a few seconds at most. */
async function offer(found: Found[]): Promise<PlaceRecord[]> {
  const matched = await Promise.all(found.map((f) => {
    const box = masjidboxMatch(f).catch(() => null);
    return Promise.race([
      mawaqitMatch(f, guessed, noteGuess).catch(() => null).then(async (m) => m ?? await box),
      new Promise<null>((done) => setTimeout(() => done(null), 6000)),
    ]);
  }));
  return found.flatMap((f, i) => { const place = matched[i] ?? calculatedAt(f); return place ? [{ ...place, latitude: place.latitude ?? f.lat, longitude: place.longitude ?? f.lon }] : []; });
}

/* A spot's mosques from Overpass, kept for a month: it's slow, and mosques don't move. */
const asking = new Map<string, Promise<Found[]>>();
function around(lat: number, lon: number, metres: number): { kept: Found[] | null; fresh: Promise<Found[]> | null } {
  const key = `${lat.toFixed(2)},${lon.toFixed(2)}@${metres}`;
  const row = db().prepare("SELECT data, fetched_at FROM areas WHERE key = ?").get(key) as { data: string; fetched_at: number } | undefined;
  const at = { lat, lon };
  const kept = row ? (JSON.parse(row.data) as Found[]).sort((a, b) => distance(at, a) - distance(at, b)) : null;
  if (row && Date.now() - row.fetched_at < 30 * 24 * HOUR) return { kept, fresh: null };
  let fresh = asking.get(key);
  if (!fresh) {
    fresh = mosquesAround(lat, lon, metres).then((found) => {
      db().prepare("INSERT INTO areas (key, data, fetched_at) VALUES (?, ?, ?) ON CONFLICT (key) DO UPDATE SET data = excluded.data, fetched_at = excluded.fetched_at").run(key, JSON.stringify(found), Date.now());
      return found;
    }).finally(() => asking.delete(key));
    fresh.catch(() => {});
    asking.set(key, fresh);
  }
  return { kept, fresh };
}

/**
 * A spot's mosques, nearest first, within 12 km. Overpass knows them by
 * religion but can be slow: past a few seconds, the ones Photon knows by name
 * are shown instead, while Overpass carries on and is kept for next time.
 */
async function mosquesNear(lat: number, lon: number, town: Town | null): Promise<Found[]> {
  const { kept, fresh } = around(lat, lon, 12_000);
  const quick = fresh ? mosquesNamedAround(lat, lon, 12).catch(() => [] as Found[]) : null;
  const found = fresh ? await Promise.race([fresh.catch(() => null), new Promise<null>((done) => setTimeout(() => done(null), 5000))]) : null;
  const list = found?.length ? found : kept?.length ? kept : quick ? await quick : [];
  /* OpenStreetMap's mosques often leave out their town: the town's own, so their times are worked out the way that country does. */
  return list.slice(0, 24).map((f) => ({ ...f, city: f.city || town?.name || "", code: f.code || town?.code || null, country: f.country || town?.detail.split(", ").pop() || "" }));
}

/** Nearest first; those with no position, and calculated times, after. */
function byDistance(places: PlaceRecord[], from: { lat: number; lon: number }): PlaceRecord[] {
  /* A mosque with its own times and no position (MasjidBox's) comes after the ones close by, ahead of those half a world away. */
  const km = (p: PlaceRecord) => p.kind === "calculated" && p.name === "Where you are" ? Infinity : typeof p.latitude === "number" && typeof p.longitude === "number" ? distance(from, { lat: p.latitude, lon: p.longitude }) : p.kind === "calculated" ? 1e6 : 300;
  return places.map((p) => [km(p), p] as const).sort((a, b) => a[0] - b[0]).map(([, p]) => p);
}

/** The spot a person's search leans toward: the place they have now. */
function leanFor(username?: string): { lat: number; lon: number } | undefined {
  if (!username) return undefined;
  const row = db().prepare("SELECT place FROM choices WHERE username = ? ORDER BY chosen_at DESC LIMIT 1").get(username.toLowerCase()) as { place: string } | undefined;
  const place = row ? knownPlace(row.place) : null;
  return typeof place?.latitude === "number" && typeof place.longitude === "number" ? { lat: place.latitude, lon: place.longitude } : undefined;
}

/**
 * Mawaqit and MasjidBox keep their own search to their apps, so Times finds
 * mosques from what's open: a mosque's link (its public page); where you are
 * or a town's name, its mosques from OpenStreetMap, nearest first; a Mawaqit
 * or MasjidBox address on its own (its slug); a mosque's
 * name, the ones already added here and OpenStreetMap's and MasjidBox's,
 * leaning toward your town. Each comes with its Mawaqit or MasjidBox times
 * when its page can be found, else times calculated where it stands.
 */
export async function search(_config: PrayerConfig, query: SearchQuery): Promise<Place[]> {
  const text = query.q?.trim() ?? "";
  const link = linkOf(text);
  if (link) {
    const place = link.kind === "masjidbox" ? await masjidboxFromLink(link.slug) : await mawaqitFromLink(link.slug);
    return [publicPlace(rememberPlace(place))];
  }
  const coords = /^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*$/.exec(text);
  const lat = coords ? Number(coords[1]) : query.lat, lon = coords ? Number(coords[2]) : query.lon;
  const at = typeof lat === "number" && typeof lon === "number" && Number.isFinite(lat) && Number.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180;
  const seen = new Set<string>(), named = new Set<string>();
  /* Shown once each, by id and by name and address (two Masjid Al-Tawheeds in two cities are two); with how far it is from `from`, when there is one. */
  const shown = (places: PlaceRecord[], from?: { lat: number; lon: number }) => places.filter((p) => {
    const name = `${fold(p.name)}|${p.kind}|${fold(p.detail ?? "")}`;
    if (seen.has(p.id) || (p.kind !== "calculated" && named.has(name))) return false;
    seen.add(p.id); named.add(name);
    return true;
  }).slice(0, 30).map((p) => {
    const away = from && typeof p.latitude === "number" && typeof p.longitude === "number" ? Math.round(distance(from, { lat: p.latitude, lon: p.longitude }) * 10) / 10 : undefined;
    return { ...publicPlace(rememberPlace(p)), ...(away !== undefined ? { away } : {}) };
  });

  /* With nothing typed: the mosques around the place someone has now. */
  const mineAt = !at && !text && query.nearMine ? leanFor(query.username) : undefined;
  if (at || mineAt) {
    const here = mineAt ?? { lat: lat!, lon: lon! };
    const town = await townAt(here.lat, here.lon);
    const found = await mosquesNear(here.lat, here.lon, town).catch(() => [] as Found[]);
    const boxed = town ? masjidboxFind(town.name).catch(() => [] as PlaceRecord[]) : Promise.resolve([]);
    const places = [...await offer(found), ...await boxed];
    const zone = !mineAt && query.tz && validZone(query.tz) ? query.tz : null;
    if (zone) places.push(calculatedPlace(here.lat, here.lon, zone, coords ? undefined : "Where you are"));
    if (!places.length && !mineAt) throw new PrayerProblem(502, "Search didn't answer. Try again in a moment.");
    return shown(byDistance(places, here), here);
  }
  if (text.length < 2) return [];

  /* A Mawaqit or MasjidBox address on its own ("mosquee-al-bayane"): both are asked, and what answers comes first. */
  const slug = /^[a-z0-9]+(?:[-_][a-z0-9]+)+$/i.test(text) ? text.toLowerCase() : null;
  const bySlug = slug ? Promise.all([
    guessed(slug) === false ? null : mawaqitFromLink(slug).then((p) => { noteGuess(slug, true); return p; }, (e: unknown) => { if (e instanceof PrayerProblem && e.status === 404) noteGuess(slug, false); return null; }),
    masjidboxFromLink(slug).catch(() => null),
  ]).then((hits) => hits.filter((p): p is PlaceRecord => Boolean(p))) : Promise.resolve([] as PlaceRecord[]);
  const lean = query.near ?? leanFor(query.username);
  const words = fold(text).split(" ").filter(Boolean);
  const known: PlaceRecord[] = [];
  for (const row of db().prepare("SELECT data FROM places").all() as { data: string }[]) {
    const place = JSON.parse(row.data) as PlaceRecord;
    if (place.kind === "calculated") continue;
    if (words.every((w) => fold(`${place.name} ${place.detail ?? ""}`).includes(w))) known.push(place);
  }
  known.sort((x, y) => x.name.localeCompare(y.name));
  /* A town's name lists its mosques; anything else is a mosque's name. MasjidBox's own search runs beside. */
  const boxed = masjidboxFind(text);
  const [typedTown, byName, slugged] = await Promise.all([
    townNamed(text, lean),
    findMosques(text, lean).catch((error: unknown) => error as Error),
    bySlug,
  ]);
  /* An address that answered is what was meant. */
  if (slugged.length) return shown([...slugged, ...known]);
  /* A town far from yours, when mosques are called that too ("Al Falah"), is a mosque's name. */
  const town = typedTown && !(lean && Array.isArray(byName) && byName.length && distance(lean, typedTown) > 500) ? typedTown : null;
  const inTown = town ? await mosquesNear(town.lat, town.lon, town).catch(() => [] as Found[]) : [];
  /* A town's mosques are what's wanted then, not places named after it. */
  let found = town && inTown.length ? inTown : Array.isArray(byName) ? byName : [];
  if (!Array.isArray(byName) && !found.length && !known.length && !slugged.length && !(await boxed).length) throw byName;
  /* A mosque already added here, found again in OpenStreetMap, is shown once: as added. */
  const placed = known.filter((k) => typeof k.latitude === "number" && typeof k.longitude === "number");
  found = found.filter((f, i) => !placed.some((k) => distance(f, { lat: k.latitude!, lon: k.longitude! }) < 0.4) && found.findIndex((o) => distance(f, o) < 0.05) === i);
  const offered = await offer(found);
  if (town) {
    const centre = { lat: town.lat, lon: town.lon };
    const near = (p: PlaceRecord) => typeof p.latitude === "number" && typeof p.longitude === "number" && distance(centre, { lat: p.latitude, lon: p.longitude }) < 30;
    const zone = (() => { try { return tzlookup(town.lat, town.lon); } catch { return null; } })();
    const calculated = zone && validZone(zone) ? [{ ...calculatedPlace(town.lat, town.lon, zone, town.name, town.code), detail: [town.detail, calculatedPlace(town.lat, town.lon, zone, undefined, town.code).detail].filter(Boolean).join(" · ") }] : [];
    return shown([...byDistance([...known.filter(near), ...offered, ...await boxed], centre), ...known.filter((k) => !near(k)), ...calculated], centre);
  }
  /* Nearest yours first, those with no position after. */
  return shown(lean ? byDistance([...known, ...offered, ...await boxed], lean) : [...known, ...offered, ...await boxed], lean);
}

/* ---------- timetables ---------- */

const keepFor = (place: Place) => place.kind === "masjidbox" ? 12 * HOUR : 24 * HOUR;
const inFlight = new Map<string, Promise<Timetable>>();

async function fetchTimes(config: PrayerConfig, place: PlaceRecord): Promise<Fetched> {
  if (place.kind === "calculated") return calculatedTimes(place);
  if (place.kind === "masjidbox") return masjidboxTimes(place);
  return mawaqitTimes(place);
}

/** A place's timetable, from yesterday onwards: kept, refreshed when old, and the old one when the source is down. */
export async function timetable(config: PrayerConfig, id: string): Promise<Timetable> {
  const place = knownPlace(id);
  if (!place) throw new PrayerProblem(404, "Find that place again: Kimono doesn't know it.");
  const row = db().prepare("SELECT data, fetched_at FROM timetables WHERE id = ?").get(id) as { data: string; fetched_at: number } | undefined;
  const kept = row ? JSON.parse(row.data) as Timetable : null;
  const today = kept ? isoDay(kept.timezone) : "";
  /* Fresh enough, and it still reaches past tomorrow. */
  /* Kept in this shape since iqama minutes came along (v 2); older ones are fetched again. */
  if (kept && kept.v === 2 && Date.now() - row!.fetched_at < keepFor(place) && kept.days.filter((d) => d.date > today).length >= 2) return trim(kept);
  let pending = inFlight.get(id);
  if (!pending) {
    pending = (async () => {
      const fetched = await fetchTimes(config, place);
      const named: PlaceRecord = { ...place, name: place.kind === "calculated" ? place.name : fetched.name?.trim() || place.name, detail: place.kind === "calculated" ? place.detail : fetched.detail?.trim() || place.detail };
      if (named.name !== place.name || named.detail !== place.detail) rememberPlace(named);
      const table: Timetable = { place: publicPlace(named), timezone: fetched.timezone, days: fetched.days, fetchedAt: Date.now(), v: 2 };
      db().prepare("INSERT INTO timetables (id, data, fetched_at) VALUES (?, ?, ?) ON CONFLICT (id) DO UPDATE SET data = excluded.data, fetched_at = excluded.fetched_at").run(id, JSON.stringify(table), table.fetchedAt);
      return table;
    })().finally(() => inFlight.delete(id));
    inFlight.set(id, pending);
  }
  try {
    return trim(await pending);
  } catch (error) {
    if (kept) { console.warn("prayer: serving the last timetable for", id, (error as Error).message); return trim(kept); }
    throw error;
  }
}

/* Days before yesterday are no use to anyone. */
function trim(table: Timetable): Timetable {
  const yesterday = isoDay(table.timezone, -1);
  return { ...table, days: table.days.filter((d) => d.date >= yesterday) };
}

/* ---------- someone's place ---------- */

/** `better`: for a mosque whose times are only calculated, mosques of the same name that keep their own (with iqama), to switch to. */
export type Mine = { place: Place | null; timetable: Timetable | null; recent: Place[]; problem?: string; better?: Place[] };

/*
 * A mosque picked from the map has times calculated where it stands, and no iqama.
 * When MasjidBox (or a mosque someone here already added) has one by the same name,
 * that's very likely the one meant: it's offered, never switched to unasked. The ones
 * whose address names the same town come first. Asked once a day per place.
 */
const betterKept = new Map<string, { at: number; places: PlaceRecord[] }>();
async function betterFor(place: PlaceRecord): Promise<PlaceRecord[]> {
  if (place.kind !== "calculated" || place.name === "Where you are") return [];
  const own = words(place.name);
  if (!own.size) return [];
  const kept = betterKept.get(place.id);
  if (kept && Date.now() - kept.at < 24 * HOUR) return kept.places;
  const named = (p: PlaceRecord) => p.kind !== "calculated" && [...own].every((w) => words(p.name).has(w));
  const known = (db().prepare("SELECT data FROM places").all() as { data: string }[]).map((r) => JSON.parse(r.data) as PlaceRecord).filter(named);
  /* MasjidBox's search is picky: the name as picked, and the name alone ("Al Tawheed" for "Al Tawheed Mosque"). */
  const bare = fold(place.name).split(" ").filter((w) => w.length < 3 || words(w).size).join(" ");
  const asked = await Promise.all([...new Set([place.name, bare])].filter((q) => q.trim().length >= 3).map((q) => masjidboxFind(q).catch(() => [] as PlaceRecord[])));
  const boxed = asked.flat().filter(named);
  /* Nearest the mosque picked first: MasjidBox gives an address and no position, so the address is looked up. */
  const from = { lat: place.latitude!, lon: place.longitude! };
  const all = [...known, ...boxed].filter((p, i, list) => list.findIndex((o) => o.id === p.id) === i).slice(0, 6);
  /* The same time zone as the one picked comes first (a masjid across the country is rarely the one meant), then the nearest. */
  const placed = await Promise.all(all.map(async (p) => {
    const [at, zone] = await Promise.all([
      typeof p.latitude === "number" && typeof p.longitude === "number" ? { lat: p.latitude, lon: p.longitude } : p.detail ? whereIs(p.detail) : null,
      p.kind === "masjidbox" && p.slug ? masjidboxZone(p.slug) : null,
    ]);
    return { p, away: at ? distance(from, at) : 1e6, apart: zone && zone !== place.timezone ? 1 : 0 };
  }));
  const places = placed.sort((a, b) => a.apart - b.apart || a.away - b.away).map(({ p }) => p).slice(0, 3);
  betterKept.set(place.id, { at: Date.now(), places });
  return places;
}

export async function mine(config: PrayerConfig, username: string): Promise<Mine> {
  const rows = db().prepare("SELECT place FROM choices WHERE username = ? ORDER BY chosen_at DESC LIMIT 6").all(username.toLowerCase()) as { place: string }[];
  const recent = rows.map((r) => knownPlace(r.place)).filter((p): p is PlaceRecord => Boolean(p)).map(publicPlace);
  const place = recent[0] ?? null;
  if (!place) return { place: null, timetable: null, recent };
  try {
    /* The suggestion waits a couple of seconds at most; it's there next time if it takes longer. */
    const record = knownPlace(place.id);
    const better = record ? await Promise.race([betterFor(record).catch(() => []), new Promise<PlaceRecord[]>((done) => setTimeout(() => done([]), 2500))]) : [];
    const extra = better.length ? { better: better.map((p) => publicPlace(rememberPlace(p))) } : {};
    return { place, timetable: await timetable(config, place.id), recent, ...extra };
  } catch (error) {
    return { place, timetable: null, recent, problem: error instanceof PrayerProblem ? error.message : "The prayer times couldn't be reached. Try again in a moment." };
  }
}

export async function choose(config: PrayerConfig, username: string, id: string): Promise<Mine> {
  const place = knownPlace(id);
  if (!place) throw new PrayerProblem(404, "Find that place again: Kimono doesn't know it.");
  await timetable(config, id);
  db().prepare("INSERT INTO choices (username, place, chosen_at) VALUES (?, ?, ?) ON CONFLICT (username, place) DO UPDATE SET chosen_at = excluded.chosen_at").run(username.toLowerCase(), id, Date.now());
  return mine(config, username);
}

export function forget(username: string, id: string) {
  db().prepare("DELETE FROM choices WHERE username = ? AND place = ?").run(username.toLowerCase(), id);
}

/* ---------- links for the menu bar app ---------- */

/*
 * The menu bar app (Mawaqit for Kimono) has no Kimono sign-in: it gets a link
 * of its own, which reads and changes only this person's prayer place. Making
 * a new one stops the old one working.
 */
export function linkToken(username: string, renew = false): string {
  const user = username.toLowerCase();
  const row = db().prepare("SELECT token FROM links WHERE username = ?").get(user) as { token: string } | undefined;
  if (row && !renew) return row.token;
  const token = randomBytes(24).toString("base64url");
  db().prepare("INSERT INTO links (token, username, created_at) VALUES (?, ?, ?) ON CONFLICT (username) DO UPDATE SET token = excluded.token, created_at = excluded.created_at").run(token, user, Date.now());
  return token;
}

export function linkOwner(token: string): string | null {
  if (!/^[A-Za-z0-9_-]{20,64}$/.test(token)) return null;
  const row = db().prepare("SELECT username FROM links WHERE token = ?").get(token) as { username: string } | undefined;
  return row?.username ?? null;
}

/* ---------- the routes' wrapper ---------- */

export async function prayer(work: (config: PrayerConfig) => Promise<Response> | Response): Promise<Response> {
  try {
    const config = prayerConfig(await getPlatformSettings());
    if (!config.enabled) return apiError(404, "Times isn't switched on.");
    return await work(config);
  } catch (error) {
    if (error instanceof PrayerProblem) return apiError(error.status, error.message);
    console.error("prayer:", error);
    return apiError(502, "The prayer times couldn't be reached. Try again in a moment.");
  }
}
