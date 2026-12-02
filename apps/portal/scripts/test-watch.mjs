import test from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import * as model from '../src/lib/watch/model.ts';
import * as labels from '../src/lib/watch/labels.ts';
import * as releases from '../src/lib/watch/releases.ts';
import * as token from '../src/lib/watch/token.ts';
import * as tmdb from '../src/lib/watch/tmdb.ts';
import * as anime from '../src/lib/watch/anime.ts';
import * as streams from '../src/lib/watch/streams.ts';
import * as hls from '../src/lib/watch/hls.ts';
import * as party from '../src/lib/watch/together.ts';
import * as friends from '../src/lib/watch/friends.ts';
import * as startRing from '../src/app/(shell)/watch/start.ts';
import * as flow from '../src/lib/watch/flow.ts';
import * as screens from '../src/lib/watch/screens.ts';
import * as trickplay from '../src/lib/watch/trickplay.ts';
import { existsSync, mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const day = 24 * 60 * 60 * 1000;
function fresh() {
  const db = new DatabaseSync(':memory:');
  model.migrate(db);
  return db;
}
const title = (over = {}) => ({
  id: 'tv-1', kind: 'series', tmdbId: 1, imdbId: 'tt1', anilistId: null, malId: null, name: 'Kotori', overview: '', year: 2026, age: '16+',
  genres: [], moods: [], shelf: 'Anime', poster: null, backdrop: null, logo: null, runtime: 24, popularity: 1, status: 'Returning Series',
  nextAirDate: null, seasonCount: 1, cast: [], fetchedAt: Date.now(), ...over,
});
const ep = (season, number, over = {}) => ({ titleId: 'tv-1', season, number, name: `E${number}`, overview: '', still: null, runtime: 24, airDate: '2026-01-01', filler: false, recap: false, ...over });
const kotori = () => [1, 2, 3, 4].map((n) => ep(1, n)).concat([ep(1, 5, { filler: true }), ep(1, 6, { filler: true }), ep(1, 7), ep(1, 8)]);
const at = (season, episode, position, duration, updatedAt) => ({ titleId: 'tv-1', season, episode, position, duration, updatedAt });

/* ───── Releases ───── */

const tv = { client: 'android-tv', maxHeight: 2160, hdr: ['hdr10', 'dv'], dvProfiles: [5, 8], codecs: ['h264', 'hevc'], passthrough: ['eac3', 'truehd'] };
const sdrTv = { ...tv, hdr: [], dvProfiles: [] };
const hdrTv = { ...tv, hdr: ['hdr10'], dvProfiles: [] };
const phone = { client: 'android', maxHeight: 2400, hdr: ['hdr10'], dvProfiles: [], codecs: ['h264', 'hevc'], passthrough: [] };
const R = (name, extra = {}) => releases.parseRelease({ url: `https://up/${encodeURIComponent(name)}`, name, ...extra });

test('release names are read the way people write them', () => {
  const web = R('Show.S01E02.2160p.WEB-DL.DV.HDR10.DDP5.1.Atmos.H.265-GRP ⚡', { bytes: 9 * 1024 ** 3 });
  assert.equal(web.height, 2160);
  assert.equal(web.source, 'web-dl');
  assert.equal(web.codec, 'hevc');
  assert.deepEqual(web.hdr, ['hdr10', 'dv']);
  assert.equal(web.dvProfile, 8, 'DV with HDR10 from the web is a profile 8 hybrid');
  assert.equal(web.audio, 'eac3');
  assert.equal(web.atmos, true);
  assert.equal(web.channels, '5.1');
  assert.equal(web.cached, true);
  assert.equal(R('Film.2024.2160p.WEB-DL.DV.H.265').dvProfile, 5, 'DV alone from the web is profile 5');
  const disc = R('Film.2024.2160p.UHD.BluRay.REMUX.DV.TrueHD.7.1.Atmos-GRP');
  assert.equal(disc.source, 'remux');
  assert.equal(disc.dvProfile, 7);
  assert.ok(disc.hdr.includes('hdr10'), 'profile 7 always has HDR10 under it');
  assert.equal(disc.audio, 'truehd');
  assert.equal(R('Film 2024 HDCAM x264').junk, true);
  assert.equal(R('Film 1080p WEB-DL', { description: '💾 4.2 GB' }).bytes, Math.round(4.2 * 1024 ** 3));
  assert.equal(R('Film 1080p [RD download]').cached, false);
  assert.equal(R('Film 1080p usenet').service, 'usenet');
});

test('a version reframed from the film as shot ranks below it, even a size smaller', () => {
  for (const n of ['Film.1999.1080p.Open.Matte.WEB-DL.H.264', 'Film.1999.Pan.and.Scan.720p', 'Naruto 001 1080p 16x9 Crop', 'Naruto.S01E01.1080p.Stretched.x265'])
    assert.equal(R(n).reframed, true, n);
  for (const n of ['Film.1999.1080p.BluRay.x264', 'Film.1999.IMAX.2160p.WEB-DL', 'Film 1999 DTS-HD MA 5.1', 'Naruto 001 4x3 DVD', 'Show 1995 FullScreen DVDRip'])
    assert.equal(R(n).reframed, false, n);
  const tv = releases.cleanDevice({ client: 'android-tv', codecs: ['h264', 'hevc'] });
  const [first] = releases.rank([R('Film.1999.2160p.Open.Matte.WEB-DL.H.265'), R('Film.1999.1080p.BluRay.x264')], tv, 'auto', 120);
  assert.equal(first.reframed, false);
});

test("a 16:9 copy of a 4:3 show, as measured when it played, ranks below the show as made", () => {
  assert.equal(releases.expectedShape('series', 2002), 4 / 3, 'TV from before 2006 is 4:3');
  assert.equal(releases.expectedShape('series', 2012), null);
  assert.equal(releases.expectedShape('movie', 1960), null, 'films come in any shape');
  const crop = R('[Judas] Naruto - S01E01 (001).mkv 1080p x265'), made = R('[Anime Time] Naruto - 001 1080p x265');
  crop.url = 'https://x/crop'; made.url = 'https://x/made';
  const shapes = { 'https://x/crop': 16 / 9, 'https://x/made': 1432 / 1080 };
  const framing = { expected: 4 / 3, shapeOf: (url) => shapes[url] ?? null };
  const phone = releases.cleanDevice({ client: 'android' });
  assert.equal(releases.rank([crop, made], phone, 'auto', 23, 'ja', {}, framing)[0], made);
  /* A cached 1080p Blu-ray crop against a 480p DVD as made: points alone put the crop first. */
  const bigCrop = { ...R('Naruto.S01E01.1080p.BluRay.x265-Group'), url: 'https://x/crop', cached: true }, dvd = { ...R('Naruto.S01E01.480p.DVDRip.x264-Group'), url: 'https://x/made' };
  assert.equal(releases.rank([bigCrop, dvd], phone, 'auto', 23, 'ja', {}, framing)[0], dvd, 'the show as made, even at 480p');
  assert.equal(hls.displayAspect(probeOf([vstream({ width: 720, height: 480, sample_aspect_ratio: '8:9' })])), 4 / 3);
});

test('profile 5 never reaches a screen that would show it purple and green', () => {
  const p5 = R('Film.2160p.WEB-DL.DV.H.265 ⚡');
  assert.equal(releases.unplayable(p5, tv, 120), null);
  assert.match(releases.unplayable(p5, hdrTv, 120), /Dolby Vision/);
  assert.match(releases.unplayable(p5, phone, 120), /Dolby Vision/);
});

test('full-size remuxes only at home; nothing bigger than the connection; no codec the device lacks', () => {
  const remux = R('Film.2160p.BluRay.REMUX.HEVC ⚡', { bytes: 60 * 1024 ** 3 });
  assert.match(releases.unplayable(remux, tv, 120), /at home/);
  assert.equal(releases.unplayable(remux, { ...tv, lan: true }, 120), null);
  const web = R('Film.2160p.WEB-DL.HEVC ⚡', { bytes: 20 * 1024 ** 3 });
  assert.match(releases.unplayable(web, { ...tv, mbps: 15 }, 120), /connection/);
  assert.match(releases.unplayable(R('Film.1080p.WEB-DL.AV1 ⚡'), phone, 120), /AV1/);
  assert.match(releases.unplayable(R('Film.1080p.WEB-DL [RD download]'), phone, 120), /not ready/);
});

test('a phone gets 1080p, a 4K TV gets 4K with the best HDR it shows', () => {
  const all = [
    R('Film.2160p.WEB-DL.DV.HDR10.DDP5.1.Atmos.H.265 ⚡', { bytes: 18 * 1024 ** 3 }),
    R('Film.2160p.WEB-DL.HDR10.DDP5.1.H.265 ⚡', { bytes: 16 * 1024 ** 3 }),
    R('Film.2160p.WEB-DL.DV.H.265 ⚡', { bytes: 15 * 1024 ** 3 }),
    R('Film.1080p.WEB-DL.DDP5.1.H.264 ⚡', { bytes: 5 * 1024 ** 3 }),
    R('Film.720p.WEB-DL.AAC.H.264 ⚡', { bytes: 1.5 * 1024 ** 3 }),
  ];
  assert.equal(releases.rank(all, phone, 'auto', 120)[0].height, 1080);
  const onTv = releases.rank(all, tv, 'auto', 120)[0];
  assert.equal(onTv.height, 2160);
  assert.ok(onTv.hdr.includes('dv') && onTv.atmos);
  const onHdr = releases.rank(all, hdrTv, 'auto', 120);
  assert.ok(onHdr.every((r) => r.dvProfile !== 5));
  assert.ok(onHdr[0].hdr.includes('hdr10') && onHdr[0].height === 2160);
  assert.equal(releases.rank(all, sdrTv, 'auto', 120)[0].height, 2160, 'SDR 4K TV still gets 4K, tone-mapped');
  assert.equal(releases.rank(all, tv, 'saver', 120)[0].height, 720);
  assert.equal(releases.describe(onTv), '4K · Dolby Vision · Atmos · 18 GB');
  assert.deepEqual(releases.badges(onTv), ['4K', 'Dolby Vision', 'Dolby Atmos']);
});

test('a device the API knows nothing about is a 1080p SDR phone', () => {
  const d = releases.cleanDevice({ client: 'bogus', codecs: ['vp9'], hdr: ['dv', 'nope'], dvProfiles: [5, 9] });
  assert.equal(d.client, 'android');
  assert.equal(d.maxHeight, 1080);
  assert.deepEqual(d.codecs, ['h264', 'hevc']);
  assert.deepEqual(d.hdr, ['dv']);
  assert.deepEqual(d.dvProfiles, [5]);
  assert.equal(releases.cleanDevice({ client: 'android-tv' }).maxHeight, 2160);
});

/* ───── Stream tokens ───── */

test('a stream token opens only with its key, unaltered and in time', () => {
  const key = randomBytes(32);
  const grant = { url: 'https://debrid.example/file.mkv', username: 'akram', expiresAt: Date.now() + 1000 };
  const sealed = token.sealStream(key, grant);
  assert.ok(!sealed.includes('debrid'), 'the upstream address is unreadable');
  assert.deepEqual(token.openStream(key, sealed), grant);
  assert.equal(token.openStream(randomBytes(32), sealed), null);
  const [iv, body, tag] = sealed.split('.');
  assert.equal(token.openStream(key, `${iv}.${body.slice(0, -2)}AA.${tag}`), null);
  assert.equal(token.openStream(key, sealed, Date.now() + 5000), null);
});

/* ───── Where someone is ───── */

test('the next episode steps over filler only for people who skip it', () => {
  const eps = kotori();
  assert.deepEqual(labels.nextEpisode(eps, { season: 1, episode: 4 }, 'ask'), { season: 1, episode: 5, skipped: 0 });
  assert.deepEqual(labels.nextEpisode(eps, { season: 1, episode: 4 }, 'skip'), { season: 1, episode: 7, skipped: 2 });
  assert.equal(labels.nextEpisode(eps, { season: 1, episode: 8 }, 'ask'), null);
  const unaired = eps.concat([ep(1, 9, { airDate: '2099-01-01' })]);
  assert.equal(labels.nextEpisode(unaired, { season: 1, episode: 8 }, 'ask'), null, 'not before it airs');
});

test('filler ahead is named once, with where canon picks up', () => {
  assert.deepEqual(labels.fillerAhead(kotori(), { season: 1, episode: 4 }), { first: { season: 1, episode: 5 }, count: 2, canon: { season: 1, episode: 7 } });
  assert.equal(labels.fillerAhead(kotori(), { season: 1, episode: 2 }), null);
});

test('resume goes to the half-watched episode, else the one after the last finished', () => {
  const eps = kotori();
  assert.deepEqual(labels.resumePoint(eps, [], 'ask'), { season: 1, episode: 1, position: 0, started: false });
  assert.deepEqual(labels.resumePoint(eps, [at(1, 3, 600, 1440, 2)], 'ask'), { season: 1, episode: 3, position: 600, started: true });
  assert.deepEqual(labels.resumePoint(eps, [at(1, 3, 1430, 1440, 1), at(1, 4, 1400, 1440, 2)], 'skip'), { season: 1, episode: 7, position: 0, started: true });
  assert.equal(labels.resumePoint(eps, [at(1, 8, 1440, 1440, 3)], 'ask').episode, 8, 'caught up: the last one');
});

test('the season tracker counts what is left, leaving out skipped filler', () => {
  const eps = kotori();
  const progress = [1, 2, 3].map((n) => at(1, n, 1440, 1440, n)).concat([at(1, 4, 720, 1440, 4)]);
  const t = labels.seasonTracker(eps, progress, { season: 1, episode: 4 }, 'skip');
  assert.equal(t.left, 3, 'E4, E7, E8');
  assert.deepEqual(t.marks.map((m) => m.state), ['done', 'done', 'done', 'open', 'skip', 'skip', 'open', 'open']);
  assert.equal(t.marks[3].fraction, 0.5);
  assert.equal(labels.seasonTracker(eps, progress, { season: 1, episode: 4 }, 'watch').left, 5);
});

test('"New episode" only for people watching; "New season" for everyone', () => {
  const now = Date.parse('2026-03-10');
  const week = [ep(1, 1, { airDate: '2026-01-01' }), ep(1, 2, { airDate: '2026-03-08' })];
  assert.equal(labels.badge(title(), week, true, now), 'New episode');
  assert.equal(labels.badge(title(), week, false, now), null);
  assert.equal(labels.badge(title(), [ep(2, 1, { airDate: '2026-03-05' })], false, now), 'New season');
  assert.equal(labels.badge(title({ kind: 'movie' }), week, true, now), null);
});

/* ───── The database ───── */

test('progress is kept per person, and recent titles come one each, newest first', () => {
  const db = fresh();
  model.saveProgress(db, 'akram', { titleId: 'tv-1', season: 1, episode: 1, position: 100, duration: 1440 }, 1);
  model.saveProgress(db, 'akram', { titleId: 'tv-1', season: 1, episode: 2, position: 50, duration: 1440 }, 3);
  model.saveProgress(db, 'akram', { titleId: 'movie-2', season: 0, episode: 0, position: 10, duration: 6000 }, 2);
  model.saveProgress(db, 'sam', { titleId: 'tv-9', season: 1, episode: 1, position: 10, duration: 1440 }, 5);
  assert.deepEqual(model.recentTitles(db, 'akram').map((p) => [p.titleId, p.episode]), [['tv-1', 2], ['movie-2', 0]]);
  model.saveProgress(db, 'akram', { titleId: 'tv-1', season: 1, episode: 2, position: 9999, duration: 1440 }, 4);
  assert.equal(model.progressOf(db, 'akram', 'tv-1')[1].position, 1440, 'never past the end');
  assert.throws(() => model.saveProgress(db, 'akram', { titleId: 'tv-1', season: 1, episode: 1, position: 1, duration: 0 }), /duration/);
  assert.equal(model.finished({ position: 1330, duration: 1440 }), true, 'inside the last two minutes');
});

test('a refresh keeps filler flags, and MyAnimeList numbering lands across seasons', () => {
  const db = fresh();
  model.putTitle(db, title());
  model.putSeasons(db, 'tv-1', [{ number: 1, name: 'S1', episodeCount: 2, airDate: null, poster: null }, { number: 2, name: 'S2', episodeCount: 2, airDate: null, poster: null }]);
  model.putEpisodes(db, 'tv-1', 1, [ep(1, 1), ep(1, 2)]);
  model.putEpisodes(db, 'tv-1', 2, [ep(2, 1), ep(2, 2)]);
  model.markFillers(db, 'tv-1', [{ absolute: 3, filler: true, recap: false }, { absolute: 4, filler: false, recap: true }]);
  assert.deepEqual(model.episodesOf(db, 'tv-1', 2).map((e) => [e.filler, e.recap]), [[true, false], [false, true]]);
  model.putEpisodes(db, 'tv-1', 2, [ep(2, 1), ep(2, 2)]);
  assert.equal(model.episodesOf(db, 'tv-1', 2)[0].filler, true, 'kept through a refresh');
  assert.ok(model.seasonsOf(db, 'tv-1')[1].fetchedAt > 0);
});

test('stubs from lists never overwrite a full title, and staleness follows airing', () => {
  assert.equal(model.isStale(title({ fetchedAt: Date.now() - 2 * day })), true, 'airing: a day');
  assert.equal(model.isStale(title({ status: 'Ended', fetchedAt: Date.now() - 2 * day })), false, 'ended: a week');
  assert.equal(model.isStale(title({ kind: 'movie', fetchedAt: Date.now() - 20 * day })), false, 'films: a month');
  assert.throws(() => model.parseTitleId('tv-x'), /isn't a title/);
  assert.deepEqual(model.parseTitleId('movie-603'), { kind: 'movie', tmdbId: 603 });
});

test('settings are cleaned, keeping what was not sent', () => {
  const db = fresh();
  assert.equal(model.prefsOf(db, 'a').fillers, 'ask');
  model.savePrefs(db, 'a', { fillers: 'skip', quality: '4k', fallbackLanguage: 'ja', autoplayNext: 'yes' });
  const p = model.prefsOf(db, 'a');
  assert.equal(p.fillers, 'skip');
  assert.equal(p.quality, 'auto', 'unknown quality ignored');
  assert.equal(p.fallbackLanguage, 'ja');
  assert.equal(p.autoplayNext, true);
  model.savePrefs(db, 'a', { quality: '1080' });
  assert.equal(model.prefsOf(db, 'a').fillers, 'skip');
});

test('the cache forgets on time', () => {
  const db = fresh();
  model.keep(db, 'k', [1, 2], 1000, 0);
  assert.deepEqual(model.cached(db, 'k', 500), [1, 2]);
  assert.equal(model.cached(db, 'k', 1500), null);
});

/* ───── Sources ───── */

test('age ratings from any country land on one scale', () => {
  assert.equal(tmdb.kimonoAge('TV-MA'), '18+');
  assert.equal(tmdb.kimonoAge('PG-13'), '13+');
  assert.equal(tmdb.kimonoAge('R'), '16+');
  assert.equal(tmdb.kimonoAge('TV-Y7'), '7+');
  assert.equal(tmdb.kimonoAge('FSK 16'), '16+');
  assert.equal(tmdb.kimonoAge(''), '');
});

test("TMDB's details become a title, anime spotted by genre and country", () => {
  const t = tmdb.titleFromTmdb({
    id: 95479, name: 'Jujutsu Kaisen', overview: 'Curses.', first_air_date: '2020-10-03', genres: [{ id: 16, name: 'Animation' }], origin_country: ['JP'],
    content_ratings: { results: [{ iso_3166_1: 'US', rating: 'TV-MA' }] }, external_ids: { imdb_id: 'tt12343534' },
    images: { logos: [{ iso_639_1: 'ja', file_path: '/ja.png' }, { iso_639_1: 'en', file_path: '/en.png' }] },
    aggregate_credits: { cast: [{ name: 'A' }, { name: 'B' }] }, number_of_seasons: 2, status: 'Returning Series', next_episode_to_air: { air_date: '2026-12-01' },
  }, 'series', 'US', 5);
  assert.equal(t.id, 'tv-95479');
  assert.equal(t.shelf, 'Anime');
  assert.equal(t.age, '18+');
  assert.equal(t.logo, '/en.png');
  assert.equal(t.imdbId, 'tt12343534');
  assert.equal(t.nextAirDate, '2026-12-01');
  assert.equal(tmdb.stubFromTmdb({ media_type: 'person', id: 1 }), null);
  assert.equal(tmdb.stubFromTmdb({ media_type: 'movie', id: 2, title: 'X' }).fetchedAt, 0, 'a stub is stale at once');
});

test('the anime map finds a show by TMDB, TVDB or IMDb, seasons in order, films apart', () => {
  const map = anime.indexAnimeMap([
    { anilist_id: 20, mal_id: 20, themoviedb_id: 46260, type: 'TV' },
    { anilist_id: 113415, mal_id: 40748, thetvdb_id: 377543, type: 'TV', season: { tvdb: 1 } },
    { anilist_id: 145064, mal_id: 51009, thetvdb_id: 377543, type: 'TV', season: { tvdb: 2 } },
    { anilist_id: 131573, mal_id: 48561, thetvdb_id: 377543, type: 'MOVIE' },
    { anilist_id: 1, mal_id: 1, imdb_id: 'tt0213338', type: 'TV' },
    { kitsu_id: 5 },
  ]);
  assert.deepEqual(anime.animeEntriesFor(map, { kind: 'series', tmdbId: 46260 }).map((e) => e.malId), [20]);
  assert.deepEqual(anime.animeEntriesFor(map, { kind: 'series', tmdbId: 1, tvdbId: 377543 }).map((e) => [e.season, e.malId]), [[1, 40748], [2, 51009]]);
  assert.deepEqual(anime.animeEntriesFor(map, { kind: 'series', tmdbId: 1, imdbId: 'tt0213338' }).map((e) => e.malId), [1]);
  assert.deepEqual(anime.animeEntriesFor(map, { kind: 'series', tmdbId: 999 }), []);
  assert.deepEqual(anime.moodsFrom([{ name: 'Tragedy', rank: 90 }, { name: 'Twist', rank: 95, isMediaSpoiler: true }, { name: 'Iyashikei', rank: 40 }]), ['Tragedy']);
  assert.deepEqual(anime.fillerFlags([{ mal_id: 1 }, { mal_id: 26, filler: true }, { mal_id: 27, recap: true }]), [{ number: 26, filler: true, recap: false }, { number: 27, filler: false, recap: true }]);
});

test("an addon's answer becomes releases; torrent hashes and links out are left out", () => {
  assert.equal(streams.addonBase('http://aiostreams:3000/stremio/u/p/manifest.json'), 'http://aiostreams:3000/stremio/u/p');
  assert.equal(streams.stremioId('tt1', 1, 2), 'tt1:1:2');
  assert.equal(streams.stremioId('tt1'), 'tt1');
  /* A search turned away for coming too often is an error entry, not a 429: incomplete and refused, never "no copy". */
  const refusedBody = { streams: [{ name: '[❌] AIOStreams', description: 'Rate Limit Exceeded', streamData: { type: 'error' } }] };
  assert.equal(streams.searchRefused(refusedBody), true);
  assert.equal(streams.searchErrors(refusedBody), 1);
  assert.equal(streams.searchRefused({ streams: [{ name: '[❌] Torrentio', description: 'Timed out' }] }), false);
  assert.equal(streams.searchRefused({ streams: [] }), false);
  const found = streams.releasesFrom({ streams: [
    { name: '[RD+] 4K', description: 'Show S01E02 2160p WEB-DL HDR10 HEVC', url: 'https://rd.example/1', behaviorHints: { filename: 'Show.S01E02.2160p.mkv', videoSize: 8e9 } },
    { name: 'P2P', infoHash: 'abc' },
    { name: 'web', externalUrl: 'https://example.com' },
  ] });
  assert.equal(found.length, 1);
  assert.equal(found[0].cached, true);
  assert.equal(found[0].bytes, 8e9);
  assert.equal(found[0].height, 2160);
});

/* ───── Setting up the services ───── */

import * as provision from '../src/lib/watch/provision.ts';

const accounts = (over = {}) => ({
  usenet: { host: 'news.example.com', port: 563, ssl: true, username: 'u', password: 'p', connections: 30 },
  indexer: { url: 'https://api.indexer.example', key: 'idx' },
  debrid: { service: 'realdebrid', key: 'rd' },
  ...over,
});
const access = { key: 'nzb-key', webdavPassword: 'dav' };

test('nzbdav gets the provider as one pooled server; none when there is no provider', () => {
  assert.deepEqual(JSON.parse(provision.nzbdavProviders(accounts().usenet)), { Providers: [{ Type: 1, Host: 'news.example.com', Port: 563, UseSsl: true, User: 'u', Pass: 'p', MaxConnections: 30 }] });
  assert.deepEqual(JSON.parse(provision.nzbdavProviders({ ...accounts().usenet, host: '' })), { Providers: [] });
  assert.equal(provision.nzbdavSettings(accounts().usenet)['usenet.max-download-connections'], '30', 'every connection the provider allows, not nzbdav\'s 15');
  assert.equal(provision.indexerApi('https://api.nzbgeek.info/'), 'https://api.nzbgeek.info/api');
  assert.equal(provision.indexerApi('https://x.example/api'), 'https://x.example/api');
});

test("AIOStreams' configuration follows the accounts: Usenet through nzbdav, torrents through the debrid service", () => {
  const both = provision.aiostreamsConfig(accounts(), access, 'http://nzbdav:3000');
  assert.deepEqual(both.services.map((s) => s.id), ['realdebrid', 'nzbdav']);
  const nzb = both.services[1].credentials;
  assert.equal(nzb.url, 'http://nzbdav:3000');
  assert.equal(nzb.apiKey, 'nzb-key');
  assert.equal(nzb.username, 'kimono');
  assert.deepEqual(both.presets.map((p) => p.type), ['newznab', 'torrentio', 'comet']);
  assert.deepEqual(both.presets[0].options.api, { url: 'https://api.indexer.example/api', apiKey: 'idx' });
  assert.equal(both.presets[0].options.searchMode, 'query');
  assert.deepEqual(both.presets[1].options.services, ['realdebrid']);
  const usenetOnly = provision.aiostreamsConfig(accounts({ debrid: { service: '', key: '' } }), access, 'http://nzbdav:3000');
  assert.deepEqual(usenetOnly.presets.map((p) => p.type), ['newznab']);
  const debridOnly = provision.aiostreamsConfig(accounts({ usenet: { ...accounts().usenet, host: '' } }), access, 'x');
  assert.deepEqual(debridOnly.services.map((s) => s.id), ['realdebrid']);
  assert.equal(provision.hasSources(accounts({ usenet: { ...accounts().usenet, host: '' }, debrid: { service: '', key: '' } })), false);
});

test('a changed account sets things up again; the same accounts do not', () => {
  const a = provision.fingerprint(accounts(), 'http://nzbdav:3000');
  assert.equal(provision.fingerprint(accounts(), 'http://nzbdav:3000'), a);
  assert.notEqual(provision.fingerprint(accounts({ debrid: { service: 'torbox', key: 'tb' } }), 'http://nzbdav:3000'), a);
  assert.ok(!a.includes('rd'), 'no secret in the clear');
});

test("a login in a stream's address moves into a header", () => {
  assert.deepEqual(streams.upstreamRequest('http://kimono:s%40cret@nzbdav:3000/content/a.mkv'), { url: 'http://nzbdav:3000/content/a.mkv', authorization: `Basic ${Buffer.from('kimono:s@cret').toString('base64')}` });
  assert.deepEqual(streams.upstreamRequest('https://rd.example/x'), { url: 'https://rd.example/x', authorization: null });
});

/* ───── Ahead of play ───── */

import * as ahead from '../src/lib/watch/ahead.ts';

test('a search already under way is joined, not started twice, and forgotten when done', async () => {
  const running = new Map();
  let searches = 0;
  let finish;
  const search = () => { searches++; return new Promise((resolve) => { finish = resolve; }); };
  const first = ahead.shared(running, 'streams:tv-1:1:2', search);
  const second = ahead.shared(running, 'streams:tv-1:1:2', search);
  assert.equal(first, second);
  assert.equal(searches, 1);
  finish(['found']);
  assert.deepEqual(await second, ['found']);
  assert.equal(running.size, 0);
  await assert.rejects(ahead.shared(running, 'k', async () => { throw new Error('down'); }), /down/);
  assert.equal(running.size, 0, 'a failed search is forgotten too, so the next one tries again');
  assert.equal(ahead.streamsKey('movie-603', 0, 0), 'streams3:movie-603:0:0');
});

test('found streams wait in the same cache play reads, for twenty minutes', () => {
  const db = fresh();
  model.keep(db, ahead.streamsKey('tv-1', 1, 3), [{ url: 'https://up/x' }], ahead.streamTtl, 0);
  assert.ok(model.cached(db, ahead.streamsKey('tv-1', 1, 3), ahead.streamTtl - 1));
  assert.equal(model.cached(db, ahead.streamsKey('tv-1', 1, 3), ahead.streamTtl + 1), null);
});

/* ───── Skip intro and credits ───── */

import * as markers from '../src/lib/watch/markers.ts';

test("AniSkip's episode is the season's own number, or counted from the first for one long entry", () => {
  const eps = [ep(1, 1), ep(1, 2), ep(1, 3), ep(2, 1), ep(2, 2), ep(0, 1)];
  const perSeason = [{ malId: 40748, season: 1 }, { malId: 51009, season: 2 }];
  assert.deepEqual(markers.aniskipEpisode(perSeason, eps, { season: 2, episode: 2 }), { malId: 51009, episode: 2 });
  assert.deepEqual(markers.aniskipEpisode([{ malId: 21, season: null }], eps, { season: 2, episode: 2 }), { malId: 21, episode: 5 }, 'specials not counted');
  assert.equal(markers.aniskipEpisode([{ malId: 1, season: 1 }, { malId: 2, season: null }], eps, { season: 2, episode: 1 }), null, 'unclear: no guess');
  assert.deepEqual(markers.aniskipEpisode([], [], { season: 0, episode: 0 }, 199), { malId: 199, episode: 1 }, 'a film is episode 1');
  assert.equal(markers.aniskipUrl('https://api.aniskip.com/v2', 21, 5), 'https://api.aniskip.com/v2/skip-times/21/5?types=op&types=ed&types=recap&episodeLength=0');
});

test("anime searches go by Kitsu's numbering when it's clear, and by IMDb otherwise", () => {
  const eps = [ep(1, 1), ep(1, 2), ep(2, 1), ep(2, 2), ep(2, 3), ep(0, 1)];
  const part = (kitsuId, episodes, startDate) => ({ kitsuId, episodes, startDate });
  /* A season that is one entry keeps its number. */
  assert.deepEqual(anime.kitsuEpisode([{ kitsuId: 7442, season: 1 }, { kitsuId: 8671, season: 2 }], eps, { season: 2, episode: 3 }, []), { kitsuId: 8671, episode: 3 });
  /* A season in two parts (AoT's third) is cut by the parts' lengths, in air order. */
  const aot3 = [{ kitsuId: 41982, season: 3 }, { kitsuId: 13569, season: 3 }];
  const counts = [part(41982, 10, '2019-04-29'), part(13569, 12, '2018-07-23')];
  assert.deepEqual(anime.kitsuEpisode(aot3, eps, { season: 3, episode: 12 }, counts), { kitsuId: 13569, episode: 12 });
  assert.deepEqual(anime.kitsuEpisode(aot3, eps, { season: 3, episode: 15 }, counts), { kitsuId: 41982, episode: 3 });
  assert.equal(anime.kitsuEpisode(aot3, eps, { season: 3, episode: 23 }, counts), null, 'past both parts');
  assert.equal(anime.kitsuEpisode(aot3, eps, { season: 3, episode: 3 }, []), null, 'no lengths: no guess');
  assert.deepEqual(anime.kitsuEpisode(aot3, eps, { season: 3, episode: 20 }, [part(13569, 12, '2018-07-23'), part(41982, null, '2019-04-29')]), { kitsuId: 41982, episode: 8 }, 'the airing part takes the rest');
  /* One long entry (One Piece) counts from the first episode, specials left out. */
  assert.deepEqual(anime.kitsuEpisode([{ kitsuId: 12, season: null }], eps, { season: 2, episode: 2 }, [part(12, null, '1999-10-20')]), { kitsuId: 12, episode: 4 });
  /* Unclear or wrong for this show: IMDb. */
  assert.equal(anime.kitsuEpisode([{ kitsuId: 1, season: 1 }], eps, { season: 2, episode: 1 }, []), null);
  assert.equal(anime.kitsuEpisode([{ kitsuId: 1, season: 1 }], eps, { season: 1, episode: 14 }, [part(1, 12, '2020-01-01')]), null, 'longer than the entry');
  assert.equal(anime.kitsuEpisode([{ kitsuId: 1, season: 1 }], eps, { season: 0, episode: 1 }, []), null, 'specials');
});

test("AniSkip's times become intro, recap and credits", () => {
  const m = markers.markersFrom({ found: true, results: [
    { skipType: 'op', interval: { startTime: 89.95, endTime: 179.12 } },
    { skipType: 'op', interval: { startTime: 1, endTime: 2 } },
    { skipType: 'recap', interval: { startTime: 0, endTime: 60 } },
    { skipType: 'ed', interval: { startTime: 1320.4, endTime: 1410 } },
  ] });
  assert.deepEqual(m, { intro: [90, 179.1], recap: [0, 60], credits: 1320.4 });
  assert.equal(markers.markersFrom({ found: false, results: [] }), null);
  assert.equal(markers.markersFrom({ found: true, results: [{ skipType: 'op', interval: { startTime: 5, endTime: 5 } }] }), null);
});

test('chapter names say intro, recap, credits or nothing', () => {
  for (const t of ['Opening', 'OP', 'OP 2', 'Intro', 'Opening Credits', 'Main Titles', 'OP: Yuusha', 'オープニング']) assert.equal(markers.chapterKind(t), 'intro', t);
  for (const t of ['Recap', 'Previously on Severance', 'Previously', 'Summary']) assert.equal(markers.chapterKind(t), 'recap', t);
  for (const t of ['Ending', 'ED', 'ED2', 'Credits', 'End Credits', 'Closing Credits', 'Outro', 'エンディング']) assert.equal(markers.chapterKind(t), 'credits', t);
  for (const t of ['Preview', 'Next Episode']) assert.equal(markers.chapterKind(t), 'preview', t);
  for (const t of ['Chapter 1', 'Chapter 01', '03', '00:12:01.000', '']) assert.equal(markers.chapterKind(t), 'generic', t);
  for (const t of ['Prologue', 'Part A', 'Cold Open', 'The Opening Scene']) assert.equal(markers.chapterKind(t), 'other', t);
});

test('named chapters become markers; unnamed ones only lend the last chapter to credits', () => {
  const anime = [
    { start: 0, end: 62, title: 'Prologue' }, { start: 62, end: 152, title: 'Opening' }, { start: 152, end: 1290, title: 'Part A' },
    { start: 1290, end: 1380, title: 'Ending' }, { start: 1380, end: 1420, title: 'Preview' },
  ];
  assert.deepEqual(markers.chapterMarkers(anime, 1420), { intro: [62, 152], credits: 1290 });
  const show = [{ start: 0, end: 45, title: 'Previously' }, { start: 45, end: 600, title: 'Chapter 2' }, { start: 2500, end: 2600, title: 'Preview' }];
  assert.deepEqual(markers.chapterMarkers(show, 2600), { recap: [0, 45], credits: 2500 }, 'a preview stands in for credits');
  assert.equal(markers.chapterMarkers([{ start: 0, end: 300, title: 'Opening' }], 1400), null, 'five minutes is not an intro');
  assert.equal(markers.chapterMarkers([{ start: 100, end: 200, title: 'Credits' }], 1400), null, 'credits early on are opening credits gone wrong');
  const disc = [1, 2, 3, 4].map((n) => ({ start: (n - 1) * 1800, end: n * 1800, title: `Chapter ${n}` })).concat([{ start: 7200, end: 7620, title: 'Chapter 5' }]);
  assert.equal(markers.chapterMarkers(disc, 7620), null);
  assert.equal(markers.lastChapterCredits(disc, 7620, 'film'), 7200, 'a seven-minute last chapter of a film');
  assert.equal(markers.lastChapterCredits(disc, 7620, 'episode'), null, 'too long for an episode');
  assert.equal(markers.lastChapterCredits(disc.slice(0, 2), 7620, 'film'), null);
});

/* Fingerprints: random points, with a shared stretch copied in at different places and a few bits flipped. */
function rng(seed) { return () => { seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0; return seed; }; }
function prints(length, seed) { const next = rng(seed); return Array.from({ length }, () => next()); }
function noisy(points, seed) { const next = rng(seed); return points.map((p) => (next() % 4 === 0 ? (p ^ (1 << (next() % 32))) >>> 0 : p)); }
const step = markers.printStep;

test('the stretch two episodes share is found where it is in each', () => {
  const theme = prints(Math.round(90 / step), 7);
  const a = prints(4800, 1), b = prints(4800, 2);
  a.splice(Math.round(30 / step), theme.length, ...theme);
  b.splice(Math.round(200 / step), theme.length, ...noisy(theme, 3));
  const shared = markers.sharedSegment({ start: 0, points: a }, { start: 0, points: b }, markers.introShare);
  assert.ok(shared, 'found');
  assert.ok(Math.abs(shared.a[0] - 30) < 1 && Math.abs(shared.a[1] - 120) < 1, `a ${shared.a}`);
  assert.ok(Math.abs(shared.b[0] - 200) < 1 && Math.abs(shared.b[1] - 290) < 1, `b ${shared.b}`);
  const tail = markers.sharedSegment({ start: 1000, points: a }, { start: 2000, points: b }, markers.introShare);
  assert.ok(Math.abs(tail.a[0] - 1030) < 1 && Math.abs(tail.b[0] - 2200) < 1, 'counted from where each print starts');
  assert.equal(markers.sharedSegment({ start: 0, points: prints(4000, 4) }, { start: 0, points: prints(4000, 5) }, markers.introShare), null, 'nothing shared');
  const short = prints(Math.round(8 / step), 9), c = prints(2000, 10), d = prints(2000, 11);
  c.splice(100, short.length, ...short); d.splice(500, short.length, ...short);
  assert.equal(markers.sharedSegment({ start: 0, points: c }, { start: 0, points: d }, markers.introShare), null, 'eight seconds is a sting, not an intro');
  assert.equal(markers.sharedSegment({ start: 0, points: a }, { start: 0, points: noisy(a, 12) }, markers.introShare), null, 'the same episode twice is no intro');
});

test('another release lines up with a known one, and its markers move with it', () => {
  const head = prints(2400, 21);
  const other = prints(Math.round(4 / step), 22).concat(noisy(head, 23)).slice(0, 2400);
  const by = markers.alignment({ start: 0, points: head }, { start: 0, points: other });
  assert.ok(Math.abs(by - 4) < 0.3, `four seconds later (${by})`);
  assert.equal(markers.alignment({ start: 0, points: head }, { start: 0, points: prints(2400, 24) }), null);
  assert.deepEqual(markers.shifted({ intro: [30, 120], credits: 1300 }, 4, 1302), { intro: [34, 124], credits: 1302 });
  const packed = markers.packPoints([0, 1, 4294967295, 123456789]);
  assert.deepEqual(markers.unpackPoints(packed), [0, 1, 4294967295, 123456789]);
  assert.deepEqual(markers.printWindows(1400), { head: { start: 0, length: 420 }, tail: { start: 1120, length: 280 } });
  assert.deepEqual(markers.printWindows(3600), { head: { start: 0, length: 600 }, tail: { start: 3300, length: 300 } });
});

test('dark pictures at the end are the credits, from where the sound stopped', () => {
  const frames = [];
  for (let t = 6600; t < 7000; t += 2) frames.push([t, 20]);
  for (let t = 7000; t < 7400; t += 2) frames.push([t, t === 7100 ? 40 : 95]);
  assert.equal(markers.creditsFromFrames(frames, [[6996.5, 6999], [7200, 7201]], 7400, 'film'), 6996.5);
  assert.equal(markers.creditsFromFrames(frames, [], 7400, 'film'), 7000);
  const still = [[2800, 10], [2820, 5], [2839, 2], [2848.1, 100], [2879.3, 93], [2881.9, 78], [2883.7, 0], [2885.7, 0], [2890.7, 100]];
  assert.equal(markers.creditsFromFrames(still, [], 2892.9, 'episode'), 2848.1, 'still credits hold one keyframe for half a minute, then the studio logos');
  const bright = frames.map(([t]) => [t, 10]).concat([[7395, 100], [7397, 100]]);
  assert.equal(markers.creditsFromFrames(bright, [], 7400, 'film'), null, 'only the black after the last frame');
  assert.deepEqual(markers.endingWindow(7400, 'film'), { start: 6512, length: 888 });
  assert.deepEqual(markers.endingWindow(1400, 'episode'), { start: 1120, length: 280 });
});

test('each marker comes from the best source that has it, else credits are a guess', () => {
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: 1440, aniskip: { intro: [90, 180] }, chapters: { intro: [60, 150], credits: 1300 } }),
    { intro: [90, 180], credits: 1300, source: 'aniskip' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: 2700, chapters: { recap: [0, 40] }, fingerprint: { intro: [40, 100], credits: 2600 } }),
    { recap: [0, 40], intro: [40, 100], credits: 2600, source: 'chapters' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: 2700, fingerprint: { intro: [40, 100] }, frames: 2610 }),
    { intro: [40, 100], credits: 2610, source: 'fingerprint' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'film', duration: 7400, frames: null, lastChapter: 7200 }), { credits: 7200, source: 'chapters' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: 3000 }), { credits: 2940, creditsGuess: true, source: 'guess' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: 3000, fingerprint: { intro: [60, 120] } }), { intro: [60, 120], credits: 2940, creditsGuess: true, source: 'fingerprint' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'film', duration: 6000 }), { credits: 5700, creditsGuess: true, source: 'guess' });
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: null }), {}, 'nothing known, nothing said');
  assert.deepEqual(markers.chooseMarkers({ kind: 'episode', duration: 1400, chapters: { intro: [1300, 1390], credits: 1290 } }), { credits: 1290, source: 'chapters' }, 'an intro inside the credits goes');
  assert.equal(markers.realFile({ duration: 120, size: 19856, audio: false }, { bytes: 6e8, minutes: 57 }), false, 'a stand-in clip');
  assert.equal(markers.realFile({ duration: 3300, size: 5.8e8, audio: true }, { bytes: 6e8, minutes: 57 }), true);
  assert.equal(markers.realFile({ duration: 3300, size: 1e8, audio: true }, { bytes: 6e8 }), false, 'far smaller than listed');
  assert.equal(markers.releaseKey({ filename: 'Show.S01E01.mkv', bytes: 10 }), markers.releaseKey({ filename: 'show.s01e01.mkv ', bytes: 10, name: 'other' }));
  assert.notEqual(markers.releaseKey({ filename: 'Show.S01E01.mkv', bytes: 10 }), markers.releaseKey({ filename: 'Show.S01E01.mkv', bytes: 11 }));
});

