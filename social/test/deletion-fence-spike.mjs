// Experimental demo-emulator check only; this is not an account-deletion implementation.
import assert from 'node:assert/strict';
const project=process.env.GCLOUD_PROJECT || '';
assert.ok(project.startsWith('demo-'), 'Use only an isolated demo project');
const firestoreHost=process.env.FIRESTORE_EMULATOR_HOST || '';
const databaseHost=process.env.FIREBASE_DATABASE_EMULATOR_HOST || '';
assert.match(firestoreHost, /^(127\.0\.0\.1|localhost):\d+$/);
assert.match(databaseHost, /^(127\.0\.0\.1|localhost):\d+$/);
const encode=x=>Buffer.from(JSON.stringify(x)).toString('base64url');
const issuedAt=Math.floor(Date.now()/1000);
const tok=uid=>`${encode({alg:'none',typ:'JWT'})}.${encode({aud:project,iss:`https://securetoken.google.com/${project}`,sub:uid,user_id:uid,iat:issuedAt,exp:issuedAt+3600,email_verified:true})}.`;
const fs=async (path,method,uid,body)=>fetch(`http://${firestoreHost}/v1/projects/${project}/databases/(default)/documents/${path}`,{method,headers:{authorization:`Bearer ${tok(uid)}`,'content-type':'application/json'},...(body?{body:JSON.stringify(body)}:{})});
const db=async(path,method,uid,body)=>{const u=new URL(`http://${databaseHost}/${path}.json`);u.searchParams.set('ns',`${project}-default-rtdb`);u.searchParams.set('auth',tok(uid));return fetch(u,{method,headers:{'content-type':'application/json'},...(body!==undefined?{body:JSON.stringify(body)}:{})})};
const user='alice', other='bob', lib=`users/${user}/sync/library-v1`, fence=`users/${user}/control/deletion`, rt=`users/${user}/playback/devices/dev1`, rtf=`users/${user}/deletionFence`;
const val={fields:{uid:{stringValue:user},format:{stringValue:'echo-library-state'},version:{integerValue:'1'},encoding:{stringValue:'gzip-base64'},payload:{stringValue:'sample'}}};
const dev={label:'Laptop',sessionId:'s1',updatedAt:{'.sv':'timestamp'},controlEnabled:true,player:{trackId:'youtube:abcdefghijk',title:'Test',artist:'Test',isPlaying:true,positionMs:1000,durationMs:120000,trackRevision:'t1',queueRevision:'q1'}};
const v2=`users/${user}/playbackV2/devices/dev1`;
const v2dev={sessionId:'s1',label:'Laptop',updatedAt:{'.sv':'timestamp'},enabled:true,capabilities:['move','group'],snapshot:{fence:{sessionId:'s1',queueRevision:1,occurrenceRevision:2,transportRevision:3},currentOccurrenceId:'00000000-0000-4000-8000-000000000001',positionMs:1000,playing:true,ready:true,error:'',ended:false,recordingId:'youtube:abcdefghijk',title:'Test',artist:'Test',durationMs:120000}};
async function expect(p,status,name){const x=await p;assert.equal(x.status,status,`${name}: ${await x.text()}`)}
await expect(fs(lib,'PATCH',user,val),200,'seed Firestore');await expect(db(rt,'PUT',user,dev),200,'seed RTDB');await expect(db(v2,'PUT',user,v2dev),200,'seed RTDB V2');
await expect(fs(fence,'PATCH',other,{fields:{deleting:{booleanValue:true}}}),403,'cross-account Firestore fence');await expect(db(rtf,'PUT',other,true),401,'cross-account RTDB fence');
await expect(fs(fence,'PATCH',user,{fields:{deleting:{booleanValue:true}}}),200,'create Firestore fence');await expect(db(rtf,'PUT',user,true),200,'create RTDB fence');
await expect(fs(lib,'PATCH',user,val),403,'reject stale library rewrite');await expect(db(rt,'PUT',user,dev),401,'reject stale playback rewrite');await expect(db(v2,'PUT',user,v2dev),401,'reject stale V2 rewrite');
await expect(db(`users/${user}`,'PATCH',user,{'playback/devices/dev1':dev,'playbackV2/devices/dev1':v2dev}),401,'reject stale multi-path rewrite');
await expect(fs(lib,'DELETE',other),403,'cross-account library delete');await expect(db(`users/${user}/playback`,'DELETE',other),401,'cross-account playback delete');await expect(db(`users/${user}/playbackV2`,'DELETE',other),401,'cross-account V2 delete');
await expect(fs(lib,'DELETE',user),200,'owner library delete');await expect(db(`users/${user}/playback`,'DELETE',user),200,'owner playback delete');await expect(db(`users/${user}/playbackV2`,'DELETE',user),200,'owner V2 delete');
await expect(fs(fence,'DELETE',user),403,'immutable Firestore fence');await expect(db(rtf,'DELETE',user),401,'immutable RTDB fence');
await expect(fs(lib,'PATCH',user,val),403,'reject post-delete library recreation');await expect(db(rt,'PUT',user,dev),401,'reject post-delete playback recreation');await expect(db(v2,'PUT',user,v2dev),401,'reject post-delete V2 recreation');
// Each store has its own fence; concurrent writes may succeed only before its fence takes effect.
const racer='raceuser', raceLib=`users/${racer}/sync/library-v1`, raceFence=`users/${racer}/control/deletion`, racePlayback=`users/${racer}/playback/devices/dev1`, raceRtFence=`users/${racer}/deletionFence`;
const raceVal={...val,fields:{...val.fields,uid:{stringValue:racer}}};
const [fsFenceResult,fsWriteResult,rtFenceResult,rtWriteResult]=await Promise.all([
  fs(raceFence,'PATCH',racer,{fields:{deleting:{booleanValue:true}}}),fs(raceLib,'PATCH',racer,raceVal),
  db(raceRtFence,'PUT',racer,true),db(racePlayback,'PUT',racer,dev)
]);
assert.equal(fsFenceResult.status,200); assert.ok([200,403].includes(fsWriteResult.status));
assert.equal(rtFenceResult.status,200); assert.ok([200,401].includes(rtWriteResult.status));
await expect(fs(raceLib,'PATCH',racer,raceVal),403,'reject Firestore write after concurrent fence');
await expect(db(racePlayback,'PUT',racer,dev),401,'reject RTDB write after concurrent fence');

