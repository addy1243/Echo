import test from 'node:test';
import assert from 'node:assert/strict';
import { database, accept, publish } from './functions/relay.mjs';
import { checkProject } from './functions/project.mjs';
import { github } from './functions/protocol.mjs';

const project = 'demo-echo-diag';
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:18080');
const db = database(project);
const sample = '1|android|0.2.13|35|PLAYBACK|2004|403|PlaybackException,IOException|EchoPlaybackService:322|PLAY,OFFLINE,ERROR';
const req = (text = sample) => ({method:'POST', originalUrl:'/v1/errors', rawBody:Buffer.from(text),
  headers:{'content-type':'text/plain; charset=utf-8','content-length':String(Buffer.byteLength(text))}});
const start = 100000000;
const hour = 3600000;

test('refuses account project and unsafe emulator destinations', () => {
  assert.throws(() => checkProject('echo-85da4', undefined));
  assert.throws(() => checkProject(project, undefined));
  assert.throws(() => checkProject(project, 'example.org:8080'));
  assert.throws(() => checkProject('echo-diag-live', '127.0.0.1:18080'));
});

test('invalid requests never reach Firestore', async () => {
  for (const r of [req('private'), req(sample+'\n'), req(sample+'|'), req(sample.replace('PLAY,','PERSONAL,')),
    req(sample.replace('EchoPlaybackService','Private')), {...req(), originalUrl:'/v1/errors?name=x'},
    {...req(), method:'GET'}, req('x'.repeat(1025)), req(sample.replace('2004','200000'))]) {
    assert.ok([400,404,413].includes(await accept(null,r,start)));
  }
  for (const h of [{'content-type':'application/json'},{'content-encoding':'gzip'},{'content-length':'1'},
    {authorization:'unused'},{cookie:'unused'}]) {
    const r = req(); Object.assign(r.headers, h);
    assert.ok([400,415].includes(await accept(null,r,start)));
  }
});

test('emulated Firestore: durable throttles, grouped contexts and concurrent publication', async () => {
  const posts = [];
  const send = async row => { posts.push(row); return row.issue ?? 42; };
  for (const status of [401,403,429,502,503,504,504]) {
    assert.equal(await accept(db, req(sample.replace('403',String(status))), start), 202);
  }
  const restart = database(project);
  await Promise.all([publish(db,send,start),publish(restart,send,start)]);
  assert.equal(posts.length,1);
  assert.equal(posts[0].hits,7);
  assert.deepEqual(posts[0].example.match(/HTTP: \d+/g), ['HTTP: 504','HTTP: 503','HTTP: 502','HTTP: 429','HTTP: 403']);
  assert.equal(await accept(db,req(sample.replace('android','windows')),start),202);
  await publish(db,send,start+hour);
  assert.equal(posts.length,1);
  await publish(db,async () => undefined,start+6*hour);
  for (let n=8;n<60;n++) assert.equal(await accept(db,req(),start),202);
  assert.equal(await accept(restart,req(),start+59999),429);
  assert.equal(await accept(restart,req(),start+60000),202);
  await publish(db,send,start+24*hour);
  assert.equal(posts[1].issue,42);
  assert.equal(posts[1].hits,60);
  await publish(db,send,start+48*hour);
  assert.equal(posts.length,2);
  const limits = db.doc('diagnosticControl/v1');
  await limits.update({accepted:5000});
  assert.equal(await accept(restart,req(),start+120000),429);
  assert.equal(await accept(restart,req(),start+24*hour),202);
  assert.equal((await db.collection('diagnosticReports').get()).size,2);
  await publish(db,send,start+49*hour);
  assert.equal(posts.at(-1).hits,61);
});

test('reports arriving during GitHub creation survive, then update only the reserved issue', async t => {
  const time = start+72*hour;
  const calls = [];
  const create = req(sample.replace('PLAYBACK','SYNC'));
  t.mock.method(globalThis,'fetch',async (url, init) => {
    calls.push([url,init.method,JSON.parse(init.body)]);
    if (init.method === 'POST') await accept(db,create,time+1);
    return Response.json({number:123},{status:init.method==='POST'?201:200});
  });
  assert.equal(await accept(db,create,time),202);
  const send = row => github('local-test-only',row);
  await publish(db,send,time);
  await publish(db,send,time+24*hour);
  assert.equal(calls[0][1],'POST');
  assert.match(calls[0][2].body,/reports: 1/);
  assert.equal(calls[1][0],'https://api.github.com/repos/addy1243/Echo/issues/123');
  assert.equal(calls[1][1],'PATCH');
  assert.match(calls[1][2].body,/reports: 2/);
});
