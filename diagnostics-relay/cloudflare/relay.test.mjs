import test from 'node:test';
import assert from 'node:assert/strict';
import { DatabaseSync } from 'node:sqlite';
import worker, { Reports } from './worker.mjs';

const sample = '1|android|0.2.13|35|PLAYBACK|2004|403|PlaybackException,IOException|EchoPlaybackService:322,Main:10|PLAY,OFFLINE,ERROR';
const url = 'https://example.test/v1/errors';
function submit(body = sample, env = {}, headers = {}, address = url) {
  return worker.fetch(new Request(address, { method: 'POST', body, headers: {
    'Content-Type': 'text/plain; charset=UTF-8', 'Content-Length': String(Buffer.byteLength(body)), ...headers
  } }), env);
}

test('rejects invalid reports before storage', async () => {
  for (const body of [sample+'\n', sample+'|', sample+'é', sample.replace('Main','Private'),
    sample.replace('Main','Main.kt'), sample.replace('403','600'), sample.replace('2004','100000'),
    sample.replace('IOException','Message'), sample.replace('PLAY,','USER,'), sample.replace('PLAY,','PLAY,'.repeat(16)),
    sample.replace('Main:10','Main:10,'.repeat(4)+'Main:10'), sample.replace('android','other'),
    sample.replace('PLAYBACK','OTHER'), sample.replace('35','3.5'), sample.replace('0.2.13','v1'),
    sample.replace('1|','2|'), sample.replace('Main:10','Main:10:1')]) {
    assert.equal((await submit(body)).status, 400, body);
  }
  assert.equal((await submit('a'.repeat(1025))).status, 413);
  assert.equal((await submit(sample, {}, {'Content-Length':'10'})).status, 400);
  assert.equal((await submit(sample, {}, {'Content-Encoding':'gzip'})).status, 400);
  assert.equal((await submit(sample, {}, {'Content-Type':'application/json'})).status, 415);
  for (const address of [url+'?', url+'?a', url+'/', url.replace('https','http')])
    assert.equal((await submit(sample, {}, {}, address)).status, 404);
});
test('rejects browser and credential headers before storage', async () => {
  for (const header of ['Cookie', 'Authorization', 'Origin'])
    assert.equal((await submit(sample, {}, {[header]: 'unexpected'})).status, 400);
});

function fixture(t, token = 'test') {
  const db = new DatabaseSync(':memory:');
  t.after(() => db.close());
  const exec = (query, ...args) => db.prepare(query).all(...args);
  const storage = { sql: { exec }, transactionSync(fn) {
    db.exec('BEGIN');
    try { const value = fn(); db.exec('COMMIT'); return value; }
    catch (e) { db.exec('ROLLBACK'); throw e; }
  } };
  let now = 100000000;
  t.mock.method(Date, 'now', () => now);
  const calls = [];
  const send = t.mock.method(globalThis, 'fetch', async (url, init) => {
    calls.push({url, ...init, payload: JSON.parse(init.body)});
    return Response.json({ number: 42 }, { status: init.method === 'POST' ? 201 : 200 });
  });
  let object;
  const env = { REPORTS: { getByName(name) {
    assert.equal(name, 'echo-v1');
    return { fetch: (address, opts) => object.fetch(new Request(address, opts)) };
  } } };
  const restart = () => { object = new Reports({storage}, {ECHO_ISSUES_TOKEN:token}); };
  restart();
  return { calls, send, restart, advance: ms => now += ms, rows: () => exec('SELECT * FROM reports'),
    seedDaily: n => exec('UPDATE limits SET day=?, accepted=?', Math.floor(now / 86400000), n),
    post: async body => (await submit(body, env)).status, tick: () => worker.scheduled({}, env) };
}