/* ───── Plays or not ───── */

test('the playability check goes two at a time, and gives up when the search is down', async () => {
  let now = 0, most = 0;
  const seen = [];
  const checked = await ahead.pool([1, 2, 3, 4, 5], 2, async (n) => {
    now++; most = Math.max(most, now);
    await new Promise((resolve) => setTimeout(resolve, 5));
    now--; seen.push(n);
    return true;
  });
  assert.equal(checked, 5);
  assert.equal(most, 2, 'never more than two at once');
  assert.deepEqual(seen.sort(), [1, 2, 3, 4, 5]);
  let tried = 0;
  const down = await ahead.pool([1, 2, 3, 4, 5, 6, 7, 8], 1, async () => { tried++; throw new Error('502'); });
  assert.equal(tried, 3, 'three failures in a row and the rest wait for the next run');
  assert.equal(down, 3);
});

test('a title checked within the day is not checked again; Home hides only what is known not to play', () => {
  const db = fresh();
  ahead.notePlayable(db, 'tv-1', true, 0);
  ahead.notePlayable(db, 'movie-2', false, 0);
  const verdict = (id) => ahead.playableOf(db, id, 1000);
  assert.equal(verdict('tv-1'), true);
  assert.equal(verdict('tv-3'), null);
  assert.deepEqual(ahead.toCheck(['tv-1', 'tv-3', 'movie-2', 'tv-3', 'tv-4', 'tv-5'], verdict, 2), ['tv-3', 'tv-4']);
  assert.deepEqual(ahead.visible([{ id: 'tv-1' }, { id: 'movie-2' }, { id: 'tv-3' }], verdict).map((t) => t.id), ['tv-1', 'tv-3']);
  assert.equal(ahead.playableOf(db, 'movie-2', ahead.playableTtl + 1), null, 'a day later it is checked again');
  assert.equal(ahead.anyPlayable([{ junk: true }]), false);
  assert.equal(ahead.anyPlayable([{ junk: true }, { junk: false }]), true);
});

