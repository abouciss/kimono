import test from 'node:test';
import assert from 'node:assert/strict';
import { matchScore, parseLrc, plainTitle } from '../src/lib/music/model.ts';

const track = (title, artist, duration) => ({ key: 'dz:1', title, artists: [{ key: 'dz:2', name: artist }], album: null, duration, isrc: null, explicit: false, rank: 0 });
const song = (title, artists, seconds) => ({ id: title, title, artists, seconds, kind: 'song' });
const video = (title, artists, seconds) => ({ id: title, title, artists, seconds, kind: 'video' });
const best = (t, cands) => cands.map((c) => ({ c, s: matchScore(t, c) })).filter((x) => x.s > 0).sort((a, b) => b.s - a.s)[0]?.c.id ?? null;

/* Real YouTube Music results for "Mariya Takeuchi Plastic Love" (Nov 2026): the original is only a music video, with an intro. */
test('a song only on YouTube as its music video finds that, not a cover', () => {
  const t = track('Plastic Love', 'Mariya Takeuchi', 294);
  assert.equal(best(t, [
    song('Plastic love 竹内 まりや (Acoustic Version)', ['FUKUSHU BAND'], 326),
    song('Plastic Love', [], 233),
    song('プラスティック・ラブ (Cover) - Plastic Love (Cover)', ['Yumi Matsuzawa'], 279),
    video('Mariya Takeuchi - PLASTIC LOVE covered by SC93 WITH FRIENDS FEATURING OTJJ', ['SC93 PROJECT'], 285),
    video('プラスティック・ラブ - Plastic Love', ['Mariya Takeuchi'], 309),
    video('Mariya Takeuchi - Plastic Love  竹内 まりや - プラスティックラブ 1984', ['SOULCITYWALK'], 477),
    video('mariya takeuchi - plastic love (432hz + slowed + reverb)', ['reefa'], 358),
    video('プラスティック・ラブ (Live) - Plastic Love (Live)', ['Mariya Takeuchi'], 346),
  ]), 'プラスティック・ラブ - Plastic Love');
});

test('the radio edit is told from the album version by its length', () => {
  const t = track('Get Lucky (Radio Edit - feat. Pharrell Williams and Nile Rodgers)', 'Daft Punk', 248);
  assert.equal(best(t, [
    song('Get Lucky (feat. Pharrell Williams and Nile Rodgers)', ['Daft Punk', 'Pharrell Williams', 'Nile Rodgers'], 369),
    song('Get Lucky (Radio Edit - feat. Pharrell Williams and Nile Rodgers)', ['Daft Punk', 'Pharrell Williams', 'Nile Rodgers'], 248),
  ]), 'Get Lucky (Radio Edit - feat. Pharrell Williams and Nile Rodgers)');
});

test('words in the song’s own name are not taken for another version', () => {
  assert.ok(matchScore(track('Live Forever (Remastered)', 'Oasis', 276), song('Live Forever', ['Oasis'], 277)) > 0);
  assert.ok(matchScore(track('All About That Bass', 'Meghan Trainor', 189), song('All About That Bass', ['Meghan Trainor'], 188)) > 0);
  assert.equal(matchScore(track('Wonderwall', 'Oasis', 258), song('Wonderwall (Live)', ['Oasis'], 260)), 0);
  assert.equal(matchScore(track('Wonderwall', 'Oasis', 258), song('Wonderwall', ['Some Covers Band'], 258)), 0);
});

test('a title only has to contain the song’s name, in any script beside it', () => {
  assert.equal(plainTitle('Get Lucky (feat. Pharrell)'), 'get lucky');
  assert.ok(matchScore(track('Shinunoga E-Wa', 'Fujii Kaze', 185), song('Shinunoga E-Wa', ['Fujii Kaze'], 186)) > 0);
  assert.equal(matchScore(track('Love', 'Kendrick Lamar', 213), song('Lovely', ['Kendrick Lamar'], 213)), 0);
});

