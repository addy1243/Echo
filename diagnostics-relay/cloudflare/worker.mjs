import { parse, contexts, githubResult } from '../firebase/functions/protocol.mjs';

const reply = status => new Response(null, { status });
const store = env => env.REPORTS.getByName('echo-v1');
const internal = 'https://relay.internal/';

export default {
  async fetch(request, env) {
    const { headers, url } = request;
    const target = new URL(url);
    if (request.method !== 'POST' || target.protocol !== 'https:' || url !== target.origin + '/v1/errors')
      return reply(404);
    if (headers.has('Authorization') || headers.has('Cookie') || headers.has('Origin')) return reply(400);
    if (headers.has('Transfer-Encoding') || headers.has('Content-Encoding')) return reply(400);
    if (!/^text\/plain(?:; *charset=(?:utf-8|us-ascii))?$/i.test(headers.get('Content-Type'))) return reply(415);
    const size = headers.get('Content-Length');
    if (!/^\d{1,10}$/.test(size) || !request.body) return reply(400);
    if (+size > 1024) return reply(413);
    let text = '';
    try {
      for await (const chunk of request.body) {
        if (text.length + chunk.length > +size || chunk.some(byte => byte > 127)) return reply(400);
        text += String.fromCharCode(...chunk);
      }
    } catch { return reply(400); }
    const report = text.length === +size && parse(text);
    if (!report) return reply(400);
    try {
      return await store(env).fetch(internal, { method: 'POST', body: JSON.stringify(report) });
    } catch { return reply(503); }
  },
  async scheduled(_event, env) {
    try {
      if ((await store(env).fetch(internal)).ok) return;
    } catch { /* Never expose upstream details to scheduler logs. */ }
    throw new Error('Diagnostics publish failed');
  }
};

// Only the binding can reach this object. No client headers or raw body cross it.
export class Reports {
  constructor(ctx, env) {
    this.storage = ctx.storage;
    this.token = env.ECHO_ISSUES_TOKEN;
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS reports (
      signature TEXT PRIMARY KEY, example TEXT, hits INTEGER DEFAULT 1,
      published INTEGER DEFAULT 0, issue INTEGER, due INTEGER DEFAULT 0)`);
    const columns = [...this.sql.exec('PRAGMA table_info(reports)')].map(column => column.name);
    if (!columns.includes('expires')) {
      this.sql.exec('ALTER TABLE reports ADD COLUMN expires INTEGER DEFAULT 0');
    }
    if (!columns.includes('outcome')) this.sql.exec('ALTER TABLE reports ADD COLUMN outcome TEXT');
    this.sql.exec(`CREATE TABLE IF NOT EXISTS limits (
      id INTEGER PRIMARY KEY, recent TEXT, day INTEGER, accepted INTEGER,
      send_after INTEGER, create_after INTEGER)`);
    this.sql.exec(`INSERT OR IGNORE INTO limits VALUES (1, '[]', 0, 0, 0, 0)`);
  }

  async fetch(request) {
    if (!this.token) return reply(503);
    if (request.method === 'POST') {
      const report = await request.json();
      return reply(this.storage.transactionSync(() => this.record(report, Date.now())));
    }
    return reply(await this.flush() ? 204 : 503);
  }

  record({signature, example}, now) {
    const [limits] = this.sql.exec('SELECT recent, day, accepted FROM limits');
    const recent = JSON.parse(limits.recent).filter(time => time > now - 60000);
    const day = Math.floor(now / 86400000);
    const accepted = day === limits.day ? limits.accepted : 0;
    if (recent.length >= 60 || accepted >= 10000) return 429;
    recent.push(now);
    // A transient error must not overwrite the preceding rejection in the same group.
    const [prior] = this.sql.exec('SELECT example, expires FROM reports WHERE signature=? AND expires>?', signature, now);
    this.sql.exec('UPDATE limits SET recent=?, day=?, accepted=?', JSON.stringify(recent), day, accepted + 1);
    // Do not extend the retention window when a busy group receives more reports.
    this.sql.exec(`INSERT INTO reports(signature, example, expires) VALUES (?, ?, ?)
      ON CONFLICT(signature) DO UPDATE SET hits=hits+1, example=excluded.example, expires=excluded.expires`,
      signature, contexts(example, prior?.example), prior?.expires ?? now + 30*86400000);
    return 202;
  }

  reserve(now) {
    this.sql.exec(`UPDATE reports SET example='' WHERE expires<=? AND example!=''`, now);
    const [limits] = this.sql.exec('SELECT send_after, create_after FROM limits');
    if (now < limits.send_after) return;
    const [row] = this.sql.exec(`SELECT signature, example, hits, issue FROM reports
      WHERE example!='' AND hits > published AND due <= ? AND (issue > 0 OR (issue IS NULL AND ?))
      ORDER BY due, rowid LIMIT 1`, now, Number(now >= limits.create_after));
    if (!row) return;
    this.sql.exec('UPDATE limits SET send_after=?, create_after=?',
      now + 900000, row.issue ? limits.create_after : now + 21600000);
    // Never replay a POST if the result is lost, even across eviction.
    this.sql.exec(`UPDATE reports SET issue=?, due=?, outcome='reserved' WHERE signature=?`,
      row.issue ?? -1, now + 86400000, row.signature);
    return row;
  }

  async flush() {
    const row = this.storage.transactionSync(() => this.reserve(Date.now()));
    if (!row) return true;
    const {signature, hits} = row;
    const {number, outcome} = await githubResult(this.token, row);
    if (!number) {
      if (row.issue === null && ['http_401', 'http_403', 'http_429'].includes(outcome)) {
        this.sql.exec(`UPDATE reports SET issue=NULL, due=(SELECT create_after FROM limits), outcome=?
          WHERE signature=? AND issue=-1`, outcome, signature);
      } else {
        this.sql.exec('UPDATE reports SET outcome=? WHERE signature=?', outcome, signature);
      }
      return false;
    }
    // New reports may have arrived while waiting. Mark only the sent snapshot.
    this.sql.exec('UPDATE reports SET issue=?, published=?, outcome=? WHERE signature=?', number, hits, outcome, signature);
    return true;
  }
}