/* ───── Images ───── */

import * as images from '../src/lib/watch/images.ts';

test("images are Kimono's addresses, and only TMDB-shaped requests are fetched", () => {
  assert.equal(images.imageUrl('https://home.example', '/abc.jpg', 'w500'), 'https://home.example/api/v1/watch/image/w500/abc.jpg');
  assert.equal(images.imageUrl('https://home.example', null), null);
  assert.deepEqual(images.imageRequest('w500', ['abc_D-1.jpg']), { size: 'w500', file: 'abc_D-1.jpg', type: 'image/jpeg' });
  assert.equal(images.imageRequest('original', ['logo.svg']).type, 'image/svg+xml');
  assert.equal(images.imageRequest('w9999', ['abc.jpg']), null, 'unknown size');
  assert.equal(images.imageRequest('w500', ['..', 'etc.jpg']), null, 'one file only');
  assert.equal(images.imageRequest('w500', ['abc.html']), null);
  assert.equal(images.imageRequest('w500', ['a b.jpg']), null);
  const h = images.imageHeaders('image/svg+xml', 10);
  assert.match(h.get('cache-control'), /immutable/);
  assert.match(h.get('content-security-policy'), /sandbox/);
});

test('the image cache forgets the least recently used once past its cap, down to 90%', () => {
  const files = [
    { path: 'a', bytes: 40, usedAt: 3 },
    { path: 'b', bytes: 40, usedAt: 1 },
    { path: 'c', bytes: 40, usedAt: 2 },
  ];
  assert.deepEqual(images.evictions(files, 200), []);
  assert.deepEqual(images.evictions(files, 100).map((f) => f.path), ['b'], '120 → 80, under 90');
  assert.deepEqual(images.evictions(files, 50).map((f) => f.path), ['b', 'c'], '120 → 40, under 45');
  assert.equal(images.evictions(files, 10).length, 3);
});

/* ───── Status ───── */

import * as status from '../src/lib/watch/status.ts';

test('a service that answers anything below 500 is up; silence or a 5xx is down', () => {
  assert.deepEqual(status.probeOf(404, 12, 'nzbdav isn\'t answering'), { ok: true, ms: 12, problem: null });
  assert.deepEqual(status.probeOf(null, null, 'nzbdav isn\'t answering'), { ok: false, ms: null, problem: 'nzbdav isn\'t answering' });
  assert.match(status.probeOf(502, 3, 'AIOStreams isn\'t answering').problem, /answered 502/);
});

test('setup and the last error are kept for the status page; a later success clears the setup error', async () => {
  const db = fresh();
  assert.deepEqual(provision.provisioningOf(db), { ok: null, at: null, setupAt: null, error: null });
  const none = { ...accounts({ usenet: { ...accounts().usenet, host: '' }, debrid: { service: '', key: '' } }), nzbdavStreamUrl: 'http://nzbdav:3000' };
  await assert.rejects(provision.ensureProvisioned(db, none, access), /nowhere to stream/);
  const failed = provision.provisioningOf(db);
  assert.equal(failed.ok, false);
  assert.match(failed.error, /nowhere to stream/);
  provision.noteProvisioning(db, null, 5);
  assert.deepEqual(provision.provisioningOf(db), { ok: true, at: 5, setupAt: null, error: null });
  assert.equal(status.lastError(db), null);
  status.noteError(db, 'The stream search didn\'t answer.', 7);
  assert.deepEqual(status.lastError(db), { message: 'The stream search didn\'t answer.', at: 7 });
});

/* ───── Sub, dub and languages ───── */

import * as languages from '../src/lib/watch/languages.ts';

/* As AIOStreams lists them for Frieren episode 1. */
const multi = releases.parseRelease({ url: 'u1', name: '[ND⚡] Usenet 1080p', description: '🎥 WEB-DL 🎞️ AVC 🏷️ OldT 📡 Crunchyroll\n🎧 AAC\n📦 61.1 GB (11.6 Mbps)📅 149d 🔍 NZBgeek\n🌎 English | French | German | Japanese | Spanish📝 German | English | Latino | Arabic\n📁 Frieren.Beyond.Journeys.End.2023.S01.1080p.CR.WEB-DL.MULTI.AAC2.0.H.264-OldT', bytes: 61.1 * 1024 ** 3 });
const subsplease = releases.parseRelease({ url: 'u2', name: '[RD⚡] Torrentio 1080p', description: '🏷️ SubsPlease\n📦 1.59 GB (8.48 Mbps)👥 106 🔍 NyaaSi\n📁 [SubsPlease] Sousou no Frieren - 01v3 (1080p) [9F4DAB7F].mkv', filename: '[SubsPlease] Sousou no Frieren - 01v3 (1080p) [9F4DAB7F].mkv' });
const erai = releases.parseRelease({ url: 'u3', name: '[RD⚡] Torrentio 1080p', description: '🏷️ Erai-raws\n📦 1.59 GB (8.48 Mbps)\n🌎 English | Russian | Arabic📝 English | Russian | Arabic\n📁 [Erai-raws] Sousou no Frieren - 01 [1080p][Multiple Subtitle][141638CC].mkv' });
const extra = releases.parseRelease({ url: 'u4', name: '[RD⏳] Torrentio 1080p', description: '🎥 BluRay 🎞️ HEVC 🏷️ Beatrice-Raws\n📦 30.8 MB (164 Kbps)\n📁 [Beatrice-Raws] Sousou no Frieren (OO Magic Episode 01) [BDRip 1920x1080 HEVC TrueHD].mkv' });
const mini = releases.parseRelease({ url: 'u5', name: '[RD⚡] Torrentio 1080p', description: '📦 10.7 MB\n📁 [Piyoko] Sousou no Frieren - Marumaru no Mahou (Mini Anime) - 01 [WEB 1080p YT VP9 AAC 2.0].mkv' });

test("AIOStreams' language lists become audio and subtitles; fansub groups are Japanese audio", () => {
  assert.deepEqual(multi.languages, ['en', 'fr', 'de', 'ja', 'es']);
  assert.deepEqual(multi.subtitles, ['de', 'en', 'es', 'ar']);
  assert.deepEqual(subsplease.languages, ['ja']);
  assert.deepEqual(subsplease.subtitles, ['en']);
  assert.deepEqual(erai.languages, ['ja'], "Erai-raws' listed languages are its subtitles");
  assert.ok(erai.subtitles.includes('en') && erai.subtitles.includes('ru'));
  assert.deepEqual(releases.parseRelease({ url: 'x', name: 'Show S01E01 1080p Dual Audio WEB-DL' }).languages, ['ja', 'en']);
});

test("a season pack's listed bitrate is used, not its size; extras and shorts are not the episode", () => {
  assert.equal(multi.mbps, 11.6);
  assert.equal(releases.bitrate(multi, 26), 11.6);
  assert.equal(releases.unplayable(multi, tv, 26), null, 'a 61 GB pack still plays');
  assert.equal(extra.junk, true, 'a 164 Kbps extra');
  assert.equal(mini.junk, true, 'the mini anime');
});