/* One artist on Deezer, two on YouTube (or the other way round): one shared artist is enough, a different song or artist never. */
const by = (title, artists, duration) => ({ ...track(title, artists[0], duration), artists: artists.map((name, i) => ({ key: `dz:${i}`, name })) });
test('a song with one artist on one side and two on the other still matches', () => {
  /* one vs two, either order, either side */
  assert.ok(matchScore(track('Stay', 'The Kid LAROI', 142), song('STAY', ['Justin Bieber', 'The Kid LAROI'], 142)) > 0);
  assert.ok(matchScore(by('Stay', ['The Kid LAROI', 'Justin Bieber'], 142), song('STAY', ['Justin Bieber'], 142)) > 0);
  /* "&", ",", " x ", "and" joining two artists in one credit, on Deezer's side */
  assert.ok(matchScore(track('Stay', 'Justin Bieber & The Kid LAROI', 142), song('STAY', ['The Kid LAROI'], 142)) > 0);
  assert.ok(matchScore(track('Peaches', 'Bebe, Masked Wolf', 180), song('Peaches', ['Masked Wolf'], 180)) > 0);
  assert.ok(matchScore(track('Peaches', 'Bebe x Masked Wolf', 180), song('Peaches', ['Masked Wolf'], 180)) > 0);
  assert.ok(matchScore(track('Dog Days', 'Florence and the Machine', 250), song('Dog Days', ['Florence + The Machine'], 250)) > 0);
  /* ... and on YouTube's */
  assert.ok(matchScore(track('Peaches', 'Masked Wolf', 180), song('Peaches', ['Bebe x Masked Wolf'], 180)) > 0);
  assert.ok(matchScore(track('Peaches', 'Masked Wolf', 180), song('Peaches', ['Bebe and Masked Wolf'], 180)) > 0);
  /* a channel's name for the artist */
  assert.ok(matchScore(track('Peaches', 'Masked Wolf', 180), video('Peaches (Official Video)', ['MaskedWolfVEVO'], 185)) > 0);
  assert.ok(matchScore(track('Peaches', 'Masked Wolf', 180), song('Peaches', ['Masked Wolf - Topic'], 180)) > 0);
});

test('feat. and ft. in either title don’t sink a match', () => {
  assert.equal(plainTitle('Song (featuring Bob)'), 'song');
  assert.ok(matchScore(track('Stay feat. Justin Bieber', 'The Kid LAROI', 142), song('STAY (feat. Justin Bieber)', ['The Kid LAROI'], 142)) > 0);
  assert.ok(matchScore(track('Stay ft. Justin Bieber', 'The Kid LAROI', 142), song('STAY', ['The Kid LAROI', 'Justin Bieber'], 142)) > 0);
  assert.ok(matchScore(track('Stay', 'The Kid LAROI', 142), song('Stay ft. Justin Bieber', ['The Kid LAROI'], 142)) > 0);
  assert.ok(matchScore(track('Stay (feat. Justin Bieber)', 'The Kid LAROI', 142), song('Stay (featuring Justin Bieber)', ['The Kid LAROI'], 142)) > 0);
  /* a guest whose name is a version word is not that version... */
  assert.ok(matchScore(track('Song', 'Alice Cooper', 200), song('Song feat. Live Wire', ['Alice Cooper'], 200)) > 0);
  /* ...but a live take with a guest still is one */
  assert.equal(matchScore(track('Song', 'Alice Cooper', 200), song('Song ft. Bob (Live)', ['Alice Cooper', 'Bob'], 200)), 0);
});

test('another song by the same artists, or the same song by others, still doesn’t match', () => {
  assert.equal(matchScore(track('Stay', 'The Kid LAROI', 142), song('Without You', ['The Kid LAROI', 'Justin Bieber'], 142)), 0);
  assert.equal(matchScore(track('Stay', 'The Kid LAROI & Justin Bieber', 142), song('Stay', ['Rihanna', 'Mikky Ekko'], 142)), 0);
  assert.equal(matchScore(track('Stay', 'The Kid LAROI', 142), song('STAY', ['Aldric Calder'], 142)), 0);
  /* a part of a name isn't the artist: "Kid" isn't The Kid LAROI */
  assert.equal(matchScore(track('Stay', 'The Kid LAROI', 142), song('Stay', ['Kid Cudi & Someone'], 142)), 0);
  assert.equal(matchScore(track('Stay', 'Bebe x Masked Wolf', 142), song('Stay', ['Bebe Rexha'], 142)), 0);
});

test('LRC lines become seconds, with repeated stamps', () => {
  assert.deepEqual(parseLrc('[00:12.50]Hello\n[01:02.00][02:00.00]Chorus\nno stamp\n[00:00.00]'), [
    { at: 0, line: '' }, { at: 12.5, line: 'Hello' }, { at: 62, line: 'Chorus' }, { at: 120, line: 'Chorus' },
  ]);
});

import * as P from '../src/lib/music/party.ts';

