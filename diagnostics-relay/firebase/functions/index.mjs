import { onRequest } from 'firebase-functions/v2/https';
import { onSchedule } from 'firebase-functions/v2/scheduler';
import { defineSecret, expr, projectID } from 'firebase-functions/params';
import { database, accept, publish } from './relay.mjs';
import { github } from './protocol.mjs';

const token = defineSecret('ECHO_ISSUES_TOKEN');
const options = {region:'asia-south1', minInstances:0, maxInstances:1, concurrency:1,
  cpu:'gcf_gen1', memory:'256MiB', timeoutSeconds:30};
const identity = role => expr`echo-${role}@${projectID}.iam.gserviceaccount.com`;

export const echoReports = onRequest({...options, invoker:'public', cors:false,
  serviceAccount:identity('ingest')}, async (req,res) => {
  let status = 503;
  try { status = await accept(database(projectID.value()), req, Date.now()); }
  catch { /* Fail closed without request logs. */ }
  res.set('Cache-Control','no-store').status(status).end();
});

export const echoPublish = onSchedule({...options, schedule:'every 15 minutes', retryCount:0,
  serviceAccount:identity('publish'), secrets:[token]}, async () => {
  if (process.env.FUNCTIONS_EMULATOR || process.env.FIRESTORE_EMULATOR_HOST) return;
  const secret = token.value();
  if (!secret) throw Error('Publisher unavailable');
  try { await publish(database(projectID.value()), row => github(secret,row), Date.now()); }
  catch { throw Error('Diagnostics publication failed'); }
});