// Characterize same-request writes: these rule predicates inspect pre-write fence state.
const atomicFs = 'atomicfs', atomicFsLib = `users/${atomicFs}/sync/library-v1`, atomicFsFence = `users/${atomicFs}/control/deletion`;
const fsCommit = await fetch(`http://${firestoreHost}/v1/projects/${project}/databases/(default)/documents:commit`, {
  method:'POST', headers:{authorization:`Bearer ${tok(atomicFs)}`,'content-type':'application/json'},
  body:JSON.stringify({writes:[
    {update:{name:`projects/${project}/databases/(default)/documents/${atomicFsFence}`,fields:{deleting:{booleanValue:true}}}},
    {update:{name:`projects/${project}/databases/(default)/documents/${atomicFsLib}`,fields:{...raceVal.fields,uid:{stringValue:atomicFs}}}}
  ]})
});
assert.ok([200,403].includes(fsCommit.status), `atomic Firestore fence+write: ${await fsCommit.text()}`);
const fsAtomicState = await fs(atomicFsLib,'GET',atomicFs);
assert.equal(fsAtomicState.status, fsCommit.status === 200 ? 200 : 404, 'atomic Firestore result matches commit outcome');

const atomicRt = 'atomicrt';
const rtAtomic = await db(`users/${atomicRt}`,'PATCH',atomicRt,{'deletionFence':true,'playback/devices/dev1':dev});
assert.ok([200,401].includes(rtAtomic.status), `atomic RTDB fence+write: ${await rtAtomic.text()}`);
const [rtFenceState, rtPlaybackState] = await Promise.all([
  db(`users/${atomicRt}/deletionFence`,'GET',atomicRt),
  db(`users/${atomicRt}/playback/devices/dev1`,'GET',atomicRt)
]);
assert.equal(rtFenceState.status,200,'read owner-scoped atomic RTDB fence');
assert.equal(rtPlaybackState.status,200,'read owner-scoped atomic RTDB playback');
assert.equal(await rtFenceState.json(), rtAtomic.status === 200 ? true : null);
assert.equal((await rtPlaybackState.json()) != null, rtAtomic.status === 200);
console.log(`Atomic fence+write characterization: Firestore ${fsCommit.status}; RTDB ${rtAtomic.status}`);

// Emulate an interrupted client and restart from the beginning; no production deletion job is implemented.
for (let stop = 1; stop <= 5; stop++) {
  const id = `retry${stop}`, library = `users/${id}/sync/library-v1`, fsFence = `users/${id}/control/deletion`;
  const rtFence = `users/${id}/deletionFence`, playback = `users/${id}/playback`, playbackV2 = `users/${id}/playbackV2`;
  const libraryValue = {...val, fields:{...val.fields, uid:{stringValue:id}}};
  await expect(fs(library,'PATCH',id,libraryValue),200,'retry seed library');
  await expect(db(`${playback}/devices/dev1`,'PUT',id,dev),200,'retry seed playback');
  await expect(db(`${playbackV2}/devices/dev1`,'PUT',id,v2dev),200,'retry seed playback V2');
  const steps = [
    async () => {
      const state = await fs(fsFence,'GET',id);
      if (state.status === 404) await expect(fs(fsFence,'PATCH',id,{fields:{deleting:{booleanValue:true}}}),200,'create retry Firestore fence');
      else { assert.equal(state.status,200); assert.equal((await state.json()).fields.deleting.booleanValue,true); }
    },
    async () => {
      const state = await db(rtFence,'GET',id); assert.equal(state.status,200);
      const value = await state.json();
      if (value === null) await expect(db(rtFence,'PUT',id,true),200,'create retry RTDB fence');
      else assert.equal(value,true);
    },
    () => expect(fs(library,'DELETE',id),200,'retry delete library'),
    () => expect(db(playback,'DELETE',id),200,'retry delete playback'),
    () => expect(db(playbackV2,'DELETE',id),200,'retry delete playback V2'),
  ];
  for (const step of steps.slice(0,stop)) await step();
  await expect(fs(library,'PATCH',id,libraryValue),403,'interrupted Firestore fence rejects stale write');
  // The first fence cannot atomically cover RTDB; stale RTDB clients remain writable until its fence exists.
  await expect(db(`${playback}/devices/dev1`,'PUT',id,dev),stop === 1 ? 200 : 401,'interrupted RTDB fence scope');
  // A restart repeats every step, including already completed deletes.
  for (const step of steps) await step();
  await expect(fs(library,'PATCH',id,libraryValue),403,'retry prevents stale library recreation');
  await expect(db(`${playback}/devices/dev1`,'PUT',id,dev),401,'retry prevents stale playback recreation');
  await expect(db(`${playbackV2}/devices/dev1`,'PUT',id,v2dev),401,'retry prevents stale playback V2 recreation');
}
console.log('PASS: synthetic owner-only fence, stale writes, scoped delete and retained fence checks');