const tune = (n, duration = 200) => ({ key: `dz:${n}`, title: `Song ${n}`, artists: [{ key: 'dz:9', name: 'A' }], album: null, duration, isrc: null, explicit: false, rank: 0 });
const joined = (p, client, user, now, key = null, state = 'loading') => P.report(p, { client, username: user }, state, key, now);

test('a new song waits for everyone to load it, then starts for all a moment ahead', () => {
  let p = P.newParty('party0001', 'ana', [tune(1), tune(2)], 0, 0, ['ben'], 0);
  p = joined(joined(p, 'c-ana-1', 'ana', 0), 'c-ben-1', 'ben', 0);
  p = P.startSong(p, 0, 100);
  assert.equal(p.playing, false);
  assert.deepEqual(p.waiting.for.sort(), ['c-ana-1', 'c-ben-1']);
  p = joined(p, 'c-ana-1', 'ana', 200, 'dz:1', 'ready');
  let t = P.tick(p, 250);
  assert.equal(t.party.playing, false);
  p = joined(t.party, 'c-ben-1', 'ben', 300, 'dz:1', 'ready');
  t = P.tick(p, 350);
  assert.equal(t.party.playing, true);
  assert.equal(t.party.at, 350 + P.party.leadIn);
});

test('nobody is waited for forever, and a song that ends gives way to the next', () => {
  let p = P.newParty('party0002', 'ana', [tune(1, 10), tune(2)], 0, 0, [], 0);
  p = joined(p, 'c-ana-1', 'ana', 0);
  p = P.startSong(p, 0, 0);
  const late = P.tick(joined(p, 'c-ana-1', 'ana', P.party.waitAtMost - 1000), P.party.waitAtMost + 1);
  assert.equal(late.party.playing, true);
  const ended = P.tick(late.party, late.party.at + 10_000);
  assert.equal(ended.party.index, 1);
  assert.equal(ended.party.playing, false);
  assert.equal(ended.wantMore, true);
});

test('a skip against an older state is refused; play and pause always land', () => {
  let p = P.newParty('party0003', 'ana', [tune(1), tune(2), tune(3)], 0, 0, [], 0);
  p = { ...p, playing: true, at: 0 };
  const seq = p.seq;
  const moved = P.command(p, { type: 'next' }, seq, 1000);
  assert.equal(moved.ok, true);
  const stale = P.command(moved.party, { type: 'next' }, seq, 1100);
  assert.equal(stale.ok, false);
  assert.equal(stale.reason, 'stale');
  assert.equal(P.command(moved.party, { type: 'pause' }, seq, 1200).ok, true);
});

test('someone joining or queueing a song in between doesn\'t turn a skip down', () => {
  let p = joined(P.newParty('party0005', 'ana', [tune(1), tune(2), tune(3)], 0, 0, [], 0), 'c-ana-1', 'ana', 0);
  p = P.startSong(p, 0, 0);
  const seq = p.seq;
  p = P.addSongs(p, [tune(4)], 'end', 500);
  assert.ok(p.seq > seq);
  const next = P.command(p, { type: 'next' }, seq, 1000);
  assert.equal(next.ok, true);
  /* A song picked by its place still needs the queue as it is. */
  assert.equal(P.command(p, { type: 'jump', index: 2 }, seq, 1000).reason, 'stale');
});

test('a song lasts as long as its audio, and the party goes on when that ends', () => {
  let p = { ...P.newParty('party0006', 'ana', [tune(1, 200), tune(2)], 0, 0, [], 0), playing: true, at: 0 };
  p = P.heardLength(p, 'dz:1', 190);
  assert.equal(P.songLength(p), 190);
  /* The first word stands; another song's, or one read at double, is passed over. */
  assert.equal(P.songLength(P.heardLength(p, 'dz:1', 150)), 190);
  assert.equal(P.songLength(P.heardLength({ ...p, length: null }, 'dz:1', 400)), 200);
  assert.equal(P.songLength(P.heardLength({ ...p, length: null }, 'dz:2', 190)), 200);
  assert.equal(P.tick(p, 189_000).changed, false);
  assert.equal(P.tick(p, 190_000).party.index, 1);
  /* The queue run out at the audio's end picks up with what's added. */
  const out = P.tick({ ...p, tracks: [tune(1, 200)] }, 190_000).party;
  assert.equal(out.playing, false);
  assert.equal(P.addSongs(out, [tune(3)], 'end', 191_000).index, 1);
});

