import { initializeApp, getApps } from 'firebase-admin/app';
import { getFirestore } from 'firebase-admin/firestore';
import { parse, contexts } from './protocol.mjs';

import {checkProject} from './project.mjs';

export function database(project) {
  checkProject(project, process.env.FIRESTORE_EMULATOR_HOST);
  const app = getApps().find(a => a.name === project) ?? initializeApp({projectId:project}, project);
  return getFirestore(app);
}

const minute = 60000;
const day = 86400000;
export async function accept(db, req, now) {
  if (req.method !== 'POST' || req.originalUrl !== '/v1/errors') return 404;
  const h = req.headers;
  if (['transfer-encoding','content-encoding','authorization','cookie'].some(k => k in h)) return 400;
  if (!/^text\/plain(?:; *charset=(?:utf-8|us-ascii))?$/i.test(h['content-type'])) return 415;
  if (!Buffer.isBuffer(req.rawBody) || String(req.rawBody.length) !== h['content-length']) return 400;
  if (req.rawBody.length > 1024) return 413;
  const report = parse(req.rawBody.toString('latin1'));
  if (!report) return 400;
  const limits = db.doc('diagnosticControl/v1');
  const group = db.collection('diagnosticReports').doc(report.signature);
  return db.runTransaction(async tx => {
    const state = (await tx.get(limits)).data() ?? {};
    const recent = (state.recent ?? []).filter(t => t > now - minute);
    const today = Math.floor(now/day);
    const accepted = today === state.day ? state.accepted : 0;
    if (recent.length >= 60 || accepted >= 5000) return 429;
    const old = (await tx.get(group)).data() ?? {hits:0, issue:null, due:0};
    tx.set(limits, {recent:[...recent, now], day:today, accepted:accepted+1});
    const update = {hits:old.hits+1, example:contexts(report.example, old.example)};
    // An ambiguous create (-1) stays quarantined until manually reconciled.
    if (old.issue === null) update.createAt = old.createAt ?? now;
    else if (old.issue > 0) update.editAt = old.editAt ?? Math.max(now, old.due);
    tx.set(group, update, {merge:true});
    return 202;
  });
}

export async function publish(db, send, now) {
  const limits = db.doc('diagnosticControl/publisher');
  const groups = db.collection('diagnosticReports');
  const row = await db.runTransaction(async tx => {
    const state = (await tx.get(limits)).data() ?? {};
    if (state.next > now) return;
    const due = async field => (await tx.get(groups.where(field, '<=', now).orderBy(field).limit(1))).docs[0];
    const create = state.createAfter > now ? null : await due('createAt');
    const snap = create ?? await due('editAt');
    if (!snap) return;
    const {hits, example, issue = null} = snap.data();
    if (create ? issue !== null : !Number.isSafeInteger(issue) || issue <= 0) return;
    tx.set(limits, {next:now+15*minute, createAfter:create ? now+day/4 : state.createAfter ?? 0});
    // Reserve before any network I/O. Only an edit may be retried after a lost response.
    tx.set(snap.ref, {hits, example, issue:issue ?? -1, due:now+day, ...(create ? {} : {editAt:now+day})});
    return {signature:snap.id, hits, example, issue};
  });
  if (!row) return;
  const number = await send(row);
  if (!Number.isSafeInteger(number) || number <= 0 || (row.issue && row.issue !== number)) return;
  const ref = groups.doc(row.signature);
  await db.runTransaction(async tx => {
    const latest = (await tx.get(ref)).data();
    if (latest?.issue !== (row.issue ?? -1) || latest.due !== now+day) return;
    const {hits, example, due} = latest;
    tx.set(ref, {hits, example, due, issue:number, ...(hits > row.hits ? {editAt:due} : {})});
  });
}
