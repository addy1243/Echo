import test from 'node:test';
import assert from 'node:assert/strict';
import {database} from './functions/relay.mjs';

const project = 'demo-echo-diag';
assert.equal(process.env.FIRESTORE_EMULATOR_HOST,'127.0.0.1:18080');
const endpoint = `http://127.0.0.1:15001/${project}/asia-south1/echoReports/v1/errors`;
const post = body => fetch(endpoint,{method:'POST',body,headers:{'Content-Type':'text/plain; charset=utf-8'}});
test('Functions → Firestore: sanitized clients accepted, private inputs and direct reads/writes rejected', async () => {
  const sample = '1|android|0.2.13|35|DOWNLOAD|0|403|IOException|EchoPlaybackService:322|DOWNLOAD,OFFLINE,ERROR';
  for (const body of [sample,sample.replace('android','windows')]) {
    const res = await post(body);
    assert.equal(res.status,202);
    assert.equal(await res.text(),'');
  }
  assert.equal((await post(sample+'|private')).status,400);
  const docs = await database(project).collection('diagnosticReports').get();
  assert.equal(docs.size,2);
  for (const doc of docs.docs) {
    assert.deepEqual(Object.keys(doc.data()).sort(), ['createAt','example','hits']);
    assert.equal(doc.get('hits'),1);
    assert.match(doc.get('example'),/HTTP: 403/);
  }
  const path = `http://127.0.0.1:18080/v1/projects/${project}/databases/(default)/documents/diagnosticReports/test`;
  assert.equal((await fetch(path)).status,403);
  assert.equal((await fetch(path,{method:'PATCH',headers:{'Content-Type':'application/json'},body:'{"fields":{}}'})).status,403);
});