test('the original language by default with full subtitles; a preferred language gets signs only', () => {
  const anime = { shelf: 'Anime', originalLanguage: 'ja' };
  const prefs = { ...model.defaultPrefs };
  const english = model.cleanPrefs({ preferredLanguage: 'en' }, prefs);
  assert.deepEqual(languages.trackPlan(anime, prefs), { audio: 'ja', subtitles: { language: 'en', kind: 'full' } });
  assert.deepEqual(languages.trackPlan(anime, english), { audio: 'en', subtitles: { language: 'en', kind: 'signs' } });
  const spanish = model.cleanPrefs({ preferredLanguage: 'es', fallbackLanguage: 'en' }, prefs);
  assert.deepEqual(languages.trackPlan(anime, spanish), { audio: 'es', subtitles: { language: 'es', kind: 'signs' } }, 'subtitles follow the preferred language once it is one');
  assert.deepEqual(languages.trackPlan({ shelf: 'Anime', originalLanguage: '' }, prefs).audio, 'ja', 'anime with no language on record is Japanese');
  const french = { shelf: 'Film', originalLanguage: 'fr' };
  assert.deepEqual(languages.trackPlan(french, prefs), { audio: 'fr', subtitles: { language: 'en', kind: 'full' } });
  assert.deepEqual(languages.trackPlan(french, english).audio, 'en');
  assert.equal(languages.trackPlan(french, { ...prefs, subtitles: 'off' }).subtitles, null);
  assert.deepEqual(languages.trackPlan(anime, prefs, { audio: 'en', subtitles: 'off' }), { audio: 'en', subtitles: null }, "the show's own choice wins");
  const told = languages.playerTracks(languages.trackPlan(anime, prefs));
  assert.deepEqual(told.audio.tags, ['ja', 'jpn']);
  assert.deepEqual(told.subtitles.tags, ['en', 'eng']);
});

test('someone who wants the dub never gets a Japanese-only release when a dubbed one exists', () => {
  const anime = { shelf: 'Anime', originalLanguage: 'ja' };
  const sub = languages.wantFor(languages.trackPlan(anime, model.defaultPrefs), 'ja');
  const dub = languages.wantFor(languages.trackPlan(anime, model.cleanPrefs({ preferredLanguage: 'en' }, model.defaultPrefs)), 'ja');
  assert.ok(releases.languageScore(subsplease, dub) < -100);
  assert.ok(releases.languageScore(multi, dub) > 0);
  assert.ok(releases.languageScore(subsplease, sub) > 0);
  const device = { ...phone, codecs: ['h264', 'hevc'] };
  assert.equal(releases.rank([subsplease, multi], device, 'auto', 26, dub)[0], multi);
  const unlisted = { ...multi, languages: ['multi'] };
  const english = { ...multi, languages: ['ja', 'en'] };
  assert.ok(releases.languageScore(english, dub) > releases.languageScore(unlisted, dub), 'an unlisted MULTI may be any dub: below one that says English');
  assert.ok(releases.languageScore(unlisted, dub) > releases.languageScore(subsplease, dub));
  /* A download takes the first pick with no player to notice the missing dub: size, cache and speed never put the Japanese-only copy ahead. */
  const heavy = releases.parseRelease({ url: 'u3', name: '[TB download] Comet 1080p', description: '📁 Frieren.S01E01.1080p.BluRay.Dual-Audio.FLAC.x264-Group.mkv\n📦 6.2 GB (34 Mbps)', bytes: 6.2 * 1024 ** 3 });
  const plain = { ...heavy, url: 'u4', cached: true, languages: [] };
  for (const q of ['auto', 'saver']) {
    const order = releases.rank([subsplease, { ...heavy, cached: true }, plain], device, q, 26, dub, { debrid: { mbps: 200 } });
    assert.equal(order[0].url, 'u3', `the dub first at ${q}`);
    assert.equal(order.at(-1), subsplease, `Japanese-only last at ${q}`);
  }
});

test('a show remembers the tracks picked in the player; settings take the new choices', () => {
  const db = fresh();
  assert.equal(model.tracksOf(db, 'a', 'tv-1'), null);
  model.setTracks(db, 'a', 'tv-1', { audio: 'en', subtitles: 'signs' });
  assert.deepEqual(model.tracksOf(db, 'a', 'tv-1'), { audio: 'en', subtitles: 'signs' });
  assert.throws(() => model.setTracks(db, 'a', 'tv-1', { audio: 'english', subtitles: 'x' }), /audio language/);
  model.setTracks(db, 'a', 'tv-1', null);
  assert.equal(model.tracksOf(db, 'a', 'tv-1'), null);
  model.savePrefs(db, 'a', { preferredLanguage: 'de', fallbackLanguage: 'english', subtitles: 'always', audioLanguage: 'fr' });
  const p = model.prefsOf(db, 'a');
  assert.equal(p.preferredLanguage, 'de');
  assert.equal(p.fallbackLanguage, 'en', 'a bad fallback keeps the one before');
  assert.equal(p.audioLanguage, 'de', 'the language understood is worked out, not taken');
  assert.equal(p.subtitles, 'always');
  model.savePrefs(db, 'a', { preferredLanguage: 'original' });
  assert.equal(model.prefsOf(db, 'a').audioLanguage, 'en', 'while it is the original, the fallback is the language understood');
});

test('settings from before keep their choice: films in my language become that language preferred', () => {
  const db = fresh();
  db.prepare('INSERT INTO prefs (username, body) VALUES (?,?)').run('old', JSON.stringify({ audioLanguage: 'fr', filmAudio: 'mine', animeAudio: 'original' }));
  db.prepare('INSERT INTO prefs (username, body) VALUES (?,?)').run('sub', JSON.stringify({ audioLanguage: 'de', filmAudio: 'original' }));
  assert.equal(model.prefsOf(db, 'old').preferredLanguage, 'fr');
  assert.equal(model.prefsOf(db, 'sub').preferredLanguage, 'original');
  assert.equal(model.prefsOf(db, 'sub').fallbackLanguage, 'de');
});

test('no copy in the preferred language: one with the fallback is next, and plays in it', () => {
  const prefs = model.cleanPrefs({ preferredLanguage: 'es', fallbackLanguage: 'en' }, model.defaultPrefs);
  const plan = languages.trackPlan({ shelf: 'Film', originalLanguage: 'ja' }, prefs);
  const want = languages.wantFor(plan, 'ja', prefs.fallbackLanguage);
  const english = { ...multi, languages: ['ja', 'en'] }, japanese = { ...multi, languages: ['ja'] }, spanish = { ...multi, languages: ['es'] };
  assert.ok(releases.languageScore(spanish, want) > releases.languageScore(english, want));
  assert.ok(releases.languageScore(english, want) > releases.languageScore(japanese, want));
  assert.equal(languages.withFallback(plan, prefs, english.languages).audio, 'en');
  assert.equal(languages.withFallback(plan, prefs, spanish.languages).audio, 'es');
  assert.equal(languages.withFallback(plan, prefs, []).audio, 'es', 'a copy that lists nothing may have it');
  assert.equal(languages.withFallback(plan, prefs, japanese.languages).audio, 'es', 'without the fallback either, nothing changes');
});

test('fallback "original": a copy without the preferred language plays in the title\'s own', () => {
  const prefs = model.cleanPrefs({ preferredLanguage: 'en', fallbackLanguage: 'original' }, model.defaultPrefs);
  assert.equal(prefs.fallbackLanguage, 'original');
  assert.equal(prefs.audioLanguage, 'en');
  const plan = languages.trackPlan({ shelf: 'Anime', originalLanguage: '' }, prefs);
  const want = languages.wantFor(plan, 'ja', prefs.fallbackLanguage);
  assert.equal(want.fallback, 'ja');
  const japanese = { ...multi, languages: ['ja'] }, french = { ...multi, languages: ['fr'] };
  assert.ok(releases.languageScore(japanese, want) > releases.languageScore(french, want));
  assert.equal(languages.withFallback(plan, prefs, japanese.languages, null, 'ja').audio, 'ja');
  assert.equal(languages.withFallback(plan, prefs, french.languages, null, 'ja').audio, 'en');
  const both = model.cleanPrefs({ preferredLanguage: 'original' }, prefs);
  assert.equal(both.fallbackLanguage, 'en', 'original then original falls back to your own language');
  assert.equal(both.audioLanguage, 'en');
});

test("the relay follows AIOStreams' redirect to nzbdav, with the login as that hop's header only", async () => {
  const seen = [];
  const fake = async (url, init) => {
    seen.push([url, init.headers.get('authorization'), init.redirect]);
    if (url.startsWith('http://aiostreams')) return new Response(null, { status: 307, headers: { location: 'http://kimono:s3cret@nzbdav:3000/content/a.mkv' } });
    return new Response('bytes', { status: 206, headers: { 'content-range': 'bytes 0-4/1500000000' } });
  };
  const r = await streams.fetchUpstream('http://aiostreams:3000/api/v1/debrid/playback/x', { method: 'GET', headers: new Headers({ range: 'bytes=0-4', authorization: 'Bearer leak' }) }, fake);
  assert.equal(r.status, 206);
  assert.deepEqual(seen, [
    ['http://aiostreams:3000/api/v1/debrid/playback/x', null, 'manual'],
    ['http://nzbdav:3000/content/a.mkv', `Basic ${Buffer.from('kimono:s3cret').toString('base64')}`, 'manual'],
  ]);
  const loop = async () => new Response(null, { status: 302, headers: { location: '/again' } });
  assert.equal(await streams.fetchUpstream('http://x/a', { method: 'GET', headers: new Headers() }, loop), null, 'gives up on a redirect loop');
});

test('a "download this" type becomes the video type from the file name', () => {
  assert.equal(streams.videoType('application/force-download', 'https://rd.example/d/abc/Show.S01E01.mkv'), 'video/x-matroska');
  assert.equal(streams.videoType('application/octet-stream', 'http://nzbdav/content/x.mp4'), 'video/mp4');
  assert.equal(streams.videoType('video/webm', 'http://x/y.mkv'), 'video/webm');
});

/* ───── Picking the faster source ───── */

import * as speed from '../src/lib/watch/speed.ts';

test("each source's speed is a running figure from the opening bursts it delivered", () => {
  assert.equal(speed.sampleOf(1024 * 1024, 100, 500), null, 'too little to say');
  const s1 = speed.sampleOf(8 * 1024 * 1024, 600, 10_000);
  assert.ok(Math.abs(s1.mbps - 6.71) < 0.01);
  let fig = speed.nextSpeed(undefined, s1, 0);
  assert.equal(fig.samples, 1);
  fig = speed.nextSpeed(fig, { mbps: 30, firstByteMs: 500 }, 1000);
  assert.ok(fig.mbps > 6.7 && fig.mbps < 30, 'moves toward the new figure without jumping');
  const aged = speed.nextSpeed({ mbps: 5, firstByteMs: 500, samples: 9, at: 0 }, { mbps: 30, firstByteMs: 500 }, 5 * 3_600_000);
  assert.ok(aged.mbps > 15, 'an old figure gives way faster');
});

test('a source that cannot keep up sinks its versions below ones that will play; unknown sources are tried', () => {
  const slow = { mbps: 5, firstByteMs: 3000, samples: 3, at: Date.now() };
  const fast = { mbps: 25, firstByteMs: 600, samples: 3, at: Date.now() };
  assert.ok(speed.speedScore(slow, speed.needed({ height: 1080 }, 11)) < -200);
  assert.equal(speed.speedScore(fast, speed.needed({ height: 1080 }, 11)), 0);
  assert.equal(speed.speedScore(undefined, 20), 0);
  assert.equal(speed.speedScore({ ...slow, at: Date.now() - 2 * 86_400_000 }, 20), 0, 'a day-old figure is forgotten');
  const usenet = releases.parseRelease({ url: 'n', name: '[ND⚡] Usenet 1080p', description: '📦 2.1 GB (10.9 Mbps)' });
  const rd = releases.parseRelease({ url: 'r', name: '[RD⚡] Torrentio 1080p', description: '📦 2.0 GB (10.2 Mbps)' });
  assert.equal(releases.rank([usenet, rd], phone, 'auto', 26)[0], usenet, 'Usenet first while nothing is known');
  assert.equal(releases.rank([usenet, rd], phone, 'auto', 26, 'en', { usenet: slow, debrid: fast })[0], rd, 'debrid once Usenet proves slow');
  assert.equal(releases.rank([usenet, rd], phone, 'auto', 26, 'en', { usenet: fast, debrid: fast })[0], usenet, 'Usenet again when it keeps up');
});

test('the meter passes every byte through and reports the opening burst once', async () => {
  let t = 0;
  const chunks = [new Uint8Array(4 * 1024 * 1024), new Uint8Array(4 * 1024 * 1024), new Uint8Array(1024)];
  const source = new ReadableStream({ start(c) { for (const x of chunks) c.enqueue(x); c.close(); } });
  const seen = [];
  const metered = speed.meter(source, 0, (...args) => seen.push(args), () => (t += 100));
  let total = 0;
  for await (const chunk of metered) total += chunk.byteLength;
  assert.equal(total, 8 * 1024 * 1024 + 1024);
  assert.equal(seen.length, 1);
  assert.equal(seen[0][0], 8 * 1024 * 1024);
});

test('stream tokens carry their source', () => {
  const key = randomBytes(32);
  assert.equal(token.openStream(key, token.sealStream(key, { url: 'u', username: 'a', expiresAt: Date.now() + 1000, source: 'usenet' })).source, 'usenet');
});

/* ───── HLS ───── */

const vstream = (over = {}) => ({ index: 0, codec_type: 'video', codec_name: 'h264', profile: 'High', level: 41, width: 1920, height: 1080, pix_fmt: 'yuv420p', avg_frame_rate: '24000/1001', ...over });
const astream = (index, language, over = {}) => ({ index, codec_type: 'audio', codec_name: 'aac', channels: 2, tags: { language }, ...over });
const sstream = (index, language, title, codec = 'ass') => ({ index, codec_type: 'subtitle', codec_name: codec, tags: { language, title } });
const probeOf = (streams, over = {}) => ({ format: { duration: '1440.5', bit_rate: '4000000' }, streams, keyframes: Array.from({ length: 300 }, (_, i) => i * 4.8), hardware: { kind: 'software', tonemapx: true }, ...over });
const browser = { codecs: ['h264'], hdr: [], dvProfiles: [], maxHeight: 1080, passthrough: [] };
const appleTv = hls.screenFor(releases.cleanDevice({ client: 'ios' }), 'airplay');
const grantFor = (screen, over = {}) => ({ screen, audio: ['ja', 'jpn'], subtitles: { tags: ['en', 'eng'], kind: 'full', signsTitles: ['signs', 'songs', 'forced'] }, burn: false, ...over });
const dualAudio = () => probeOf([vstream(), astream(1, 'jpn'), astream(2, 'eng', { codec_name: 'eac3', channels: 6 }), sstream(3, 'eng', 'Signs & Songs'), sstream(4, 'eng', 'Full Subtitles'), sstream(5, 'eng', 'PGS', 'hdmv_pgs_subtitle')]);

test('casting picks for the receiver, and the web keeps what it says it can do', () => {
  assert.equal(hls.castOf('chromecast'), 'chromecast');
  assert.equal(hls.castOf('roku'), null);
  const cc = hls.screenFor(phone, 'chromecast');
  assert.deepEqual([cc.codecs, cc.maxHeight, cc.hdr, cc.passthrough], [['h264'], 1080, [], []]);
  assert.ok(appleTv.codecs.includes('hevc') && appleTv.hdr.includes('hdr10') && appleTv.passthrough.includes('eac3'));
  assert.equal(hls.screenFor(phone, null), phone);
  assert.ok(hls.anything(cc).codecs.includes('av1'));
});

