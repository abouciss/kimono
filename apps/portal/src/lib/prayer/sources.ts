import "server-only";

import {
  calculatePrayerTimes, calculationMethodName, defaultCalculationSettings, prayerDay,
  type PrayerTimesLike,
} from "@mawaqit/sdk/prayer-times";
import tzlookup from "@photostructure/tz-lookup";
import { pad, PrayerProblem, validTime, type Place, type PrayerDayTimes } from "./model";

/*
 * Where prayer times come from:
 *
 * - Mawaqit, from a mosque's public page, which carries its whole year:
 *   the API behind Mawaqit's own apps is theirs alone.
 * - MasjidBox, through the API behind its own widget (a week at a time).
 * - Calculated from a position, on this server, with Mawaqit's methods.
 */

const DAY = 24 * 60 * 60 * 1000;
const agent = "Mozilla/5.0 (compatible; KimonoPrayer/1.0)";
/* The key MasjidBox's own public widget sends: not a secret. */
const masjidboxKey = "JejYcMS7hsOsZTPDk2ZhKOAlW9IyQ6Px";

/** What a source keeps about a place, beyond what everyone sees. */
export type PlaceRecord = Place & { uuid?: string | null; slug?: string | null; latitude?: number; longitude?: number; timezone?: string; /** ISO country, for its usual calculation method. */ country?: string | null };
export type Fetched = { timezone: string; days: PrayerDayTimes[]; name?: string; detail?: string | null };

/* ---------- days, from a year's calendar ---------- */

