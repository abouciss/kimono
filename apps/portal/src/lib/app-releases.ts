import "server-only";

import { createHash, randomUUID } from "node:crypto";
import { mkdir, readFile, rename, stat, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { serialize } from "./serial";
import { stateDir } from "./state";
import { runningVersion } from "./kimono-release";
import type { AppPlatform, AppRelease } from "./app-updates";
import type { MobileApp } from "./mobile-app";

/*
 * The Kimono phone app as each Kimono release ships it: the release workflow
 * builds both apps (or, when they haven't changed, offers the last builds
 * again), attaches the Android package and a note of each build to the
 * GitHub release, and sends the iPhone build to TestFlight. The Portal
 * offers the builds that came with the version it runs; the only thing left
 * to an admin is whether phones must install them before carrying on.
 */

const directory = join(stateDir, "app-releases");
const indexPath = join(directory, "releases.json");
/** The biggest package the Portal takes. */
export const maxPackageBytes = 400 * 1024 * 1024;
/** Where iPhones update: TestFlight. */
export const iosLink = "itms-beta://";

/**
 * What's kept: each platform's minimum build (a phone older than it must
 * update), and every build the Portal has offered, by `platform:build`, with
 * its version, so the minimum can be picked by name after newer ones ship.
 * `required` is the older per-build switch, read once as the minimum.
 */
type Index = { minimum: Partial<Record<AppPlatform, number | null>>; seen: Record<string, string>; required: Record<string, boolean> };

async function readIndex(): Promise<Index> {
  try {
    const parsed = JSON.parse(await readFile(indexPath, "utf8")) as Partial<Index>;
    const object = <T,>(value: T | undefined) => (value && typeof value === "object" ? value : {}) as T;
    return { minimum: object(parsed.minimum), seen: object(parsed.seen), required: object(parsed.required) };
  } catch {
    return { minimum: {}, seen: {}, required: {} };
  }
}

/** A platform's minimum build: the one set, or else the newest build once switched to required. */
function minimumOf(index: Index, platform: AppPlatform): number | null {
  if (platform in index.minimum) return index.minimum[platform] ?? null;
  const required = Object.entries(index.required).filter(([k, on]) => on && k.startsWith(`${platform}:`)).map(([k]) => Number(k.split(":")[1]));
  return required.length ? Math.max(...required) : null;
}

const key = (platform: AppPlatform, build: number) => `${platform}:${build}`;

/**
 * The builds that came with this Kimono's release, as phones are offered them;
 * each platform's minimum build; and every build offered so far, newest first.
 */
export async function readReleases({ fresh = false } = {}): Promise<{
  releases: AppRelease[];
  iosLink: string;
  minimum: Record<AppPlatform, number | null>;
  seen: { platform: AppPlatform; build: number; version: string }[];
}> {
  const [index, ...found] = await Promise.all([readIndex(), releasedBuild("android", fresh), releasedBuild("ios", fresh)]);
  const releases = found.filter((r): r is Released => r !== null).map((r) => ({ ...r, required: false }));
  if (releases.some((r) => index.seen[key(r.platform, r.build)] !== r.version)) {
    await serialize(indexPath, async () => {
      const latest = await readIndex();
      for (const r of releases) latest.seen[key(r.platform, r.build)] = r.version;
      await write(latest);
    }).catch((error) => console.warn("Could not note this release's phone builds:", error instanceof Error ? error.message : error));
    for (const r of releases) index.seen[key(r.platform, r.build)] = r.version;
  }
  const seen = Object.entries(index.seen).map(([k, version]) => {
    const [platform, build] = k.split(":");
    return { platform: platform as AppPlatform, build: Number(build), version };
  }).filter((s) => (s.platform === "android" || s.platform === "ios") && Number.isInteger(s.build)).sort((a, b) => b.build - a.build);
  return { releases, iosLink, minimum: { android: minimumOf(index, "android"), ios: minimumOf(index, "ios") }, seen };
}

/*
 * Each platform's note on the GitHub release (kimono-android.json, with the
 * package beside it; kimono-ios.json once TestFlight has the build). Looked
 * up now and then; not finding one only means nothing is offered.
 */
const repository = process.env.KIMONO_REPOSITORY || "kimonoapps/kimono";
type Released = AppRelease & { source?: string };
const lookedUp = new Map<AppPlatform, { at: number; version: string; release: Released | null }>();

const lookingUp = new Map<AppPlatform, Promise<Released | null>>();

async function releasedBuild(platform: AppPlatform, fresh = false): Promise<Released | null> {
  const version = runningVersion();
  if (!version || process.env.KIMONO_UPDATE_CHECK === "off") return null;
  const last = lookedUp.get(platform);
  /* Found: kept six hours. Not found (still building, say): asked again after five minutes. */
  if (!fresh && last && last.version === version && Date.now() - last.at < (last.release ? 6 * 60 : 5) * 60 * 1000) return last.release;
  /* One lookup per platform at a time, shared by whoever asks meanwhile. */
  const running = lookingUp.get(platform);
  if (running) return running;
  const work = lookUp(platform, version).finally(() => lookingUp.delete(platform));
  lookingUp.set(platform, work);
  return work;
}

async function lookUp(platform: AppPlatform, version: string): Promise<Released | null> {
  let release: Released | null = null;
  try {
    const base = `https://github.com/${repository}/releases/download/v${version}`;
    const response = await fetch(`${base}/kimono-${platform}.json`, { headers: { "User-Agent": "kimono-portal" }, cache: "no-store", signal: AbortSignal.timeout(5000) });
    if (response.ok) {
      const about = await response.json() as { version?: unknown; build?: unknown; file?: unknown; size?: unknown; sha256?: unknown };
      /* A release that left the phone app alone offers the earlier build again, under its own version. */
      const appVersion = typeof about.version === "string" && /^\d+\.\d+\.\d+$/.test(about.version) ? about.version : null;
      const common = { version: appVersion ?? version, build: about.build as number, required: false, notes: "", publishedAt: 0, publishedBy: "kimono" };
      if (!appVersion || !Number.isInteger(about.build)) release = null;
      else if (platform === "ios") release = { platform, ...common };
      else if (typeof about.file === "string" && /^[\w.-]+\.apk$/.test(about.file) && typeof about.sha256 === "string" && /^[0-9a-f]{64}$/.test(about.sha256)) {
        release = {
          platform, ...common,
          size: typeof about.size === "number" ? about.size : undefined, sha256: about.sha256, file: `kimono-${about.build}.apk`,
          source: `${base}/${about.file}`,
        };
      }
    }
  } catch (error) {
    console.warn(`Could not look up this release's ${platform} app:`, error instanceof Error ? error.message : error);
  }
  lookedUp.set(platform, { at: Date.now(), version, release });
  return release;
}

async function write(index: Index) {
  await mkdir(directory, { recursive: true, mode: 0o700 });
  const temporary = `${indexPath}.${randomUUID()}.new`;
  await writeFile(temporary, `${JSON.stringify(index, null, 2)}\n`, { mode: 0o600 });
  await rename(temporary, indexPath);
}

/** The oldest build phones may stay on (null: none); older ones must update before carrying on. */
export async function setMinimum(platform: AppPlatform, build: number | null) {
  const { releases, seen } = await readReleases();
  const current = releases.find((r) => r.platform === platform);
  if (build !== null && (!current || build > current.build || !seen.some((s) => s.platform === platform && s.build === build))) throw new Error("That version isn't out.");
  await serialize(indexPath, async () => {
    const index = await readIndex();
    index.minimum[platform] = build;
    await write(index);
  });
}

/** An Android package's path and size, for downloading. */
export async function packageFor(build: number): Promise<{ path: string; size: number; version: string } | null> {
  const release = (await readReleases()).releases.find((r) => r.platform === "android" && r.build === build && r.file);
  if (!release?.file) return null;
  const path = join(directory, release.file);
  let info = await stat(path).catch(() => null);
  const source = (release as Partial<Released>).source;
  if (!info && source && release.sha256) {
    await fetchPackage(source, path, release.sha256);
    info = await stat(path).catch(() => null);
  }
  return info ? { path, size: info.size, version: release.version } : null;
}

/* The release's own package, fetched from GitHub the first time a phone asks, checked, and kept. One fetch at a time per package. */
const fetching = new Map<string, Promise<void>>();

function fetchPackage(source: string, path: string, sha256: string): Promise<void> {
  const running = fetching.get(path);
  if (running) return running;
  const work = (async () => {
    const response = await fetch(source, { headers: { "User-Agent": "kimono-portal" }, signal: AbortSignal.timeout(120_000) });
    if (!response.ok) throw new Error(`GitHub answered ${response.status}`);
    const bytes = new Uint8Array(await response.arrayBuffer());
    if (bytes.byteLength > maxPackageBytes) throw new Error("The package is too big.");
    if (createHash("sha256").update(bytes).digest("hex") !== sha256) throw new Error("The package didn't match its checksum.");
    await mkdir(directory, { recursive: true, mode: 0o700 });
    const temporary = `${path}.${randomUUID()}.part`;
    await writeFile(temporary, bytes, { mode: 0o600 });
    await rename(temporary, path);
  })().catch((error) => {
    console.warn("Could not fetch this release's Android app:", error instanceof Error ? error.message : error);
  }).finally(() => fetching.delete(path));
  fetching.set(path, work);
  return work;
}

/*
 * Phone apps of Kimono's own besides the main one (Kimono Watch), built with
 * each release: kimono-{name}-android.json beside its .apk. The package the
 * running version came with, for an app definition's mobileApp.
 */
type Companion = { url: string; version: string; sha256: string; build?: number; size?: number };
const companions = new Map<string, { at: number; version: string; found: Companion | null }>();
export async function companionAndroid(name: string): Promise<Companion | null> {
  const version = runningVersion();
  if (!version || !/^[a-z][a-z0-9-]*$/.test(name) || process.env.KIMONO_UPDATE_CHECK === "off") return null;
  const last = companions.get(name);
  if (last && last.version === version && Date.now() - last.at < (last.found ? 6 * 60 : 5) * 60 * 1000) return last.found;
  let found: Companion | null = null;
  try {
    const base = `https://github.com/${repository}/releases/download/v${version}`;
    const response = await fetch(`${base}/kimono-${name}-android.json`, { headers: { "User-Agent": "kimono-portal" }, cache: "no-store", signal: AbortSignal.timeout(5000) });
    if (response.ok) {
      const about = await response.json() as { version?: unknown; build?: unknown; size?: unknown; file?: unknown; sha256?: unknown };
      if (typeof about.version === "string" && /^\d+\.\d+\.\d+$/.test(about.version) && typeof about.file === "string" && /^[\w.-]+\.apk$/.test(about.file)
        && typeof about.sha256 === "string" && /^[0-9a-f]{64}$/.test(about.sha256)) found = {
          url: `${base}/${about.file}`, version: about.version, sha256: about.sha256,
          build: typeof about.build === "number" && Number.isInteger(about.build) ? about.build : undefined,
          size: typeof about.size === "number" ? about.size : undefined,
        };
    }
  } catch (error) {
    console.warn(`Could not look up this release's ${name} app:`, error instanceof Error ? error.message : error);
  }
  companions.set(name, { at: Date.now(), version, found });
  return found;
}

/** An app whose phone app comes with Kimono's release, with that release's package filled in. */
export async function withReleasedPhoneApp<T extends { mobileApp?: MobileApp }>(app: T): Promise<T> {
  const name = app.mobileApp?.kimonoRelease;
  if (!app.mobileApp || !name) return app;
  const found = await companionAndroid(name);
  return { ...app, mobileApp: { ...app.mobileApp, androidUrl: found?.url, androidSha256: found?.sha256 } };
}