test('HLS copies what the screen decodes and transcodes only what it cannot', () => {
  const copied = hls.planHls(dualAudio(), grantFor(browser));
  assert.equal(copied.video.mode, 'copy');
  assert.equal(copied.video.codecs, 'avc1.640029');
  assert.equal(copied.audio.index, 1, 'the Japanese audio, as wanted');
  assert.equal(copied.audio.mode, 'copy', 'AAC stays as it is');
  assert.deepEqual(copied.subtitles.map((s) => [s.index, s.default, s.forced]), [[3, false, true], [4, true, false]], 'text subtitles only; full dialogue on');
  assert.equal(copied.burn, null);

  const dub = hls.planHls(dualAudio(), grantFor(appleTv, { audio: ['en', 'eng'], subtitles: { tags: ['en', 'eng'], kind: 'signs', signsTitles: ['signs'] } }));
  assert.equal(dub.audio.index, 2);
  assert.equal(dub.audio.mode, 'copy', 'E-AC3 passes through to an Apple TV');
  assert.equal(dub.subtitles.find((s) => s.default).index, 3, 'signs only with a dub');
  assert.equal(hls.planHls(dualAudio(), grantFor(browser, { audio: ['en', 'eng'] })).audio.mode, 'aac', 'E-AC3 becomes AAC for a browser');

  const hevc = probeOf([vstream({ codec_name: 'hevc', profile: 'Main 10', level: 150, pix_fmt: 'yuv420p10le', height: 2160, width: 3840, color_transfer: 'smpte2084' }), astream(1, 'eng')]);
  const toBrowser = hls.planHls(hevc, grantFor(browser));
  assert.equal(toBrowser.video.mode, 'transcode');
  assert.equal(toBrowser.video.tonemap, true, 'HDR is tone-mapped for an SDR screen');
  assert.deepEqual(toBrowser.video.rungs.map((r) => r.height), [1080, 720], 'software keeps to two sizes');
  const apple = hls.planHls(hevc, grantFor(appleTv));
  assert.equal(apple.video.mode, 'copy', 'HDR10 HEVC plays as it is on an Apple TV');
  assert.equal(apple.video.range, 'PQ');
  assert.equal(apple.video.codecs, 'hvc1.2.4.L150.B0');
  const gpu = hls.planHls({ ...hevc, hardware: { kind: 'vaapi', tonemapx: true } }, grantFor({ ...appleTv, codecs: ['h264'] }));
  assert.deepEqual(gpu.video.rungs.map((r) => [r.width, r.height]), [[3840, 2160], [1920, 1080], [1280, 720], [854, 480]], 'a GPU does the whole ladder');

  assert.equal(hls.planHls(probeOf([vstream({ pix_fmt: 'yuv420p10le' })]), grantFor(browser)).video.mode, 'transcode', '10-bit H.264 never plays in a browser');
  assert.equal(hls.planHls(probeOf([vstream({ color_transfer: 'smpte2084', codec_name: 'hevc', side_data_list: [{ side_data_type: 'DOVI configuration record', dv_profile: 5 }] })]), grantFor(appleTv)).video.mode, 'transcode', 'profile 5 is tone-mapped');
  assert.equal(hls.planHls(probeOf([vstream()], { keyframes: null }), grantFor(browser)).video.mode, 'transcode', 'without an index there is nowhere to cut a copy');
  assert.equal(hls.planHls(probeOf([vstream({ height: 2160, width: 3840 })]), grantFor(browser)).video.mode, 'transcode', 'too tall is scaled down');

  const dvd = hls.planHls(probeOf([vstream({ width: 720, height: 480, sample_aspect_ratio: '32:27' })]), grantFor(browser));
  assert.equal(dvd.video.mode, 'transcode', 'non-square pixels are made square');
  assert.deepEqual(dvd.video.rungs.map((r) => [r.width, r.height]), [[854, 480]], 'shown 16:9, as the disc means');
  assert.equal(hls.planHls(probeOf([vstream({ sample_aspect_ratio: '1:1' })]), grantFor(browser)).video.mode, 'copy');

  const pgsOnly = probeOf([vstream(), astream(1, 'jpn'), sstream(2, 'eng', 'Full', 'hdmv_pgs_subtitle')]);
  assert.deepEqual(hls.planHls(pgsOnly, grantFor(browser)).burn, { index: 2, bitmap: true }, 'PGS that is wanted is burned in');
  const burned = hls.planHls(dualAudio(), grantFor(browser, { burn: true }));
  assert.deepEqual([burned.video.mode, burned.burn.index, burned.burn.bitmap], ['transcode', 4, false]);
});

test('segments start on keyframes when copying and every six seconds when transcoding', () => {
  assert.deepEqual(hls.segmentTimes(20, null), [0, 6, 12, 18]);
  assert.deepEqual(hls.segmentTimes(30, [0, 2, 4, 6.006, 8, 10, 13, 15, 20, 26, 29.5]), [0, 6.006, 13, 20, 26]);
  const plan = hls.planHls(dualAudio(), grantFor(browser));
  assert.equal(plan.segments[1], 9.6);
});

test('ffmpeg arguments: copy keeps the picture, transcoding forces keyframes on the segment grid', () => {
  const copy = hls.ffmpegArgs(hls.planHls(dualAudio(), grantFor(browser)), { kind: 'software' });
  assert.deepEqual(copy.outputs, [{ name: 'v0', kind: 'fmp4' }, { name: 's0', kind: 'vtt' }, { name: 's1', kind: 'vtt' }]);
  assert.equal(copy.seekPad, 0.25);
  const a = copy.args.join(' ');
  assert.match(a, /-ss \{start\} -i \{input\} -copyts/);
  assert.match(a, /-map 0:0 -c:v copy -map 0:1 -c:a copy -f mp4 -movflags \S*frag_discont\S* -use_editlist 0 pipe:3/);
  assert.match(a, /-map 0:3 -c:s webvtt -f webvtt pipe:4 -map 0:4 -c:s webvtt -f webvtt pipe:5$/);
  assert.equal(copy.fallback, undefined);

  const hdr = probeOf([vstream({ codec_name: 'hevc', profile: 'Main 10', pix_fmt: 'yuv420p10le', color_transfer: 'smpte2084', height: 2160, width: 3840 }), astream(1, 'eng', { codec_name: 'truehd' })]);
  const soft = hls.ffmpegArgs(hls.planHls(hdr, grantFor(browser)), { kind: 'software', tonemapx: true });
  const s = soft.args.join(' ');
  assert.match(s, /-filter_complex \[0:0\]tonemapx=\S+,split=2\[s0\]\[s1\];\[s0\]scale=1920:1080:flags=bicubic,setsar=1\[v0\];\[s1\]scale=1280:720/);
  assert.match(s, /-map \[v0\] -c:v libx264 .* -force_key_frames:v expr:gte\(t,n_forced\*6\) -map 0:1 -c:a aac -ac 2/);
  assert.equal(soft.seekPad, 0);

  const vaapi = hls.ffmpegArgs(hls.planHls({ ...hdr, hardware: { kind: 'vaapi', device: '/dev/dri/renderD128' } }, grantFor(browser)), { kind: 'vaapi', device: '/dev/dri/renderD128', tonemapx: true });
  const v = vaapi.args.join(' ');
  assert.match(v, /-init_hw_device vaapi=va:\/dev\/dri\/renderD128 -filter_hw_device va -hwaccel vaapi/);
  assert.match(v, /hwdownload,format=p010le,tonemapx=\S+format=nv12,hwupload,split=3/);
  assert.match(v, /scale_vaapi=w=1920:h=1080:format=nv12,setsar=1\[v0\]/);
  assert.ok(vaapi.fallback.join(' ').includes('libx264'), 'software to fall back on');

  const pgs = hls.ffmpegArgs(hls.planHls(probeOf([vstream(), astream(1, 'jpn'), sstream(2, 'eng', 'Full', 'hdmv_pgs_subtitle')]), grantFor(browser)), { kind: 'nvenc' });
  assert.match(pgs.args.join(' '), /\[0:0\]format=yuv420p\[pic\];\[pic\]\[0:2\]overlay,split=2/, 'burning is done in software');
  const ass = hls.ffmpegArgs(hls.planHls(dualAudio(), grantFor(browser, { burn: true })), { kind: 'software' });
  assert.match(ass.args.join(' '), /subtitles=filename=\{dir\}\/burn\.ass:fontsdir=\{dir\}/);
  assert.ok(ass.prepare[0].includes('-dump_attachment:t'));
});