/** The ISO date `offset` days from today in `timezone`. */
export function isoDay(timezone: string, offset = 0, now = Date.now()) {
  return new Intl.DateTimeFormat("en-CA", { timeZone: timezone, year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date(now + offset * DAY));
}

/** Yesterday to `ahead` days from now, read from a Mawaqit-shaped calendar (the API's, a page's, or a calculated one). */
export function daysFrom(data: PrayerTimesLike, ahead: number): PrayerDayTimes[] {
  const days: PrayerDayTimes[] = [];
  for (let offset = -1; offset <= ahead; offset++) {
    const date = isoDay(data.timezone, offset);
    let day: ReturnType<typeof prayerDay>;
    try { day = prayerDay(data, date); } catch { continue; }
    if (!day) continue;
    const list = [day.fajr, day.shuruq, day.dhuhr, day.asr, day.maghrib, day.isha];
    if (list.some((p) => !p || !validTime(p.time))) continue;
    const times = list.map((p) => pad(p!.time)) as PrayerDayTimes["times"];
    const congregations = [day.fajr, day.dhuhr, day.asr, day.maghrib, day.isha].map((p) => p?.iqama?.time && validTime(p.iqama.time) ? pad(p.iqama.time) : null);
    /* A mosque may set its iqama as minutes after the adhan ("+10"): kept, so it can be shown that way. */
    const [, month, dayOfMonth] = date.split("-").map(Number);
    const raw = (data.iqamaCalendar as unknown as Record<string, unknown>[] | null | undefined)?.[month - 1]?.[String(dayOfMonth)];
    const after = congregations.map((time, i) => {
      const value = Array.isArray(raw) ? raw[i] : null;
      const minutes = typeof value === "string" ? /^\+\s*(\d{1,3})$/.exec(value.trim()) : null;
      return time && minutes ? Number(minutes[1]) : null;
    });
    days.push({
      date, times,
      iqama: congregations.some(Boolean) ? congregations as PrayerDayTimes["iqama"] : null,
      ...(after.some((m) => m !== null) ? { iqamaAfter: after as PrayerDayTimes["iqamaAfter"] } : {}),
      jumua: day.jumua.map((p) => p.time).filter(validTime).map(pad),
    });
  }
  return days;
}

/* ---------- Mawaqit ---------- */

/** A mosque's calendar from its public page (`confData`), for a pasted link or when there's no account. */
async function mawaqitPage(slug: string) {
  const response = await fetch(`https://mawaqit.net/en/m/${encodeURIComponent(slug)}`, { headers: { "User-Agent": agent }, signal: AbortSignal.timeout(20_000) });
  if (response.status === 404) throw new PrayerProblem(404, "Mawaqit has no mosque at that address.");
  if (!response.ok) throw new PrayerProblem(502, "Mawaqit didn't answer. Try again in a moment.");
  const html = await response.text();
  const start = /(?:var|let|const)\s+confData\s*=\s*/.exec(html);
  if (!start) throw new PrayerProblem(502, "That mosque's page has no prayer times.");
  let depth = 0, quoted = false, escaped = false, from = -1;
  for (let i = start.index + start[0].length; i < html.length; i++) {
    const c = html[i];
    if (quoted) { if (escaped) escaped = false; else if (c === "\\") escaped = true; else if (c === "\"") quoted = false; continue; }
    if (c === "\"") quoted = true;
    else if (c === "{") { if (from < 0) from = i; depth++; }
    else if (c === "}" && --depth === 0 && from >= 0) {
      const data = JSON.parse(html.slice(from, i + 1)) as PrayerTimesLike & { name?: string; label?: string; localisation?: string };
      if (!Array.isArray(data.calendar) || data.calendar.length !== 12) break;
      return data;
    }
  }
  throw new PrayerProblem(502, "That mosque's prayer calendar couldn't be read.");
}

export async function mawaqitTimes(place: PlaceRecord): Promise<Fetched> {
  if (!place.slug) throw new PrayerProblem(404, "Paste this mosque's Mawaqit link again.");
  const data = await mawaqitPage(place.slug);
  return { timezone: data.timezone, days: daysFrom(data, 60), name: data.name, detail: data.localisation };
}

/** A Mawaqit mosque from its link or slug, read from its page. */
export async function mawaqitFromLink(slug: string): Promise<PlaceRecord> {
  const data = await mawaqitPage(slug) as PrayerTimesLike & { name?: string; label?: string; localisation?: string; latitude?: number; longitude?: number };
  return { id: `mawaqit:${slug}`, kind: "mawaqit", name: (data.name || slug).trim(), detail: data.localisation?.trim() || null, url: `https://mawaqit.net/en/${slug}`, slug, uuid: null, latitude: data.latitude, longitude: data.longitude };
}

/* ---------- MasjidBox ---------- */

type BoxDay = { date?: string; fajr?: string; sunrise?: string; dhuhr?: string; asr?: string; maghrib?: string; isha?: string; jumuah?: string[]; iqamah?: Record<string, string | string[]> };
type BoxLanding = { name?: string; address?: string; settings?: { timezone?: string }; timetable?: BoxDay[] };

async function masjidbox(slug: string, begin?: string): Promise<BoxLanding> {
  const query = begin ? `?get=at&days=7&begin=${begin}` : "";
  const response = await fetch(`https://api.masjidbox.com/1.0/masjidbox/landing/athany/${encodeURIComponent(slug)}${query}`, {
    headers: { "User-Agent": "Mozilla/5.0", apikey: masjidboxKey }, signal: AbortSignal.timeout(20_000),
  });
  if (response.status === 404) throw new PrayerProblem(404, "MasjidBox has no masjid at that address.");
  if (!response.ok) throw new PrayerProblem(502, "MasjidBox didn't answer. Try again in a moment.");
  return await response.json() as BoxLanding;
}

/** The time zone a MasjidBox masjid keeps its times in, or null. */
export async function masjidboxZone(slug: string): Promise<string | null> {
  return (await masjidbox(slug).catch(() => null))?.settings?.timezone ?? null;
}

export async function masjidboxFromLink(slug: string): Promise<PlaceRecord> {
  const landing = await masjidbox(slug);
  if (!landing.name) throw new PrayerProblem(404, "MasjidBox has no masjid at that address.");
  return { id: `masjidbox:${slug}`, kind: "masjidbox", name: landing.name.trim(), detail: landing.address?.trim() || null, url: `https://masjidbox.com/prayer-times/${slug}`, slug };
}

export async function masjidboxTimes(place: PlaceRecord): Promise<Fetched> {
  const slug = place.slug ?? place.id.slice("masjidbox:".length);
  const first = await masjidbox(slug);
  const timezone = first.settings?.timezone;
  if (!timezone) throw new PrayerProblem(502, "MasjidBox gave no time zone for this masjid.");
  const landing = await masjidbox(slug, isoDay(timezone, -1)).catch(() => first);
  const clock = new Intl.DateTimeFormat("en-GB", { timeZone: timezone, hour: "2-digit", minute: "2-digit", hourCycle: "h23" });
  const local = (iso: unknown) => typeof iso === "string" && !Number.isNaN(Date.parse(iso)) ? clock.format(new Date(iso)) : null;
  const days: PrayerDayTimes[] = [];
  for (const day of landing.timetable ?? []) {
    const times = [day.fajr, day.sunrise, day.dhuhr, day.asr, day.maghrib, day.isha].map(local);
    if (!day.date || times.some((t) => !t)) continue;
    const iq = day.iqamah ?? {};
    const congregations = (["fajr", "dhuhr", "asr", "maghrib", "isha"] as const).map((k) => local(iq[k]));
    days.push({
      date: day.date.slice(0, 10), times: times as PrayerDayTimes["times"],
      iqama: congregations.some(Boolean) ? congregations as PrayerDayTimes["iqama"] : null,
      jumua: (Array.isArray(iq.jumuah) ? iq.jumuah : day.jumuah ?? []).map(local).filter((t): t is string => Boolean(t)),
    });
  }
  if (!days.length) throw new PrayerProblem(502, "MasjidBox has no prayer times for this masjid.");
  return { timezone, days, name: landing.name, detail: landing.address };
}

/* ---------- calculated ---------- */

export function calculatedPlace(latitude: number, longitude: number, timezone: string, name?: string, country: string | null = null): PlaceRecord {
  const lat = Math.round(latitude * 1e4) / 1e4, lon = Math.round(longitude * 1e4) / 1e4;
  const settings = defaultCalculationSettings(country);
  return {
    id: `calc:${lat},${lon}@${timezone}`, kind: "calculated", name: name?.trim() || `${lat.toFixed(2)}, ${lon.toFixed(2)}`,
    detail: calculationMethodName(settings.method, "en"), url: null, latitude: lat, longitude: lon, timezone, country,
  };
}

export function parseCalculatedId(id: string): PlaceRecord | null {
  const match = /^calc:(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)@([A-Za-z_]+(?:\/[A-Za-z0-9_+-]+)*)$/.exec(id);
  if (!match) return null;
  const [lat, lon] = [Number(match[1]), Number(match[2])];
  if (Math.abs(lat) > 90 || Math.abs(lon) > 180 || !validZone(match[3])) return null;
  return calculatedPlace(lat, lon, match[3]);
}

export function validZone(zone: string) {
  try { new Intl.DateTimeFormat("en", { timeZone: zone }); return true; } catch { return false; }
}

export function calculatedTimes(place: PlaceRecord): Fetched {
  const timezone = place.timezone!;
  const data = calculatePrayerTimes({ latitude: place.latitude!, longitude: place.longitude!, timeZone: timezone }, defaultCalculationSettings(place.country ?? null));
  /* A calculated year is the year it's made for: on New Year's Eve, the next one carries on. */
  const next = calculatePrayerTimes({ latitude: place.latitude!, longitude: place.longitude!, timeZone: timezone }, defaultCalculationSettings(place.country ?? null), { year: Number(isoDay(timezone).slice(0, 4)) + 1 });
  const days = daysFrom(data, 60);
  const seen = new Set(days.map((d) => d.date));
  const later = daysFrom(next, 60).filter((d) => !seen.has(d.date));
  return { timezone, days: [...days, ...later].sort((a, b) => a.date.localeCompare(b.date)) };
}

/* ---------- links ---------- */

/** A pasted Mawaqit or MasjidBox address, as a place to look up. */
export function linkOf(text: string): { kind: "mawaqit" | "masjidbox"; slug: string } | null {
  const value = text.trim();
  const box = /^(?:https?:\/\/)?(?:www\.)?masjidbox\.com\/(?:prayer-times|widget\/[^/]+)\/([a-z0-9_-]+)/i.exec(value);
  if (box) return { kind: "masjidbox", slug: box[1] };
  const mawaqit = /^(?:https?:\/\/)?(?:www\.)?mawaqit\.net\/(?:[a-z]{2}\/)?(?:m\/|w\/)?([a-z0-9_-]+)\/?(?:[?#].*)?$/i.exec(value);
  if (mawaqit) return { kind: "mawaqit", slug: mawaqit[1] };
  return null;
}

/* ---------- finding mosques by name ---------- */

/*
 * Mawaqit and MasjidBox keep their search to their own apps, so mosques are
 * found by name in OpenStreetMap, through Photon (komoot's free search, fair
 * use). A mosque found there is matched to its public Mawaqit page when its
 * address can be told from its name and the page puts it in the same place;
 * otherwise it's offered with times calculated where it stands.
 */

export type Found = { name: string; own: string; city: string; country: string; code: string | null; lat: number; lon: number };

/* Places of worship that aren't mosques, by the words in their names (OpenStreetMap's search can't ask for the religion). */
const notMosque = /\b(church|chapel|cathedral|basilica|parish|temple|synagogue|gurdwara|kingdom hall|eglise|chapelle|cathedrale|paroisse|kirche|iglesia|chiesa|saint|st|ste|sainte|notre dame|baptist|lutheran|anglican|presbyterian|methodist|pentecostal|adventist|evangelical|evangelique|christ|jesus|sanctuaire|monastery|convent|abbey|shrine|mandir|buddhist|hindu|jewish|beth|congregation)\b/;
const folded = (text: string) => text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, " ").trim();

const slugOf = (text: string) => text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase().replace(/['’]/g, "").replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "");

/** Kilometres between two points. */
export function distance(a: { lat: number; lon: number }, b: { lat: number; lon: number }) {
  const rad = Math.PI / 180, dLat = (b.lat - a.lat) * rad, dLon = (b.lon - a.lon) * rad;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * rad) * Math.cos(b.lat * rad) * Math.sin(dLon / 2) ** 2;
  return 12742 * Math.asin(Math.sqrt(h));
}

export async function findMosques(text: string, near?: { lat: number; lon: number }): Promise<Found[]> {
  type Feature = { properties?: Record<string, string | number>; geometry?: { coordinates?: [number, number] } };
  const ask = async (lang: string | null) => {
    const params = new URLSearchParams({ q: text, limit: "8", osm_tag: "amenity:place_of_worship" });
    if (lang) params.set("lang", lang);
    if (near) { params.set("lat", String(near.lat)); params.set("lon", String(near.lon)); }
    const response = await fetch(`https://photon.komoot.io/api/?${params}`, { headers: { "User-Agent": agent }, signal: AbortSignal.timeout(10_000) });
    if (!response.ok) throw new PrayerProblem(502, "Search didn't answer. Try again in a moment.");
    return ((await response.json()) as { features?: Feature[] }).features ?? [];
  };
  /* English names to show; the mosque's own name too, which is what its Mawaqit address is made from. */
  const [english, own] = await Promise.all([ask("en"), ask(null).catch(() => [] as Feature[])]);
  const key = (f: Feature) => `${f.properties?.osm_type}${f.properties?.osm_id}`;
  const ownName = new Map(own.map((f) => [key(f), String(f.properties?.name ?? "")]));
  return english.flatMap((f) => {
    const p = f.properties ?? {}, [lon, lat] = f.geometry?.coordinates ?? [];
    const text = (k: string) => typeof p[k] === "string" ? (p[k] as string).trim() : "";
    if (!text("name") || typeof lat !== "number" || typeof lon !== "number") return [];
    if (notMosque.test(folded(`${text("name")} ${ownName.get(key(f)) ?? ""}`))) return [];
    return [{ name: text("name"), own: ownName.get(key(f))?.trim() || text("name"), city: text("city") || text("town") || text("village") || text("county"), country: text("country"), code: text("countrycode").toUpperCase() || null, lat, lon }];
  });
}

/* Overpass, OpenStreetMap's query service, on a few public servers: the first that answers. */
const overpassServers = ["https://maps.mail.ru/osm/tools/overpass/api/interpreter", "https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter"];

/** Mosques within `metres` of a point, nearest first, from Overpass (every server asked at once; the first answer wins). */
export async function mosquesAround(lat: number, lon: number, metres: number): Promise<Found[]> {
  type Element = { lat?: number; lon?: number; center?: { lat: number; lon: number }; tags?: Record<string, string> };
  const query = `[out:json][timeout:25];nwr["amenity"="place_of_worship"]["religion"="muslim"](around:${Math.round(metres)},${lat.toFixed(5)},${lon.toFixed(5)});out center tags;`;
  const ask = async (server: string) => {
    const response = await fetch(server, { method: "POST", headers: { "User-Agent": "KimonoPrayer/1.0", "Content-Type": "application/x-www-form-urlencoded" }, body: new URLSearchParams({ data: query }), signal: AbortSignal.timeout(28_000) });
    if (!response.ok) throw new Error(`overpass ${response.status}`);
    const data = await response.json() as { elements?: Element[]; remark?: string };
    if (!data.elements || (data.remark && /error|timed out/i.test(data.remark))) throw new Error("overpass gave up");
    return data.elements;
  };
  let elements: Element[];
  try { elements = await Promise.any(overpassServers.map(ask)); } catch { throw new PrayerProblem(502, "Search didn't answer. Try again in a moment."); }
  const at = { lat, lon };
  return elements.flatMap((e) => {
    const t = e.tags ?? {}, y = e.lat ?? e.center?.lat, x = e.lon ?? e.center?.lon;
    const own = (t.name ?? "").trim(), name = (t["name:en"] ?? own).trim();
    if (!name || typeof y !== "number" || typeof x !== "number") return [];
    return [{ name, own: own || name, city: (t["addr:city"] ?? t["addr:town"] ?? "").trim(), country: "", code: (t["addr:country"] ?? "").toUpperCase() || null, lat: y, lon: x }];
  }).sort((a, b) => distance(at, a) - distance(at, b));
}

/** When Overpass is slow: mosques around a point by the words in their names, from Photon. */
export async function mosquesNamedAround(lat: number, lon: number, km: number): Promise<Found[]> {
  const d = km / 111, w = d / Math.max(.2, Math.cos(lat * Math.PI / 180));
  const bbox = [lon - w, lat - d, lon + w, lat + d].map((n) => n.toFixed(4)).join(",");
  const lists = await Promise.all(["mosque", "masjid", "mosquee", "islamic", "islamique", "musulman", "muslim"].map(async (q) => {
    const params = new URLSearchParams({ q, limit: "20", osm_tag: "amenity:place_of_worship", bbox, lat: String(lat), lon: String(lon), lang: "en" });
    const response = await fetch(`https://photon.komoot.io/api/?${params}`, { headers: { "User-Agent": agent }, signal: AbortSignal.timeout(8_000) }).catch(() => null);
    if (!response?.ok) return [];
    return ((await response.json()) as { features?: { properties?: Record<string, string | number>; geometry?: { coordinates?: [number, number] } }[] }).features ?? [];
  }));
  const at = { lat, lon }, ids = new Set<string>();
  return lists.flat().flatMap((f) => {
    const p = f.properties ?? {}, [x, y] = f.geometry?.coordinates ?? [];
    const id = `${p.osm_type}${p.osm_id}`, name = String(p.name ?? "").trim();
    if (!name || ids.has(id) || typeof y !== "number" || typeof x !== "number" || notMosque.test(folded(name))) return [];
    ids.add(id);
    return [{ name, own: name, city: String(p.city ?? p.town ?? p.village ?? "").trim(), country: String(p.country ?? ""), code: String(p.countrycode ?? "").toUpperCase() || null, lat: y, lon: x }];
  }).sort((a, b) => distance(at, a) - distance(at, b));
}

export type Town = { name: string; detail: string; code: string | null; lat: number; lon: number };

const townOf = (p: Record<string, string | number>, coordinates?: [number, number]): Town | null => {
  const [lon, lat] = coordinates ?? [];
  const name = String(p.city ?? p.name ?? "").trim();
  if (!name || typeof lat !== "number" || typeof lon !== "number") return null;
  return { name, detail: [p.state, p.country].filter(Boolean).join(", "), code: String(p.countrycode ?? "").toUpperCase() || null, lat, lon };
};

/** The city or town typed, when what was typed starts with its name ("montreal", "montreal qc"). */
export async function townNamed(text: string, near?: { lat: number; lon: number }): Promise<Town | null> {
  const params = new URLSearchParams({ q: text, limit: "1", lang: "en", layer: "city" });
  if (near) { params.set("lat", String(near.lat)); params.set("lon", String(near.lon)); }
  const response = await fetch(`https://photon.komoot.io/api/?${params}`, { headers: { "User-Agent": agent }, signal: AbortSignal.timeout(8_000) }).catch(() => null);
  if (!response?.ok) return null;
  const f = ((await response.json()) as { features?: { properties?: Record<string, string | number>; geometry?: { coordinates?: [number, number] } }[] }).features?.[0];
  const town = f ? townOf({ ...f.properties, city: f.properties?.name ?? "" }, f.geometry?.coordinates) : null;
  if (!town) return null;
  const typed = folded(text), named = folded(town.name);
  return typed === named || typed.startsWith(`${named} `) ? town : null;
}

/** Where an address is, roughly (its first match in OpenStreetMap), or null. */
export async function whereIs(address: string): Promise<{ lat: number; lon: number } | null> {
  const response = await fetch(`https://photon.komoot.io/api/?${new URLSearchParams({ q: address, limit: "1" })}`, { headers: { "User-Agent": agent }, signal: AbortSignal.timeout(4_000) }).catch(() => null);
  if (!response?.ok) return null;
  const at = ((await response.json().catch(() => ({}))) as { features?: { geometry?: { coordinates?: [number, number] } }[] }).features?.[0]?.geometry?.coordinates;
  return at ? { lat: at[1], lon: at[0] } : null;
}

/** The city or town a point is in. */
export async function townAt(lat: number, lon: number): Promise<Town | null> {
  const response = await fetch(`https://photon.komoot.io/reverse?lat=${lat}&lon=${lon}&lang=en&limit=1`, { headers: { "User-Agent": agent }, signal: AbortSignal.timeout(8_000) }).catch(() => null);
  if (!response?.ok) return null;
  const f = ((await response.json()) as { features?: { properties?: Record<string, string | number> }[] }).features?.[0];
  const p = f?.properties ?? {};
  return townOf({ ...p, city: p.city ?? p.town ?? p.village ?? "" }, [lon, lat]);
}

/** The mosque's Mawaqit page, when one of the addresses its name suggests is a mosque within 3 km of it. */
export async function mawaqitMatch(found: Found, seen: (slug: string) => boolean | undefined, note: (slug: string, exists: boolean) => void): Promise<PlaceRecord | null> {
  const guesses = [...new Set([found.own, found.name].flatMap((name) => [slugOf(name), slugOf(`${name} ${found.city}`)]))].filter((g) => g.length >= 4).slice(0, 4);
  for (const guess of guesses) {
    if (seen(guess) === false) continue;
    try {
      const data = await mawaqitPage(guess) as PrayerTimesLike & { name?: string; localisation?: string; latitude?: number; longitude?: number };
      note(guess, true);
      if (typeof data.latitude !== "number" || typeof data.longitude !== "number" || distance(found, { lat: data.latitude, lon: data.longitude }) > 3) continue;
      return { id: `mawaqit:${guess}`, kind: "mawaqit", name: (data.name || found.name).trim(), detail: data.localisation?.trim() || [found.city, found.country].filter(Boolean).join(", ") || null, url: `https://mawaqit.net/en/${guess}`, slug: guess, uuid: null, latitude: data.latitude, longitude: data.longitude };
    } catch (error) {
      if (error instanceof PrayerProblem && error.status === 404) note(guess, false);
    }
  }
  return null;
}

/* MasjidBox's own site search: three close matches at most, by name or address, with no position. */
type BoxFound = { slug?: string; name?: string; address?: string };

async function masjidboxSearch(text: string): Promise<BoxFound[]> {
  const response = await fetch(`https://api.masjidbox.com/1.0/masjidbox/landing/search?keyword=${encodeURIComponent(text)}`, {
    headers: { "User-Agent": "Mozilla/5.0", apikey: masjidboxKey }, signal: AbortSignal.timeout(8_000),
  });
  if (!response.ok) return [];
  const list = await response.json() as unknown;
  return Array.isArray(list) ? (list as BoxFound[]).filter((m) => m.slug && m.name) : [];
}

const boxPlace = (m: BoxFound): PlaceRecord => ({
  id: `masjidbox:${m.slug}`, kind: "masjidbox", name: m.name!.trim(), detail: m.address?.trim() || null, url: `https://masjidbox.com/prayer-times/${m.slug}`, slug: m.slug!,
});

/** MasjidBox masjids for what was typed, when they have a word of it in their name or address. */
export async function masjidboxFind(text: string): Promise<PlaceRecord[]> {
  const asked = words(text);
  return (await masjidboxSearch(text).catch(() => []))
    .filter((m) => [...words(`${m.name} ${m.address ?? ""}`)].some((w) => asked.has(w)))
    .map(boxPlace);
}

/* Words too common in mosques' names to tell two apart. */
const common = new Set(["masjid", "masjed", "mosque", "mosquee", "mosquees", "jamia", "jame", "the", "and", "for", "des", "islamic", "islamique", "islam", "center", "centre", "culturel", "cultural", "culture", "community", "communaute", "communautaire", "musulman", "musulmane", "muslim", "muslims", "association", "society", "foundation", "fondation", "quebec", "canada"]);

/** The words that tell a mosque's name apart: not "masjid", "islamic", "centre" and the like. */
export function words(text: string) { return new Set(slugOf(text).split("-").filter((w) => w.length >= 3 && !common.has(w))); }

/** The mosque's MasjidBox page, when one there shares a word of its name and has its city in its address. */
export async function masjidboxMatch(found: Found): Promise<PlaceRecord | null> {
  if (!found.city) return null;
  const city = slugOf(found.city);
  const own = new Set([...words(found.name), ...words(found.own)]);
  for (const query of [...new Set([`${found.name} ${found.city}`, found.name, found.own])]) {
    const hit = (await masjidboxSearch(query).catch(() => [])).find((m) =>
      slugOf(m.address ?? "").includes(city) && [...words(m.name!)].some((w) => own.has(w)));
    if (hit) return boxPlace(hit);
  }
  return null;
}

/** Times calculated where a found mosque stands, in its own time zone. */
export function calculatedAt(found: Found): PlaceRecord | null {
  let zone: string;
  try { zone = tzlookup(found.lat, found.lon); } catch { return null; }
  if (!validZone(zone)) return null;
  const place = calculatedPlace(found.lat, found.lon, zone, found.name, found.code);
  return { ...place, detail: [[found.city, found.country].filter(Boolean).join(", "), place.detail].filter(Boolean).join(" · ") };
}