test('a phone asleep, still on the line, doesn\'t hold everyone up; one that\'s loading does', () => {
  let p = joined(joined(P.newParty('party0009', 'ana', [tune(1), tune(2)], 0, 0, [], 0), 'c-ana-1', 'ana', 0, 'dz:1', 'ready'), 'c-ben-1', 'ben', 0, 'dz:1', 'ready');
  p = joined(P.startSong(p, 1, 1000), 'c-ana-1', 'ana', 1500, 'dz:2', 'ready');
  p = P.seen(p, ['c-ben-1'], 4000);
  assert.equal(P.tick(p, 3000).party.playing, false);
  assert.equal(P.tick(p, 4000).party.playing, true);
  const loading = joined(p, 'c-ben-1', 'ben', 1600, 'dz:2');
  assert.equal(P.tick(loading, 4000).party.playing, false);
  /* Not for long, once someone has it; with nobody ready it's worth the wait. */
  assert.equal(P.tick(loading, 5000).party.playing, true);
  const nobody = joined({ ...loading, members: loading.members.map((m) => ({ ...m, state: 'loading' })) }, 'c-ana-1', 'ana', 1600, 'dz:2');
  assert.equal(P.tick(nobody, 9000).party.playing, false);
  assert.equal(P.tick(nobody, 13_000).party.playing, true);
});

test('ready isn\'t undone by a "loading" that lands after it, and a pause while waiting holds', () => {
  let p = joined(P.newParty('party0007', 'ana', [tune(1)], 0, 0, [], 0), 'c-ana-1', 'ana', 0);
  p = P.startSong(p, 0, 0);
  const paused = P.command(p, { type: 'pause' }, p.seq, 100).party;
  assert.equal(paused.waiting, null);
  assert.equal(P.tick(paused, 60_000).party.playing, false);
  p = joined(joined(p, 'c-ana-1', 'ana', 200, 'dz:1', 'ready'), 'c-ana-1', 'ana', 210, 'dz:1', 'loading');
  assert.equal(P.tick(p, 220).party.playing, true);
});

test('anyone in the party can ask their own friends; someone who isn\'t in it, only the host\'s', () => {
  const p = joined(P.newParty('party0008', 'ana', [tune(1)], 0, 0, ['ben'], 0), 'c-ben-1', 'ben', 0);
  assert.deepEqual(P.mayAsk(p, 'ben', ['Dee', 'cy', 'zed'], ['ben', 'cy'], ['dee']), ['dee', 'cy']);
  assert.deepEqual(P.mayAsk(p, 'cy', ['dee'], ['ben', 'cy'], ['dee']), []);
});

test('only the host, those asked and (while open) the host\'s friends may join', () => {
  const p = P.newParty('party0004', 'ana', [tune(1)], 0, 0, ['ben'], 0);
  assert.ok(P.mayJoin(p, 'ana', []));
  assert.ok(P.mayJoin(p, 'ben', []));
  assert.ok(P.mayJoin(p, 'cy', ['cy']));
  assert.ok(!P.mayJoin({ ...p, open: false }, 'cy', ['cy']));
  assert.ok(!P.mayJoin(p, 'dee', ['cy']));
});

test('the proper copy of a song is taken over a dub, a pressed one or a thin one; a thin one is told apart', async () => {
  const { bestOf, poorCopy } = await import('../src/lib/music/quality.ts');
  const proper = { bitrate: 129_000, is_original: true };
  assert.equal(bestOf([{ bitrate: 49_000 }, { bitrate: 131_000, is_drc: true, is_original: true }, { bitrate: 140_000, is_original: false }, proper]), proper);
  assert.ok(poorCopy(1_225_000, 200));
  assert.ok(!poorCopy(3_240_000, 200));
  assert.ok(!poorCopy(1_225_000, 0));
});

test('keeping time with a party is loose: a couple of seconds out is left alone, and the speed is never touched', async () => {
  const { step } = await import('../src/lib/music/keep-time.ts');
  const at = (seconds, more = {}) => step({ want: 100, at: seconds, length: 200, ended: false, busy: false, paused: false, moved: false, sinceJump: Infinity, lead: 0, ...more });
  assert.deepEqual(at(97.5), { rest: false, seek: null });
  assert.deepEqual(at(102.5), { rest: false, seek: null });
  assert.equal(at(96).seek, 100);
  assert.equal(at(98, { moved: true }).seek, 100);
  assert.equal(at(96, { sinceJump: 1000 }).seek, null);
  assert.equal(at(96, { busy: true }).seek, null);
});