test('playlists list every segment, relative to the sealed address, and nothing else is served', () => {
  const plan = hls.planHls(dualAudio(), grantFor(browser));
  const master = hls.masterPlaylist(plan);
  assert.ok(master.includes(`#EXT-X-SESSION-DATA:DATA-ID="app.kimono.audio-language",VALUE="${plan.audio.language}"`), 'the audio track\'s language is in the playlist');
  assert.match(master, /#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Full Subtitles",LANGUAGE="eng",DEFAULT=YES,AUTOSELECT=YES,FORCED=NO,URI="s1.m3u8"/);
  assert.match(master, /#EXT-X-STREAM-INF:BANDWIDTH=5000000,CODECS="avc1.640029,mp4a.40.2",RESOLUTION=1920x1080,FRAME-RATE=23.976,VIDEO-RANGE=SDR,SUBTITLES="subs",CLOSED-CAPTIONS=NONE\nv0.m3u8\n/);
  const media = hls.mediaPlaylist(plan, 0);
  assert.match(media, /#EXT-X-TARGETDURATION:11\n/);
  assert.match(media, /#EXT-X-PLAYLIST-TYPE:VOD/);
  assert.match(media, /#EXT-X-MAP:URI="v0\/init.mp4"\n#EXTINF:9.600,\nv0\/0.m4s\n/);
  assert.ok(media.trimEnd().endsWith('#EXT-X-ENDLIST'));
  assert.equal(media.match(/#EXTINF/g).length, plan.segments.length);
  assert.match(hls.subtitlePlaylist(plan, 1), /\ns1\/0.vtt\n/);

  assert.deepEqual(hls.hlsPath(['main.m3u8'], plan), { kind: 'master' });
  assert.deepEqual(hls.hlsPath(['v0.m3u8'], plan), { kind: 'playlist', output: 'v0' });
  assert.deepEqual(hls.hlsPath(['v0', '12.m4s'], plan), { kind: 'file', output: 'v0', file: '12.m4s' });
  assert.deepEqual(hls.hlsPath(['s1', '3.vtt'], plan), { kind: 'file', output: 's1', file: '3.vtt' });
  for (const bad of [['v1.m3u8'], ['s2', '0.vtt'], ['v0', '0.vtt'], ['s0', 'init.mp4'], ['v0', '..', 'x'], ['v0', `${plan.segments.length}.m4s`], ['v0', '-1.m4s']]) {
    assert.equal(hls.hlsPath(bad, plan), null, bad.join('/'));
  }
});

test('HLS addresses are sealed like stream addresses, and the two never open as each other', () => {
  const key = randomBytes(32);
  const grant = { stream: 'abc.def.ghi', username: 'akram', expiresAt: Date.now() + 60_000, ...grantFor(browser) };
  const sealed = hls.sealHls(key, grant);
  assert.deepEqual(hls.openHls(key, sealed), grant);
  assert.equal(hls.openHls(randomBytes(32), sealed), null);
  assert.equal(hls.openHls(key, sealed, Date.now() + 120_000), null, 'runs out');
  assert.equal(token.openStream(key, sealed), null, 'not a stream token');
  assert.equal(hls.openHls(key, token.sealStream(key, { url: 'u', username: 'a', expiresAt: Date.now() + 1000 })), null, 'nor the other way');
  assert.equal(hls.sessionOf(sealed), hls.sessionOf(sealed));
  assert.match(hls.sessionOf(sealed), /^[a-f0-9]{32}$/);
});

/* ───── Quality per device ───── */

test('quality: chosen just now, else the device, else the person', () => {
  const db = fresh();
  const prefs = { ...model.defaultPrefs, quality: '1080' };
  assert.equal(model.qualityFor(null, null, prefs), '1080');
  model.setDeviceQuality(db, 'a', 'tv-living', '2160');
  assert.equal(model.deviceQualityOf(db, 'a', 'tv-living'), '2160');
  assert.equal(model.deviceQualityOf(db, 'b', 'tv-living'), null, 'per person');
  assert.equal(model.deviceQualityOf(db, 'a', 'phone'), null);
  assert.equal(model.qualityFor(null, model.deviceQualityOf(db, 'a', 'tv-living'), prefs), '2160');
  assert.equal(model.qualityFor('saver', '2160', prefs), 'saver', 'the player\'s pick wins for that play');
  model.setDeviceQuality(db, 'a', 'tv-living', '720');
  assert.equal(model.deviceQualityOf(db, 'a', 'tv-living'), '720');
  const merged = model.devicePrefsOf(db, 'a', 'tv-living');
  assert.deepEqual([merged.quality, merged.device], ['720', { id: 'tv-living', quality: '720' }]);
  model.setDeviceQuality(db, 'a', 'tv-living', null);
  assert.deepEqual(model.devicePrefsOf(db, 'a', 'tv-living').device, { id: 'tv-living', quality: null });
  assert.equal(model.devicePrefsOf(db, 'a', null).device, null);
  assert.equal(model.cleanQuality('4k'), null);
  assert.equal(model.cleanDeviceId('web:3f2a-91'), 'web:3f2a-91');
  assert.equal(model.cleanDeviceId('a b'), null);
  assert.equal(model.cleanDeviceId('x'.repeat(200)), null);
});

test('the Quality menu offers only sizes that play here', () => {
  const sizes = (...hs) => hs.map((height) => ({ height }));
  const values = (o) => o.map((x) => x.value);
  assert.deepEqual(values(releases.qualityOptions(sizes(2160, 1080), tv)), ['auto', 'best', '2160', '1080', 'saver']);
  assert.deepEqual(values(releases.qualityOptions(sizes(2160, 1080), { ...tv, maxHeight: 1080 })), ['auto', 'best', '1080', 'saver'], '4K only on a screen that shows it');
  assert.deepEqual(values(releases.qualityOptions(sizes(1080), tv)), ['auto', 'best', '1080', 'saver']);
  assert.deepEqual(values(releases.qualityOptions(sizes(1080), tv, true)), ['auto', 'best', '1080', '720', 'saver'], 'HLS scales down');
  assert.deepEqual(values(releases.qualityOptions([], tv)), ['auto']);
  assert.deepEqual(releases.qualityOptions(sizes(2160), tv, true).map((x) => x.label), ['Auto', 'Best picture', '4K', '1080p', '720p', 'Data saver']);
});

/* ───── Watch Together ───── */

const T = party.together;
const start = (now = 1_000_000, over = {}) => party.newParty('p-abcdefgh', { username: 'Akram', client: 'akram-tab1' }, { titleId: 'tv-1', season: 1, episode: 3, position: 120, ...over }, ['Sami', 'akram', 'mo'], now);
/** A tick with every screen still connected (the live channel keeps them seen). */
const live = (p, now) => party.tick(party.seen(p, p.members.map((m) => m.client), now), now);
/** A party with akram and sami both ready and playing from 120 s at `now`. */
function playing(now = 1_000_000) {
  let p = start(now - 5000);
  p = party.report(p, { client: 'sami-tab1', username: 'sami' }, 'loading', now - 4000);
  p = party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', now - 3000);
  p = party.tick(p, now - 3000).party;
  p = party.report(p, { client: 'sami-tab1', username: 'sami' }, 'ready', now - 2000);
  p = party.tick(p, now - 2000).party;
  const cmd = party.command(p, { username: 'akram' }, { type: 'seek', position: 120 }, p.seq, now);
  assert.ok(cmd.ok);
  return party.command(cmd.party, { username: 'akram' }, { type: 'play' }, cmd.party.seq, now).party;
}

test('the timeline says where everyone should be', () => {
  const t = { playing: true, position: 100, rate: 1, at: 10_000 };
  assert.equal(party.positionAt(t, 10_000), 100);
  assert.equal(party.positionAt(t, 12_500), 102.5);
  assert.equal(party.positionAt({ ...t, rate: 1.5 }, 12_000), 103);
  assert.equal(party.positionAt({ ...t, playing: false }, 99_000), 100, 'paused stays put');
  assert.equal(party.positionAt(t, 9_000), 100, 'a start set ahead holds until then');
});

test('drift is nudged out by the rate, and seeked out past 2 s', () => {
  assert.deepEqual(party.correction(50.1, 50, false), { seek: null, rate: 1, correcting: false }, 'within 150 ms is left alone');
  const ahead = party.correction(50.5, 50, false);
  assert.equal(ahead.seek, null);
  assert.ok(ahead.rate < 1 && ahead.rate >= 0.95, `ahead slows down (${ahead.rate})`);
  const behind = party.correction(49.5, 50, false);
  assert.ok(behind.rate > 1 && behind.rate <= 1.05, `behind speeds up (${behind.rate})`);
  assert.equal(party.correction(51.9, 50, false).rate, 0.95, 'never more than 5%');
  assert.equal(party.correction(48.1, 50, false).rate, 1.05);
  assert.equal(party.correction(52.5, 50, false).seek, 50, 'over 2 s seeks');
  assert.equal(party.correction(47, 50, true).seek, 50);
  assert.equal(party.correction(50.1, 50, true).correcting, true, 'once correcting, keeps on to within 40 ms');
  assert.equal(party.correction(50.03, 50, true).correcting, false);
  assert.ok(Math.abs(party.correction(50.5, 50, false, 1.5).rate - 1.5 * ahead.rate) < 1e-9, 'relative to the party rate');
  /* Played out: a screen 1 s behind, nudged every 250 ms, is back within 40 ms inside 30 s and never overshoots by more than that. */
  let local = 49, expected = 50, correcting = false, worst = 0;
  for (let i = 0; i < 120; i++) {
    const c = party.correction(local, expected, correcting);
    correcting = c.correcting;
    local += 0.25 * c.rate; expected += 0.25;
    if (i > 20) worst = Math.max(worst, local - expected);
  }
  assert.ok(Math.abs(local - expected) < 0.15, `caught up (${(local - expected).toFixed(3)})`);
  assert.ok(worst < 0.05, 'no overshoot');
});

test('the server clock is read from the quickest pings', () => {
  /* Server 5 s ahead; one slow ping with a lopsided leg. */
  const samples = [
    { sent: 1000, received: 1040, server: 6020 },
    { sent: 2000, received: 2030, server: 7015 },
    { sent: 3000, received: 3400, server: 8350 },
    { sent: 4000, received: 4036, server: 9018 },
    { sent: 5000, received: 5900, server: 10_100 },
    { sent: 6000, received: 6032, server: 11_016 },
  ];
  const c = party.clockOffset(samples);
  assert.equal(c.rtt, 30);
  assert.ok(Math.abs(c.offset - 5000) <= 2, `offset ${c.offset}`);
  assert.equal(party.clockOffset([]), null);
  assert.equal(party.clockOffset([{ sent: 10, received: 5, server: 0 }]), null, 'a clock that went backwards is no sample');
  assert.equal(party.clockOffset([{ sent: 0, received: 100, server: 1050 }]).offset, 1000);
});

test('a new party waits for its host to load, then plays', () => {
  let p = start(1000);
  assert.equal(p.host, 'akram');
  assert.deepEqual(p.invited, ['sami', 'mo'], 'invites without the host, lower case');
  assert.equal(p.hold.reason, 'loading');
  assert.equal(party.tick(p, 1500).party.hold?.reason, 'loading');
  p = party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', 2000);
  p = party.tick(p, 2000).party;
  assert.equal(p.hold, null);
  assert.equal(p.timeline.playing, true);
  assert.equal(p.timeline.at, 2000 + T.lead, 'starts a moment ahead');
  assert.equal(party.positionAt(p.timeline, 2000 + T.lead + 1000), 121);
});

test('stale seeks lose; play and pause always land; screens ignore old news', () => {
  let p = playing();
  const seen = p.seq;
  const a = party.command(p, { username: 'akram' }, { type: 'seek', position: 300 }, seen, 1_001_000);
  assert.ok(a.ok);
  const b = party.command(a.party, { username: 'sami' }, { type: 'seek', position: 50 }, seen, 1_001_100);
  assert.equal(b.ok, false);
  assert.equal(b.reason, 'stale', 'sami seeked a timeline that had already moved');
  assert.equal(party.positionAt(b.party.timeline, 1_001_000), 300);
  const pause = party.command(a.party, { username: 'sami' }, { type: 'pause' }, seen, 1_001_200);
  assert.ok(pause.ok, 'a pause from an older view still pauses');
  assert.equal(pause.party.timeline.playing, false);
  assert.ok(Math.abs(pause.party.timeline.position - 300.2) < 1e-9);
  const again = party.command(pause.party, { username: 'akram' }, { type: 'pause' }, pause.party.seq, 1_001_300);
  assert.equal(again.changed, false, 'pausing what is paused changes nothing');
  /* Someone arriving or buffering isn't a timeline change: a seek made since still lands. */
  let q = party.report(pause.party, { client: 'mo-phone1', username: 'mo' }, 'loading', 1_001_400);
  assert.ok(q.seq > pause.party.seq, 'presence is news');
  assert.ok(party.command(q, { username: 'akram' }, { type: 'seek', position: 10 }, pause.party.seq, 1_001_500).ok);
  assert.equal(party.newer(5, 5), false);
  assert.equal(party.newer(5, 6), true);
  q = party.report(q, { client: 'mo-phone1', username: 'mo' }, 'loading', 1_001_600);
  assert.equal(q.seq, party.report(pause.party, { client: 'mo-phone1', username: 'mo' }, 'loading', 1_001_400).seq, 'the same report twice is not news');
});

test('a pause keeps the frame the presser saw, within reason', () => {
  const p = playing(1_000_000);
  const own = party.command(p, { username: 'sami' }, { type: 'pause', position: 129.6 }, p.seq, 1_010_000);
  assert.equal(own.party.timeline.position, 129.6);
  const wild = party.command(p, { username: 'sami' }, { type: 'pause', position: 5 }, p.seq, 1_010_000);
  assert.equal(wild.party.timeline.position, 130, 'a position far from the party\'s is not trusted');
});

test('someone buffering past 1.5 s pauses everyone, and everyone starts again together', () => {
  let p = playing(1_000_000);
  p = party.report(p, { client: 'sami-tab1', username: 'sami' }, 'buffering', 1_010_000);
  assert.equal(party.tick(p, 1_011_000).party.hold, null, 'a blip under 1.5 s holds nobody');
  const held = party.tick(p, 1_011_600).party;
  assert.equal(held.hold.reason, 'buffering');
  assert.deepEqual(held.hold.waitingFor, ['sami-tab1']);
  assert.equal(held.timeline.playing, false);
  assert.ok(Math.abs(held.timeline.position - (120 + 11.6 - 1.5)) < 1e-6, 'back to about where sami stopped');
  assert.ok(held.moved === held.seq, 'a hold moves the timeline');
  /* Paused during the wait: stays paused after it. */
  const paused = party.command(held, { username: 'akram' }, { type: 'pause' }, held.seq, 1_012_000).party;
  assert.equal(paused.hold.resume, false);
  const replay = party.command(paused, { username: 'akram' }, { type: 'play' }, paused.seq, 1_012_100).party;
  assert.equal(replay.hold.resume, true, 'play during a wait plays once it\'s over');
  let back = party.report(replay, { client: 'sami-tab1', username: 'sami' }, 'ready', 1_014_000);
  back = party.tick(back, 1_014_000).party;
  assert.equal(back.hold, null);
  assert.equal(back.timeline.playing, true);
  assert.equal(back.timeline.at, 1_014_000 + T.lead);
  assert.equal(back.timeline.position, held.timeline.position, 'from where it held');
  const staysPaused = party.tick(party.report(paused, { client: 'sami-tab1', username: 'sami' }, 'ready', 1_014_000), 1_014_000).party;
  assert.equal(staysPaused.hold, null);
  assert.equal(staysPaused.timeline.playing, false);
});

test('a screen that keeps buffering or drops off stops holding the rest', () => {
  let p = playing(1_000_000);
  p = party.report(p, { client: 'sami-tab1', username: 'sami' }, 'buffering', 1_010_000);
  p = live(p, 1_012_000).party;
  assert.ok(p.hold);
  assert.ok(live(p, 1_029_000).party.hold, 'still waiting at 19 s');
  const gaveUp = live(p, 1_030_500).party;
  assert.equal(gaveUp.hold, null, 'after 20 s the rest carry on');
  assert.equal(gaveUp.timeline.playing, true);
  assert.equal(live(gaveUp, 1_031_000).party.hold, null, 'and the same stall doesn\'t hold them again');
  /* Dropped: no word for 15 s, so not waited for. */
  let q = playing(2_000_000);
  q = party.report(q, { client: 'sami-tab1', username: 'sami' }, 'buffering', 2_001_000);
  q = party.tick(q, 2_003_000).party;
  assert.ok(q.hold);
  q = party.seen(q, ['akram-tab1'], 2_016_500);
  const left = party.tick(q, 2_016_500).party;
  assert.equal(left.hold, null, 'sami went quiet');
  assert.equal(left.members.find((m) => m.client === 'sami-tab1').state, 'buffering');
  const dropped = party.tick(party.seen(left, ['akram-tab1'], 2_062_000), 2_062_000).party;
  assert.deepEqual(dropped.members.map((m) => m.client), ['akram-tab1'], 'off the list after a minute');
});

test('someone joining late lands where the party is without holding it', () => {
  let p = playing(1_000_000);
  p = party.report(p, { client: 'mo-phone1', username: 'mo' }, 'loading', 1_005_000);
  p = party.tick(p, 1_009_000).party;
  assert.equal(p.hold, null, 'loading late holds nobody');
  assert.equal(p.timeline.playing, true);
  assert.ok(Math.abs(party.positionAt(p.timeline, 1_009_000) - 129) < 1e-9);
  /* Once they're in, a real stall of theirs is everyone's. */
  p = party.report(p, { client: 'mo-phone1', username: 'mo' }, 'ready', 1_010_000);
  p = party.report(p, { client: 'mo-phone1', username: 'mo' }, 'buffering', 1_020_000);
  assert.equal(party.tick(p, 1_022_000).party.hold?.waitingFor[0], 'mo-phone1');
});

test('the next episode: one countdown, then everyone together', () => {
  let p = playing(1_000_000);
  const to = { season: 1, episode: 4, skipped: 0 };
  const c = party.command(p, { username: 'sami' }, { type: 'countdown', to }, p.seq, 1_100_000);
  assert.equal(c.party.countdown.endsAt, 1_100_000 + T.countdown);
  const twice = party.command(c.party, { username: 'akram' }, { type: 'countdown', to: { season: 9, episode: 9, skipped: 0 } }, c.party.seq, 1_100_100);
  assert.equal(twice.changed, false, 'the first countdown stands');
  assert.equal(live(c.party, 1_105_000).party.timeline.episode, 3);
  p = live(c.party, 1_110_000).party;
  assert.deepEqual([p.timeline.season, p.timeline.episode, p.timeline.position, p.countdown], [1, 4, 0, null]);
  assert.equal(p.hold.reason, 'loading');
  assert.deepEqual(p.hold.waitingFor.sort(), ['akram-tab1', 'sami-tab1']);
  assert.ok(p.members.every((m) => m.state === 'loading'), 'nobody counts as ready on the old episode');
  p = party.tick(party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', 1_112_000), 1_112_000).party;
  assert.deepEqual(p.hold.waitingFor, ['sami-tab1'], 'waiting for the slower one');
  p = party.tick(party.report(p, { client: 'sami-tab1', username: 'sami' }, 'ready', 1_113_000), 1_113_000).party;
  assert.equal(p.hold, null);
  assert.equal(p.timeline.at, 1_113_000 + T.lead);
  /* Watch credits, for everyone. */
  const cancel = party.command(c.party, { username: 'akram' }, { type: 'cancel-countdown' }, c.party.seq, 1_101_000);
  assert.equal(cancel.party.countdown, null);
  assert.equal(live(cancel.party, 1_120_000).party.timeline.episode, 3);
  /* A slow screen doesn't keep a new episode waiting for ever. */
  const slow = party.tick(party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', 1_113_000), 1_113_000).party;
  const ep5 = party.command(party.seen(slow, ['akram-tab1', 'sami-tab1'], 1_200_000), { username: 'akram' }, { type: 'episode', season: 1, episode: 5 }, slow.seq, 1_200_000).party;
  const ready = party.tick(party.report(ep5, { client: 'akram-tab1', username: 'akram' }, 'ready', 1_201_000), 1_201_000).party;
  assert.ok(ready.hold);
  const stillSlow = party.seen(ready, ['akram-tab1', 'sami-tab1'], 1_230_500);
  assert.equal(party.tick(stillSlow, 1_230_500).party.hold, null, 'after 30 s the rest start');
});

test('host-only, host hand-over, and the party ending', () => {
  let p = playing(1_000_000);
  assert.equal(party.command(p, { username: 'sami' }, { type: 'host-only', on: true }, p.seq, 1_001_000).reason, 'host-only', 'only the host sets it');
  p = party.command(p, { username: 'akram' }, { type: 'host-only', on: true }, p.seq, 1_001_000).party;
  for (const cmd of [{ type: 'pause' }, { type: 'seek', position: 3 }, { type: 'episode', season: 1, episode: 1 }, { type: 'skip-wait' }]) {
    assert.equal(party.command(p, { username: 'sami' }, cmd, p.seq, 1_002_000).reason, 'host-only', cmd.type);
  }
  assert.ok(party.command(p, { username: 'AKRAM' }, { type: 'pause' }, p.seq, 1_002_000).ok);
  const gone = party.leave(p, 'akram-tab1', 1_003_000);
  assert.equal(gone.host, 'sami', 'the host left: the next person takes over');
  assert.ok(gone.seq > p.seq);
  /* Everyone gone: ends after a while, not before. */
  let empty = party.leave(gone, 'sami-tab1', 1_004_000);
  empty = party.tick(empty, 1_004_000).party;
  assert.equal(empty.ended, false);
  assert.equal(party.tick(empty, 1_004_000 + T.endAfter - 1).party.ended, false);
  const back = party.report(empty, { client: 'sami-tab2', username: 'sami' }, 'loading', 1_100_000);
  assert.equal(party.tick(back, 1_004_000 + T.endAfter).party.ended, false, 'someone came back');
  const ended = party.tick(empty, 1_004_000 + T.endAfter).party;
  assert.equal(ended.ended, true);
  assert.equal(party.command(ended, { username: 'sami' }, { type: 'play' }, ended.seq, 1_500_000).ok, false);
});

test('someone is asked, in, or out of a party, and nothing else', () => {
  let p = start();
  assert.equal(party.placeOf(p, 'Akram'), 'in', 'whoever starts it is in it');
  assert.equal(party.placeOf(p, 'sami'), 'invited');
  assert.equal(party.placeOf(p, 'lea'), 'out');
  /* Coming ends the asking. */
  p = party.report(p, { client: 'sami-tab1', username: 'Sami' }, 'loading', 1_001_000);
  assert.equal(party.placeOf(p, 'sami'), 'in');
  assert.deepEqual(p.invited, ['mo']);
  assert.deepEqual(party.viewOf(p, 1_001_000).joined, ['akram', 'sami']);
  /* Closing the player is stepping away: not watching, still in, and never asked again. */
  const away = party.stepOut(p, 'sami-tab1', 1_002_000);
  assert.equal(away.members.some((m) => m.username === 'sami'), false);
  assert.equal(party.placeOf(away, 'sami'), 'in');
  assert.ok(away.seq > p.seq);
  assert.equal(party.stepOut(away, 'sami-tab1', 1_002_500), away, 'twice is once');
  /* So is dropping off. */
  const dropped = party.tick(party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', 1_090_000), 1_090_000).party;
  assert.equal(dropped.members.some((m) => m.username === 'sami'), false);
  assert.equal(party.placeOf(dropped, 'sami'), 'in');
  /* Asking someone who's in it asks nobody. */
  assert.equal(party.invite(away, ['sami'], 1_003_000), away);
  /* Leaving is out: from the player, or from a page with no screen in it. */
  assert.equal(party.placeOf(party.leave(p, 'sami-tab1', 1_003_000), 'sami'), 'out');
  const left = party.leave(away, 'sami-page', 1_003_000, 'Sami');
  assert.equal(party.placeOf(left, 'sami'), 'out');
  assert.ok(left.seq > away.seq);
  /* With another screen of theirs still watching, they're still in. */
  const two = party.report(p, { client: 'sami-tv', username: 'sami' }, 'ready', 1_001_500);
  assert.equal(party.placeOf(party.leave(two, 'sami-tab1', 1_003_000), 'sami'), 'in');
  /* And can be asked back. */
  assert.equal(party.placeOf(party.invite(left, ['sami'], 1_004_000), 'sami'), 'invited');
  /* Going into another party takes them out of this one, every screen of theirs. */
  const moved = party.takeOut(two, 'Sami', 1_005_000);
  assert.equal(party.placeOf(moved, 'sami'), 'out');
  assert.equal(moved.members.some((m) => m.username === 'sami'), false);
  assert.equal(party.takeOut(moved, 'sami', 1_006_000), moved);
  assert.equal(party.takeOut(p, 'akram', 1_005_000).host, 'sami', 'the host went: the next person takes over');
  /* Over once nobody has watched for long enough. */
  const empty = party.tick(party.stepOut(away, 'akram-tab1', 1_010_000), 1_010_000).party;
  assert.equal(party.over(empty, 1_010_000 + T.endAfter - 1), false);
  assert.equal(party.over(empty, 1_010_000 + T.endAfter), true);
});

test('commands are read carefully from the wire', () => {
  assert.deepEqual(party.parseCommand({ type: 'seek', position: 12.5 }), { type: 'seek', position: 12.5 });
  assert.equal(party.parseCommand({ type: 'seek', position: '12' }), null);
  assert.equal(party.parseCommand({ type: 'explode' }), null);
  assert.deepEqual(party.parseCommand({ type: 'pause', position: Infinity }), { type: 'pause' });
  assert.equal(party.parseCommand({ type: 'countdown' }), null, 'the server works out the next episode itself');
  const p = playing();
  assert.equal(party.command(p, { username: 'akram' }, { type: 'seek', position: -4 }, p.seq, 1_000_100).reason, 'invalid');
  assert.equal(party.command(p, { username: 'akram' }, { type: 'rate', rate: 9 }, p.seq, 1_000_100).reason, 'invalid');
  assert.equal(party.command(p, { username: 'akram' }, party.parseCommand({ type: 'episode', season: 'x', episode: 2 }), p.seq, 1_000_100).reason, 'invalid');
  assert.equal(party.cleanClient('abc'), null);
  assert.equal(party.cleanClient('web-1234567'), 'web-1234567');
  assert.equal(party.cleanPartyId('../../etc'), null);
});

test('chat keeps the last 50 lines; invites and declines', () => {
  let p = start();
  for (let i = 0; i < 60; i++) p = party.addChat(p, 'Sami', `  line   ${i} `, `c${i}`, 1_000_000 + i).party;
  assert.equal(p.chat.length, 50);
  assert.equal(p.chat[49].text, 'line 59');
  assert.equal(p.chat[0].username, 'sami');
  assert.equal(party.addChat(p, 'sami', '   ', 'x', 1), null);
  assert.equal(party.addChat(p, 'sami', 'x'.repeat(900), 'y', 1).line.text.length, 300);
  p = party.invite(p, ['Lea', 'sami', 'akram'], 2_000_000);
  assert.deepEqual(p.invited, ['sami', 'mo', 'lea']);
  p = party.decline(p, 'MO', 2_000_001);
  assert.deepEqual(p.invited, ['sami', 'lea']);
});

test('parties are kept in the database and found by who is in them', () => {
  const db = fresh();
  party.migrateTogether(db);
  const p = start(Date.now());
  party.saveParty(db, p);
  assert.deepEqual(party.loadParty(db, p.id), p);
  assert.equal(party.partiesFor(db, 'Sami', Date.now()).length, 1, 'invited');
  assert.equal(party.partiesFor(db, 'akram', Date.now()).length, 1, 'host');
  assert.equal(party.partiesFor(db, 'lea', Date.now()).length, 0);
  party.saveParty(db, { ...p, ended: true });
  assert.equal(party.partiesFor(db, 'sami', Date.now()).length, 0, 'ended parties are gone');
  party.saveParty(db, { ...p, id: 'p-old000000', updatedAt: Date.now() - 13 * 60 * 60 * 1000 });
  party.endForgotten(db, Date.now());
  assert.equal(party.loadParty(db, 'p-old000000').ended, false, 'the body is kept as it was; the row is marked');
  assert.equal(db.prepare("SELECT ended FROM parties WHERE id = 'p-old000000'").get().ended, 1);
  const view = party.viewOf(party.report(p, { client: 'sami-tab1', username: 'sami' }, 'ready', p.createdAt + 10_000), p.createdAt + 16_000);
  assert.deepEqual(view.members.map((m) => [m.client, m.present]), [['akram-tab1', false], ['sami-tab1', true]]);
  assert.equal('chat' in view, false);
});

test('a change says who made it; the party\'s own moves say nobody', () => {
  const p = playing(1_000_000);
  const paused = party.command(p, { username: 'Sami', client: 'sami-tab1' }, { type: 'pause' }, p.seq, 1_001_000).party;
  assert.deepEqual(paused.by, { username: 'sami', client: 'sami-tab1', type: 'pause' });
  const noop = party.command(paused, { username: 'akram', client: 'akram-tab1' }, { type: 'pause' }, paused.seq, 1_001_100).party;
  assert.equal(noop.by.username, 'sami', 'nothing changed, nothing claimed');
  const hostOnly = party.command(paused, { username: 'akram', client: 'akram-tab1' }, { type: 'host-only', on: true }, paused.seq, 1_001_200).party;
  assert.equal(hostOnly.by.type, 'pause', 'the host switch isn\'t a timeline change');
  let stall = party.report(p, { client: 'sami-tab1', username: 'sami' }, 'buffering', 1_002_000);
  stall = party.tick(stall, 1_003_600).party;
  assert.equal(stall.by, null);
});

test('with nobody ready, nobody is given up on', () => {
  /* The host's stream takes 40 s to start: the party waits rather than running ahead of everyone. */
  let p = start(1_000_000);
  p = live(p, 1_040_000).party;
  assert.equal(p.hold?.reason, 'loading');
  p = live(party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', 1_041_000), 1_041_000).party;
  assert.equal(p.hold, null);
  /* Everyone stalls at once: hold for as long as it takes. */
  p = party.report(playing(2_000_000), { client: 'sami-tab1', username: 'sami' }, 'buffering', 2_001_000);
  p = party.report(p, { client: 'akram-tab1', username: 'akram' }, 'buffering', 2_001_000);
  p = live(p, 2_003_000).party;
  assert.ok(p.hold);
  assert.ok(live(p, 2_060_000).party.hold, 'still holding a minute later');
  p = live(party.report(p, { client: 'akram-tab1', username: 'akram' }, 'ready', 2_061_000), 2_061_000).party;
  assert.equal(p.hold, null, 'akram is ready, and sami has been stuck 60 s: carry on');
});

test('a party view names the episodes the way each person sees the show', () => {
  let p = playing(1_000_000);
  p = party.command(p, { username: 'akram' }, { type: 'countdown', to: { season: 1, episode: 4, skipped: 0 } }, p.seq, 1_001_000).party;
  const view = party.viewOf(p, 1_001_000);
  const single = party.labelView(view, (s, e) => labels.episodeLabel('single', s, e));
  assert.equal(single.timeline.label, 'E3');
  assert.equal(single.countdown.to.label, 'E4');
  const seasons = party.labelView(view, (s, e) => labels.episodeLabel('seasons', s, e));
  assert.equal(seasons.countdown.to.label, 'S1:E4', 'per person: the same party, their own layout');
  const abs = new Map([['1:3', 27], ['1:4', 28]]);
  assert.equal(party.labelView(view, (s, e) => labels.episodeLabel('continuous', s, e, abs.get(`${s}:${e}`))).countdown.to.label, 'E28');
  assert.equal(view.timeline.label, undefined, 'the stored view is left alone');
  assert.equal(party.labelView(view, null), view, 'no namer: as it was');
  const film = party.viewOf(party.newParty('p-film00000', { username: 'a', client: 'a-tab0001' }, { titleId: 'movie-1', season: 0, episode: 0, position: 0 }, [], 1), 1);
  assert.equal(party.labelView(film, () => 'E1').timeline.label, undefined, 'films have no episode label');
  assert.equal(party.labelView(view, (s, e) => `E${e}`).countdown.to.skipped, 0);
});

test('a slow probe is asked again; only an unreadable copy fails the play', () => {
  assert.equal(hls.probeOutcome(200), 'ok');
  assert.equal(hls.probeOutcome(422), 'unreadable');
  for (const status of [504, 502, 503, 500, 401, null]) assert.equal(hls.probeOutcome(status), 'slow', String(status));
  assert.ok(hls.probeAttempts >= 2);
});

/* ───── Streams per person, and who's slow (flow.ts) ───── */

const bytesOf = (chunks, delayMs = 0) => new ReadableStream({
  async pull(c) { if (!chunks.length) return c.close(); if (delayMs) await new Promise((r) => setTimeout(r, delayMs)); c.enqueue(chunks.shift()); },
});

test('the encoder starts in the segment the player resumes from', () => {
  const segments = [0, 8.2, 16.4, 24.6];
  assert.equal(hls.startSegment(segments, 0), 0);
  assert.equal(hls.startSegment(segments, undefined), 0);
  assert.equal(hls.startSegment(segments, 16.4), 2);
  assert.equal(hls.startSegment(segments, 20), 2);
  assert.equal(hls.startSegment(segments, 999), 3);
});

test('two streams per person; a third waits until one stops, and what plays carries on', async () => {
  flow.forgetFlows();
  flow.asked('sami', 'tv-1:1:1'); flow.asked('sami', 'tv-1:1:2');
  const a = flow.tracked(bytesOf([new Uint8Array(10)]), 'sami', 'tv-1:1:1');
  const b = flow.tracked(bytesOf([new Uint8Array(10)]), 'sami', 'tv-1:1:2');
  assert.equal(flow.tooMany('sami', 'tv-1:1:3'), true);
  assert.equal(flow.tooMany('sami', 'tv-1:1:1'), false, 'a quality switch or another range of the same episode');
  assert.equal(flow.tooMany('noor', 'tv-1:1:3'), false, 'per person');
  await a.cancel(); await b.cancel();
  const later = Date.now() + 60_000;
  assert.equal(flow.tooMany('sami', 'tv-1:1:3', later), false, 'stopped streams free their slot');
  assert.deepEqual(flow.streamsOf('sami', undefined, later), []);
});

test('a connection held open with no player on it (the packager, a player gone) frees its slot', () => {
  flow.forgetFlows();
  let now = 0;
  const clock = () => now;
  flow.asked('sami', 'a', 0); flow.asked('sami', 'b', 0);
  flow.tracked(bytesOf([]), 'sami', 'a', clock);
  flow.tracked(bytesOf([]), 'sami', 'b', clock);
  assert.equal(flow.tooMany('sami', 'c', 10_000), true);
  flow.heard('sami', 'a', 40_000);
  assert.deepEqual(flow.streamsOf('sami', undefined, 60_000), ['a'], 'a progress report keeps a counted; b went quiet');
  assert.equal(flow.tooMany('sami', 'c', 60_000), false);
  assert.deepEqual(flow.streamsOf('sami', undefined, 90_000), [], 'nothing heard from either');
  flow.heard('sami', 'z', 90_000);
  assert.deepEqual(flow.streamsOf('sami', undefined, 90_000), [], 'a report alone starts nothing');
});

test('ending my streams frees both slots and stops the addresses already handed out', async () => {
  flow.forgetFlows();
  const before = Date.now() + flow.streamLifeMs - 1;
  flow.asked('sami', 'a'); flow.asked('sami', 'b');
  const a = flow.tracked(bytesOf([new Uint8Array(10), new Uint8Array(10)], 50), 'sami', 'a');
  assert.equal(flow.tooMany('sami', 'c'), true);
  assert.equal(flow.endStreams('sami'), 2);
  assert.equal(flow.tooMany('sami', 'c'), false);
  await assert.rejects(a.getReader().read(), 'an open relay is cut');
  assert.equal(flow.endedBefore('sami', before), true, 'an old address no longer opens');
  await new Promise((r) => setTimeout(r, 2));
  assert.equal(flow.endedBefore('sami', Date.now() + flow.streamLifeMs), false, 'a new play does');
  assert.equal(flow.endedBefore('noor', before), false);
});

test('skip reads wait while a play is starting or its source lags, not while plays run smoothly', () => {
  flow.forgetFlows();
  let now = 0;
  const clock = () => now;
  assert.equal(flow.playbackNeedsSource(now), false, 'nobody watching');
  flow.tracked(bytesOf([]), 'sami', 'tv-1:1:1', clock);
  assert.equal(flow.playbackNeedsSource(now), true, 'a play just started');
  now = 100_000;
  flow.waitOn('sami', 'tv-1:1:1', clock)();
  assert.equal(flow.playbackNeedsSource(now), false, 'playing smoothly');
  const over = flow.waitOn('sami', 'tv-1:1:1', clock);
  now = 112_000;
  assert.equal(flow.playbackNeedsSource(now), true, 'the source is lagging');
  over();
});

test('a stall is the server when the relay waits on the source, else the connection', async () => {
  flow.forgetFlows();
  let now = 0;
  const clock = () => now;
  flow.tracked(bytesOf([]), 'sami', 'slow', clock);
  const over = flow.waitOn('sami', 'slow', clock);
  now = 5000;
  assert.equal(flow.verdict('sami', 'slow', now).slow, 'server', 'a read still waiting');
  over();
  now = 5500;
  assert.equal(flow.verdict('sami', 'slow', now).slow, 'server');
  flow.tracked(bytesOf([]), 'sami', 'fast', clock);
  flow.waitOn('sami', 'fast', clock)();
  now = 12_000;
  assert.equal(flow.verdict('sami', 'fast', now).slow, 'connection');
  assert.equal(flow.verdict('sami', 'nothing', now).slow, null);
});

test('two screens each until an admin approves more; asking twice is one request', () => {
  const db = new DatabaseSync(':memory:');
  model.migrate(db);
  assert.equal(screens.screensOf(db, 'sami'), 2);
  assert.equal(screens.askForScreens(db, 'sami', 1).want, 3);
  assert.equal(screens.askForScreens(db, 'sami', 2).at, 1, 'the first ask stands');
  assert.deepEqual(screens.screenAsks(db).map((a) => [a.username, a.have, a.want]), [['sami', 2, 3]]);
  assert.equal(screens.decideScreens(db, 'sami', true), 3);
  assert.equal(screens.screensOf(db, 'sami'), 3);
  assert.deepEqual(screens.screenAsks(db), []);
  screens.askForScreens(db, 'sami');
  assert.equal(screens.decideScreens(db, 'sami', false), null);
  assert.equal(screens.screensOf(db, 'sami'), 3, 'declining keeps what they had');
  assert.throws(() => screens.decideScreens(db, 'sami', true));
  screens.setScreens(db, 'sami', 2);
  assert.equal(screens.screensOf(db, 'sami'), 2);
  assert.deepEqual(screens.moreScreens(db), []);
  flow.forgetFlows();
  flow.asked('sami', 'a'); flow.asked('sami', 'b');
  assert.equal(flow.tooMany('sami', 'c'), true);
  assert.equal(flow.tooMany('sami', 'c', Date.now(), 3), false, 'a third screen when allowed');
  assert.match(flow.tooManyNote(3), /^You're already watching on three screens/);
});

test("search keeps a common first name's films and shows, and someone named exactly brings their titles", () => {
  const movies = [{ id: 1, title: 'My Friend Rachid', popularity: 1 }, { id: 2, title: 'Rachid', popularity: 0.5 }, { id: 3, title: 'Fatna, A Woman Named Rachid', popularity: 9 }];
  const shows = [{ id: 10, name: 'Peut contenir des Rachid', popularity: 2 }];
  const people = [{ name: 'Rachid Badouri', popularity: 5, known_for: [{ media_type: 'movie', id: 99, title: 'Father Son Therapy' }] }];
  assert.deepEqual(tmdb.searchOrder('rachid', movies, shows, people).map((t) => `${t.media_type}-${t.id}`), ['movie-2', 'movie-3', 'tv-10', 'movie-1']);
  const named = tmdb.searchOrder('Rachid Badouri', [{ id: 5, title: 'Rachid Badouri - Rechargé', popularity: 1 }, { id: 99, title: 'Father Son Therapy', popularity: 3 }], [], people);
  assert.deepEqual(named.map((t) => `${t.media_type}-${t.id}`), ['movie-5', 'movie-99'], 'their best-known titles come after titles named for them, once');
});

test("a show TMDB doesn't list is a channel's playlists under its name, seasons oldest first", async () => {
  const yt = await import('../src/lib/watch/youtube.ts');
  const found = [
    { id: 'A', title: 'Rachid Show 2026 2M', channel: 'ChaHid Morocco', channelId: 'UCh6DQ6tKZyPyArCl41HBNiQ' },
    { id: 'B', title: 'Rachid Show', channel: '2MTV', channelId: 'UClozwh5URilIQpDFeXch8qw' },
    { id: 'C', title: 'Rachid Show 2025', channel: '2MTV', channelId: 'UClozwh5URilIQpDFeXch8qw', cover: 'eCLi8k_uIUo' },
    { id: 'D', title: 'Rachid Show: Season 2014', channel: '2MTV', channelId: 'UClozwh5URilIQpDFeXch8qw' },
    { id: 'E', title: 'Cuisine Choumicha', channel: '2MTV', channelId: 'UClozwh5URilIQpDFeXch8qw' },
  ];
  const shows = yt.showsFrom('rachid show', found);
  assert.equal(shows.length, 1, "the broadcaster's several seasons beat someone's one playlist");
  assert.equal(shows[0].channel, '2MTV');
  assert.equal(shows[0].cover, 'eCLi8k_uIUo');
  assert.ok(yt.isYoutubeId(shows[0].id));
  assert.equal(shows[0].id, yt.youtubeTitleId('UClozwh5URilIQpDFeXch8qw', 'Rachid show'), 'the id holds whatever the case');
  const seasons = yt.seasonsFrom(shows[0], [...found, { id: 'F', title: 'rachid show 2021-2022' }]).map((p) => p.id);
  assert.deepEqual(seasons, ['D', 'F', 'C', 'B'], 'by year, the one without a year last; other shows left out');
  assert.equal(yt.showsFrom('rachid show', found.slice(0, 1))[0].channel, 'ChaHid Morocco', 'when nobody has several, the first found stands');
  assert.equal(yt.showsFrom('rachid show 2m', found)[0].channel, '2MTV', 'a query with more than the name still finds it');
  assert.deepEqual(yt.showsFrom('dar lghezlane', [{ id: 'G', title: 'Dar', channel: 'X', channelId: 'UCx' }]), [], 'a short name inside a longer query is another show');
});

test("a YouTube season is its full episodes, clips left out", async () => {
  const yt = await import('../src/lib/watch/youtube.ts');
  const eps = yt.episodesFrom([
    { id: 'aaaaaaaaaaa', title: 'Rachid Show: Friday', seconds: 4580 },
    { id: 'bbbbbbbbbbb', title: 'A surprise on set', seconds: 43 },
    { id: 'ccccccccccc', title: '[Deleted video]', seconds: null },
    { id: 'ddddddddddd', title: 'Rachid Show with Eko', seconds: 5052 },
  ]);
  assert.deepEqual(eps.map((e) => [e.number, e.videoId, e.runtime, e.still]), [[1, 'aaaaaaaaaaa', 76, '/yt/aaaaaaaaaaa.jpg'], [2, 'ddddddddddd', 84, '/yt/ddddddddddd.jpg']]);
  assert.equal(yt.episodesFrom([{ id: 'x', title: 'Short show', seconds: 600 }]).length, 1, 'a show of short episodes keeps them');
});

test("YouTube thumbnails are images Kimono serves, and a YouTube show isn't 'no copy'", async () => {
  const images = await import('../src/lib/watch/images.ts');
  const labels = await import('../src/lib/watch/labels.ts');
  assert.deepEqual(images.imageRequest('w500', ['yt', 'eCLi8k_uIUo.jpg']), { size: 'w500', file: '-yt-eCLi8k_uIUo.jpg', type: 'image/jpeg' });
  assert.equal(images.imageRequest('w500', ['yt', '../x.jpg']), null);
  assert.equal(labels.availability({ id: 'yt-UClozwh5URilIQpDFeXch8qw.1234abcd', kind: 'series', status: 'Returning Series', imdbId: null }, undefined).state, 'ready');
  assert.equal(labels.availability({ id: 'tv-1', kind: 'series', status: 'Ended', imdbId: null }, undefined).state, 'missing');
});

test('friends: asking to join waits, is answered once, and a no holds off asking again', () => {
  const base = { from: 'ana', to: 'sami', titleId: 'tv:1', season: 1, episode: 2 };
  let { asks, ask } = friends.newAsk([], { ...base, id: 'a', at: 0 }, 0);
  assert.equal(ask.answer, 'waiting');
  /* Asking again while one waits is the same ask. */
  ({ asks, ask } = friends.newAsk(asks, { ...base, id: 'b', at: 10 }, 10));
  assert.equal(ask.id, 'a');
  assert.equal(asks.length, 1);
  /* Only the one asked answers, and a yes needs a party. */
  assert.equal(friends.answerAsk(asks, 'a', 'ana', true, 'p1', 20).ask, null);
  assert.equal(friends.answerAsk(asks, 'a', 'sami', true, null, 20).ask, null);
  ({ asks, ask } = friends.answerAsk(asks, 'a', 'sami', false, null, 20));
  assert.equal(ask.answer, 'no');
  assert.equal(friends.answerAsk(asks, 'a', 'sami', true, 'p1', 30).ask, null);
  assert.equal(friends.newAsk(asks, { ...base, id: 'c', at: 40 }, 40).ask, null);
  const later = friends.newAsk(asks, { ...base, id: 'd', at: 20 + friends.joinAsks.againAfter + 1 }, 20 + friends.joinAsks.againAfter + 1);
  assert.equal(later.ask.id, 'd');
  ({ asks, ask } = friends.answerAsk(later.asks, 'd', 'sami', true, 'p1', 50_000));
  assert.equal(ask.partyId, 'p1');
  /* Unanswered asks and old answers are let go. */
  assert.equal(friends.liveAsks(asks, 50_000 + friends.joinAsks.keepAnswer + 1).length, 0);
  const waiting = friends.newAsk([], { ...base, id: 'e', at: 0 }, 0).asks;
  assert.equal(friends.liveAsks(waiting, friends.joinAsks.waitFor + 1).length, 0);
  assert.equal(friends.cancelAsk(waiting, 'e', 'ana').length, 0);
  assert.equal(friends.cancelAsk(waiting, 'e', 'sami').length, 1);
});

test('friends: what is watched while invisible stays hidden until watched visibly', () => {
  const db = new DatabaseSync(':memory:');
  friends.migrateFriends(db);
  friends.noteWatched(db, 'Ana', 'tv:1', true);
  friends.noteWatched(db, 'ana', 'tv:2', false);
  assert.deepEqual([...friends.hiddenOf(db, 'ana')], ['tv:1']);
  friends.noteWatched(db, 'ana', 'tv:1', false);
  assert.equal(friends.hiddenOf(db, 'ana').size, 0);
});

test('start ring: shared out by how long each step takes, moving steadily, never back or full early', () => {
  const expected = [2000, 16000, 2000];
  const s = startRing.shares(expected);
  assert.ok(Math.abs(s.reduce((a, b) => a + b, 0) - 1) < 1e-9);
  assert.ok(s[1] > 0.7 && s[0] >= 0.09 && s[2] >= 0.09);
  /* The long middle step moves the ring through most of the circle, at its usual pace. */
  const at = (step, ms, fill = 0) => startRing.ringValue(step, ms, fill, expected);
  assert.ok(at(1, 8000) > at(1, 4000) + 0.15);
  assert.ok(at(1, 16000) < s[0] + s[1]);
  /* Overrunning creeps, never past the step's share; finishing moves on. */
  assert.ok(at(1, 60000) < s[0] + s[1] && at(1, 60000) > at(1, 16000));
  assert.ok(at(2, 0) >= at(1, 60000) - 0.05);
  assert.ok(at(2, 0, 1) > 0.98 && at(2, 0, 1) <= 0.99);
  assert.equal(at(3, 0), 1);
  /* What a step took is kept, at most seven of each; a step already done (under 50 ms) isn't. */
  let h = [[], [], []];
  for (let i = 0; i < 9; i++) h = startRing.noteStep(h, 1, 1000 * (i + 1));
  assert.equal(h[1].length, 7);
  assert.deepEqual(startRing.noteStep(h, 0, 10), h);
  assert.deepEqual(startRing.expectedOf(h).slice(1, 2), [6000]);
});

test('friends liked: loves count twice, the latest first; mine, dislikes and hidden ones stay out', () => {
  const db = new DatabaseSync(':memory:');
  model.migrate(db);
  friends.migrateFriends(db);
  model.setRating(db, 'sami', 'tv:1', 'up', 100);
  model.setRating(db, 'noor', 'tv:1', 'up', 200);
  model.setRating(db, 'sami', 'tv:2', 'love', 300);
  model.setRating(db, 'noor', 'tv:3', 'up', 400);
  model.setRating(db, 'noor', 'tv:4', 'down', 500);
  model.setRating(db, 'sami', 'tv:5', 'love', 600);
  model.setRating(db, 'me', 'tv:5', 'down', 700);
  model.setRating(db, 'noor', 'tv:6', 'love', 800);
  db.prepare('INSERT INTO friends_hidden (username, title_id) VALUES (?, ?)').run('noor', 'tv:6');
  assert.deepEqual(friends.likedByFriends(db, 'me', ['sami', 'noor']), ['tv:2', 'tv:1', 'tv:3']);
  assert.equal(db.prepare('SELECT rated_at FROM ratings WHERE username = ? AND title_id = ?').get('sami', 'tv:2').rated_at, 300);
});

test('friends watching: the most friends first, then the latest; old and hidden ones stay out', () => {
  const db = new DatabaseSync(':memory:');
  model.migrate(db);
  friends.migrateFriends(db);
  const at = (u, title, when) => db.prepare('INSERT INTO progress (username, title_id, season, episode, position, duration, updated_at) VALUES (?, ?, 1, 1, 60, 1200, ?)').run(u, title, when);
  at('sami', 'tv:1', 1000); at('noor', 'tv:1', 900);
  at('sami', 'tv:2', 2000);
  at('noor', 'tv:3', 3000);
  at('noor', 'tv:4', 10);
  at('sami', 'tv:5', 4000);
  db.prepare('INSERT INTO friends_hidden (username, title_id) VALUES (?, ?)').run('sami', 'tv:5');
  assert.deepEqual(friends.watchedByFriends(db, ['sami', 'noor'], 100), ['tv:1', 'tv:3', 'tv:2']);
});

test('remove from history forgets every episode of that title, and only that one', () => {
  const db = new DatabaseSync(':memory:');
  model.migrate(db);
  model.saveProgress(db, 'Sami', { titleId: 'tv:1', season: 1, episode: 1, position: 600, duration: 1200 }, 100);
  model.saveProgress(db, 'Sami', { titleId: 'tv:1', season: 1, episode: 2, position: 60, duration: 1200 }, 200);
  model.saveProgress(db, 'Sami', { titleId: 'tv:2', season: 0, episode: 0, position: 60, duration: 6000 }, 300);
  model.saveProgress(db, 'noor', { titleId: 'tv:1', season: 1, episode: 1, position: 60, duration: 1200 }, 400);
  model.forgetProgress(db, 'sami', 'tv:1');
  assert.deepEqual(model.recentTitles(db, 'Sami').map((p) => p.titleId), ['tv:2']);
  assert.equal(model.recentTitles(db, 'noor').length, 1);
});

test("anime: IMDb's numbering checked by air date, and files naming another episode left out", () => {
  /* Bleach: Cinemeta has the first 366 in sixteen seasons and no Thousand-Year Blood War; TMDB has it as season 2. */
  const cinemeta = [
    { season: 2, episode: 5, released: '2005-03-29T00:00:00.000Z' },
    { season: 16, episode: 24, released: '2012-03-27T00:00:00.000Z' },
  ];
  const tmdb = [
    { season: 1, number: 366, airDate: '2012-03-27' },
    { season: 2, number: 5, airDate: '2022-11-08' },
  ];
  assert.equal(anime.imdbEpisode(cinemeta, tmdb, { season: 2, episode: 5 }), null, 'no IMDb search for TYBW');
  assert.deepEqual(anime.imdbEpisode(cinemeta, tmdb, { season: 1, episode: 366 }), { season: 16, episode: 24 }, 'translated by date');
  assert.deepEqual(anime.imdbEpisode([{ season: 1, episode: 3, released: null }, { season: 1, episode: 4, released: null }], [{ season: 1, number: 3, airDate: null }, { season: 1, number: 4, airDate: null }], { season: 1, episode: 3 }), { season: 1, episode: 3 }, 'no dates, same length');
  assert.deepEqual(anime.imdbEpisode(
    [{ season: 1, episode: 1, released: '2020-01-01' }, { season: 1, episode: 2, released: '2020-01-01' }],
    [{ season: 1, number: 1, airDate: '2020-01-01' }, { season: 1, number: 2, airDate: '2020-01-01' }], { season: 1, episode: 2 }), { season: 1, episode: 2 }, 'a double premiere');

  /* Bleach TYBW part 2, episode 5 = TMDB S2E18, TVDB S17E18, Kitsu 46903 ep 5, absolute 384. */
  const bleach = [{ kitsuId: 244, season: 1, tvdbSeason: null }, { kitsuId: 43078, season: 2, tvdbSeason: 17 }, { kitsuId: 46903, season: 2, tvdbSeason: 17 }];
  const eps = [...Array.from({ length: 366 }, (_, i) => ({ season: 1, number: i + 1 })), ...Array.from({ length: 40 }, (_, i) => ({ season: 2, number: i + 1 }))];
  const names = anime.episodeNames(bleach, eps, { season: 2, episode: 18 }, { kitsuId: 46903, episode: 5 }, null);
  const other = (f) => anime.namesOtherEpisode(f, names);
  assert.equal(other('Bleach - S17E18 - 2160p WEB H.264 -NanDesuKa (B-Global).mkv'), false);
  assert.equal(other('[ZigZag] BLEACH Thousand-Year Blood War S02E05 [1080p DSNP WEB-DL].mkv'), false, "the part's own season");
  assert.equal(other('[SubsPlease] Bleach - Sennen Kessen-hen - Ketsubetsu-tan - 05 (1080p) [ABCD1234].mkv'), false);
  assert.equal(other('[Judas] Bleach - 384.mkv'), false, 'absolute');
  assert.equal(other('Bleach.S02E05.Episode.25.1080p.DSNP.WEB-DL.AAC2.0.H.264-ZigZag.mkv'), true, 'classic Bleach episode 25');
  assert.equal(other('[Erai-raws] Bleach - 025 [1080p DSNP WEB-DL AVC AAC][MultiSub][8A750F2D].mkv'), true);
  assert.equal(other('Bleach.S02E19.1080p.mkv'), true, 'the next one');
  assert.equal(other('Bleach Thousand-Year Blood War Part 2 1080p'), false, 'no number: left in');
  assert.equal(other(''), false);

  /* Black Clover's new season 2, episode 5 (absolute 175): the old 170 carry TVDB's four seasons. */
  const clover = [{ kitsuId: 13209, season: 1, tvdbSeason: 1 }, { kitsuId: 50024, season: 2, tvdbSeason: 2 }];
  const ceps = [...Array.from({ length: 170 }, (_, i) => ({ season: 1, number: i + 1 })), ...Array.from({ length: 13 }, (_, i) => ({ season: 2, number: i + 1 }))];
  const cn = anime.episodeNames(clover, ceps, { season: 2, episode: 5 }, { kitsuId: 50024, episode: 5 }, { season: 2, episode: 5 });
  assert.equal(anime.namesOtherEpisode('[SubsPlease] Black Clover - 175 (1080p) [19BCC639].mkv', cn), false);
  assert.equal(anime.namesOtherEpisode('[Erai-raws] Black Clover 2nd Season - 05 [1080p CR WEB-DL AVC AAC][MultiSub][C8D18DEA].mkv', cn), false);
  assert.equal(anime.namesOtherEpisode('[ToonsHub] Black Clover S02E05 1080p CR WEB-DL DUAL AAC2.0 H.264.mkv', cn), false);
  assert.equal(anime.namesOtherEpisode('[Judas] Black Clover - S02E05 (056).mkv', cn), true, 'old episode 56');
  assert.equal(anime.namesOtherEpisode('Black Clover (2017) - S01E60 (Bluray-1080p AV1 Opus)-Pi13.mkv', cn), true);
  /* And old episode 60 still finds its TVDB-named files. */
  const c60 = anime.episodeNames(clover, ceps, { season: 1, episode: 60 }, { kitsuId: 13209, episode: 60 }, { season: 1, episode: 60 });
  assert.equal(anime.namesOtherEpisode('[Judas] Black Clover - S02E09 (060).mkv', c60), false);
  assert.equal(anime.namesOtherEpisode('Black Clover (2017) - S01E60 (Bluray-1080p AV1 Opus)-Pi13.mkv', c60), false);
  assert.equal(anime.namesOtherEpisode('Black Clover - S02E05 - The Highest vs The Lowest - 2160p HDR.mkv', c60), true);
});

test("scrubber pictures: made once for a debrid copy, kept on disk, and never for Usenet", async () => {
  const db = fresh();
  const dir = mkdtempSync(join(tmpdir(), 'kimono-trick-'));
  let asked = 0;
  const sheet = Buffer.from('a sheet').toString('base64');
  const deps = (answer) => ({ db, dir, input: (r) => `http://portal/${r.name}`, packager: async (path, body) => { asked++; assert.equal(path, '/trickplay'); assert.match(String(body.input), /^http:\/\/portal\//); return answer; } });
  const settle = () => new Promise((done) => setTimeout(done, 20));
  const film = { name: 'Film 1080p', filename: 'Film.1080p.mkv', bytes: 9e9, service: 'debrid' };
  const { releaseKey } = await import('../src/lib/watch/markers.ts');
  const rk = releaseKey(film);

  trickplay.trickLater(deps(null), { ...film, service: 'usenet' });
  await settle();
  assert.equal(asked, 0, 'a Usenet copy is never asked for');

  /* 130 frames: two sheets. A set that doesn't add up is refused. */
  trickplay.trickLater(deps({ interval: 10, width: 320, height: 180, cols: 10, rows: 10, count: 130, sheets: [sheet], ms: 1000 }), film);
  await settle();
  assert.equal(asked, 1);
  assert.equal(trickplay.trickplayOf(db, dir, rk), null);
  trickplay.trickLater(deps({ interval: 10, width: 320, height: 180, cols: 10, rows: 10, count: 130, sheets: [sheet, sheet], ms: 1000 }), film);
  await settle();
  assert.equal(asked, 1, 'a failure waits before it is tried again');

  const other = { ...film, filename: 'Film.2160p.mkv' }, ok = releaseKey(other);
  trickplay.trickLater(deps({ interval: 10, width: 320, height: 180, cols: 10, rows: 10, count: 130, sheets: [sheet, sheet], ms: 1000 }), other);
  trickplay.trickLater(deps(null), other);
  await settle();
  assert.equal(asked, 2, 'asked once while it is being made');
  const known = trickplay.trickplayOf(db, dir, ok);
  assert.deepEqual(known, { interval: 10, width: 320, height: 180, cols: 10, rows: 10, count: 130, sheets: 2 });
  assert.equal(readFileSync(join(dir, ok, '1.jpg'), 'utf8'), 'a sheet');
  assert.equal(existsSync(join(dir, `${ok}.new`)), false);
  trickplay.trickLater(deps(null), other);
  await settle();
  assert.equal(asked, 2, 'made once');
  assert.equal(trickplay.sheetPath(dir, ok, '1.jpg', known), join(dir, ok, '1.jpg'));
  assert.equal(trickplay.sheetPath(dir, ok, '2.jpg', known), null);
  assert.equal(trickplay.sheetPath(dir, ok, '../1.jpg', known), null);
  assert.equal(trickplay.sheetPath(dir, '../x', '0.jpg', known), null);
});

test('a remake of the same name is told apart by the year its release names', () => {
  const r = (title, filename) => releases.parseRelease({ url: 'https://x/1', title, filename });
  const berserk97 = { name: 'Berserk', from: 1997, to: 1997 };
  const other = (x, t = berserk97) => releases.namesOtherYear(x, t);
  assert.equal(other(r('Berserk.2016.S01E02.1080p.WEB.x264', 'Berserk.2016.S01E02.1080p.WEB.x264.mkv')), true);
  assert.equal(other(r('[SAD] Berserk (1997) | Kenpuu Denki Berserk [BD 1080p AVC]', '[SAD] Berserk (1997) - 02 [2F419E61].mkv')), false);
  assert.equal(other(r('Berserk (1997-10-07 to 1998-03-31) English 960x720', "Berserk ep02 'Band of the Hawk'.mp4")), false);
  /* A pack of both keeps, a name with no year keeps, resolutions and hashes aren't years. */
  assert.equal(other(r('[NoobSubs] Berserk 1997 2016-2017 Golden Age Arc', 'Berserk 02.mkv')), false);
  assert.equal(other(r('[Erai-raws] Kenpuu Denki Berserk - 01 ~ 25 [1920x1080]', 'Kenpuu Denki Berserk - 02 [20199E61].mkv')), false);
  assert.deepEqual(releases.namedYears('Berserk 1920x1080 2000kbps [A2019B3C] (2016)'), [2016]);
  /* The other way round, and a year in the title's own name. */
  assert.equal(other(r('[SAD] Berserk (1997)', 'Berserk (1997) - 02.mkv'), { name: 'Berserk', from: 2016, to: 2017 }), true);
  assert.equal(other(r('Blade.Runner.2049.2017.2160p', 'Blade.Runner.2049.2017.2160p.mkv'), { name: 'Blade Runner 2049', from: 2017, to: 2017 }), false);
  assert.equal(other(r('Dune.1984.1080p.BluRay', 'Dune.1984.1080p.BluRay.mkv'), { name: 'Dune', from: 2021, to: 2021 }), true);
  /* Releases kept from before carry no years. */
  assert.equal(other({}), false);
});