test('Android hardware is closed, optional for legacy clients and never a grouping key', async t => {
  const f = fixture(t);
  const v2 = '2' + sample.slice(1) + '|GOOGLE|PIXEL_8|4_TO_8_GIB|EXEMPT';
  for (const invalid of [v2.replace('android','windows'), v2.replace('GOOGLE','OTHER'),
    v2.replace('PIXEL_8','MY_DEVICE'), v2.replace('GOOGLE','constructor'),
    v2.replace('4_TO_8_GIB','834234234'), v2.replace('EXEMPT','user'), v2 + '|',
    '1' + v2.slice(1), '2' + sample.slice(1)]) assert.equal(await f.post(invalid), 400);
  assert.equal(await f.post(v2), 202);
  assert.equal(await f.post(sample), 202);
  assert.equal(await f.post('2' + sample.slice(1) + '|OTHER|OTHER|UNKNOWN|UNKNOWN'), 202);
  await f.tick();
  assert.equal(f.rows().length, 1);
  assert.match(f.calls[0].payload.body, /reports: 3.*Device: GOOGLE PIXEL_8  RAM: 4_TO_8_GIB  Battery optimization: EXEMPT/s);
});

test('synthetic Stage build refresh is labelled, grouped and still rate limited', async t => {
  const f = fixture(t);
  const legacy = '1|android|0.0.0|0|UI|-90001|0|ArithmeticException|-|START,ERROR';
  const stage = '2|android|0.0.0|35|UI|-90003|0|ArithmeticException|-|START,SCREEN_OFF,ERROR|OTHER|OTHER|UNDER_4_GIB|NOT_EXEMPT';
  assert.equal(await f.post(legacy), 202);
  assert.equal(await f.post(legacy.replace('-90001', '-90002')), 202);
  await f.tick();
  f.restart();
  assert.equal(await f.post(stage), 202);
  f.advance(86400000 - 1);
  await f.tick();
  assert.equal(f.calls.length, 1);
  f.advance(1);
  await f.tick();
  assert.equal(f.calls.length, 2);
  assert.equal(f.calls[1].method, 'PATCH');
  assert.equal(f.calls[1].url, 'https://api.github.com/repos/addy1243/Echo/issues/42');
  assert.match(f.calls[1].payload.body, /reports: 3.*Stage build - synthetic test only.*-90003.*NOT_EXEMPT.*-90002.*-90001/s);
  assert.equal(f.rows().length, 1);
});

test('missing storage or publisher secret fails closed', async t => {
  const f = fixture(t, '');
  assert.equal((await submit()).status, 503);
  assert.equal(await f.post(), 503);
  await assert.rejects(f.tick(), /publish failed/);
  assert.equal(f.rows().length, 0);
  assert.equal(f.calls.length, 0);
});

test('UTC quota persists and resets independently of minute quota', async t => {
  const f = fixture(t);
  f.seedDaily(9999);
  assert.equal(await f.post(), 202);
  f.restart();
  f.advance(60000);
  assert.equal(await f.post(), 429);
  f.advance(86400000);
  assert.equal(await f.post(), 202);
});

test('globally limits accepted reports across groups and restarts', async t => {
  const f = fixture(t);
  for (let n = 0; n < 60; n++) assert.equal(await f.post(), 202);
  f.restart();
  assert.equal(await f.post(sample.replace('android','windows')), 429);
  assert.equal(f.rows()[0].hits, 60);
  f.advance(60000);
  assert.equal(await f.post(), 202);
  assert.equal(f.calls.length, 0);
});

const hour = 3600000;
test('publishes snapshots; persists global write, create and per-group limits', async t => {
  const f = fixture(t);
  await f.post();
  await f.post(sample.replace('2004','-42').replace('403','503'));
  await f.post(sample.replace('android','windows'));
  await Promise.all([f.tick(), f.tick()]);
  assert.equal(f.calls.length, 1);
  const first = f.calls[0];
  assert.equal(first.url, 'https://api.github.com/repos/addy1243/Echo/issues');
  assert.equal(first.redirect, 'error');
  assert.equal(first.payload.title, '[Diagnostics] android PLAYBACK PlaybackException');
  assert.match(first.payload.body, /reports: 2.*Code: -42  HTTP: 503.*EchoPlaybackService:322.*PLAY,OFFLINE,ERROR/s);
  await f.post();
  f.restart();
  f.advance(6*hour-1);
  await f.tick();
  assert.equal(f.calls.length, 1);
  f.advance(1);
  await f.tick();
  assert.equal(f.calls.length, 2);
  f.advance(18*hour-1);
  await f.tick();
  assert.equal(f.calls.length, 2);
  await f.post(sample.replace('PLAYBACK','SYNC'));
  await f.tick();
  assert.equal(f.calls.length, 3);
  f.restart();
  f.advance(899999);
  await f.tick();
  assert.equal(f.calls.length, 3);
  f.advance(1);
  await f.tick();
  assert.equal(f.calls[3].method, 'PATCH');
  assert.equal(f.calls[3].url, first.url+'/42');
  assert.match(f.calls[3].payload.body, /reports: 3/);
  f.advance(24*hour);
  await f.tick();
  assert.equal(f.calls.length, 4);
});

test('keeps up to five distinct failure contexts in a grouped issue', async t => {
  const f = fixture(t);
  for (const status of [401, 403, 429, 502, 503, 504, 504]) await f.post(sample.replace('403', String(status)));
  await f.tick();
  const body = f.calls[0].payload.body;
  assert.match(body, /reports: 7/);
  assert.deepEqual(body.match(/HTTP: \d+/g), ['HTTP: 504','HTTP: 503','HTTP: 502','HTTP: 429','HTTP: 403']);
});

test('expired examples disappear without losing issue mapping or counts', async t => {
  const f = fixture(t);
  await f.post();
  await f.tick();
  f.advance(31*24*hour);
  await f.tick();
  assert.equal(f.rows()[0].example, '');
  await f.post(sample.replace('403', '503'));
  await f.tick();
  assert.equal(f.calls[1].method, 'PATCH');
  assert.match(f.calls[1].payload.body, /reports: 2.*HTTP: 503/s);
  assert.doesNotMatch(f.calls[1].payload.body, /HTTP: 403/);
});

test('persists safe outcomes without replaying uncertain creates', async t => {
  const f = fixture(t);
  for (const [area, respond, expected] of [
    ['UI', () => new Response('private', {status:422}), 'http_422'],
    ['SYNC', () => { throw new Error('private'); }, 'transport'],
    ['UPDATE', () => { throw new DOMException('private','TimeoutError'); }, 'timeout'],
    ['CRASH', () => new Response('private', {status:201}), 'invalid_response']
  ]) {
    f.send.mock.mockImplementationOnce(async () => respond());
    await f.post(sample.replace('PLAYBACK', area));
    await assert.rejects(f.tick(), /publish failed/);
    f.restart();
    const row = f.rows().find(r => r.signature.includes(` ${area} `));
    assert.equal(row.outcome, expected);
    assert.equal(row.issue, -1);
    assert.doesNotMatch(JSON.stringify(row), /private/);
    f.advance(24*hour);
  }
  await f.tick();
  assert.equal(f.send.mock.callCount(), 4);
});

test('confirmed GitHub rejection retries after cooldown without losing the group', async t => {
  const f = fixture(t);
  f.send.mock.mockImplementationOnce(async () => new Response(null, {status:401}));
  await f.post();
  await assert.rejects(f.tick(), /publish failed/);
  f.restart();
  assert.equal(f.rows()[0].outcome, 'http_401');
  f.advance(6*hour-1);
  await f.tick();
  assert.equal(f.send.mock.callCount(), 1);
  f.advance(1);
  await f.tick();
  assert.equal(f.rows()[0].issue, 42);
  assert.equal(f.rows()[0].outcome, 'published');
});

test('ambiguous or malformed creates are never replayed', async t => {
  const f = fixture(t);
  f.send.mock.mockImplementationOnce(async () => { throw Error(); });
  await f.post();
  await assert.rejects(f.tick(), /publish failed/);
  f.advance(24*hour);
  f.restart();
  await f.post();
  await f.tick();
  assert.equal(f.send.mock.callCount(), 1);
  f.send.mock.mockImplementationOnce(async () => Response.json({number:'42'}, {status:201}));
  await f.post(sample.replace('PLAYBACK','CRASH'));
  await assert.rejects(f.tick(), /publish failed/);
  assert.deepEqual(f.rows().map(row => row.issue), [-1,-1]);
});
