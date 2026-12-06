import test from "node:test";
import assert from "node:assert/strict";
import { webcrypto } from "node:crypto";
import worker from "../src/worker.js";

const project="echo-social-mock-test", uid="synthetic-user-1";
const key=await webcrypto.subtle.generateKey({name:"RSASSA-PKCS1-v1_5",modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"},true,["sign","verify"]);
const jwk=await webcrypto.subtle.exportKey("jwk",key.publicKey); jwk.kid="test-key";
let account={localId:uid,email:"synthetic-user-1@example.test",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"synthetic-user-1@example.test"}]};
let lookupFailure=false, quotaExhausted=false, ipAllowed=true, certFetches=0, lookupFetches=0, rateKeys=[];
globalThis.fetch=async url=>{
  if(String(url).includes("service_accounts/v1/jwk")) { certFetches++; return Response.json({keys:[jwk]},{headers:{"cache-control":"max-age=3600"}}); }
  if(String(url).includes("accounts:lookup")) { lookupFetches++; return lookupFailure?new Response("",{status:503}):Response.json({users:[account]}); }
  throw new Error("unexpected outbound request");
};
class EmptyDb {
  prepare() { return {bind(){return this;},async first(){return null;},async run(){return {meta:{changes:0}};},async all(){return {results:[]};}}; }
  async batch(statements){return statements.map((_,index)=>({meta:{changes:index===statements.length-1&&!quotaExhausted?1:0}}));}
}
const env={DB:new EmptyDb(),FIREBASE_PROJECT_ID:project,FIREBASE_API_KEY:"test-key",IP_RATE_LIMITER:{async limit({key}){rateKeys.push(key);return {success:ipAllowed};}}};
const b64=value=>Buffer.from(value).toString("base64url");
async function token(overrides={},signingKey=key.privateKey,kid="test-key"){
  const now=Math.floor(Date.now()/1000),header={alg:"RS256",kid,typ:"JWT"},claims={aud:project,iss:`https://securetoken.google.com/${project}`,sub:uid,email:"synthetic-user-1@example.test",auth_time:now,iat:now,exp:now+3600,email_verified:true,firebase:{sign_in_provider:"google.com"},...overrides};
  const signingInput=`${b64(JSON.stringify(header))}.${b64(JSON.stringify(claims))}`;
  const signature=await webcrypto.subtle.sign("RSASSA-PKCS1-v1_5",signingKey,new TextEncoder().encode(signingInput));
  return `${signingInput}.${b64(signature)}`;
}
const send=(path,auth,init={},target=worker)=>target.fetch(new Request(`https://social.test${path}`,{...init,headers:{"cf-connecting-ip":"198.51.100.10",...(init.headers||{}),...(auth?{authorization:`Bearer ${auth}`}:{})}}),env);

test("accepts a verified test-project identity and keeps setup private",async()=>{
  account={localId:uid,email:"synthetic-user-1@example.test",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"synthetic-user-1@example.test"}]};
  const response=await send("/v1/me",await token());
  assert.equal(response.status,200);
  assert.deepEqual(await response.json(),{setupComplete:false,setupEpoch:0});
});

test("isolated Stage project requires a valid server-side UID allowlist",async()=>{
  const stageProject="echo-social-test-261113";
  const auth=await token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`});
  const request=()=>new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}});
  const stageEnv={...env,FIREBASE_PROJECT_ID:stageProject};
  const denyDb={batch(){ throw new Error("quota must not be reached"); }};
  const before=lookupFetches;
  for (const value of [undefined,"", "not-json", "[]", JSON.stringify([uid,uid]), JSON.stringify(["bad uid"]), JSON.stringify(Array(11).fill("x"))]) {
    assert.equal((await worker.fetch(request(),{...stageEnv,DB:denyDb,STAGE_ALLOWED_UIDS:value})).status,503);
  }
  for (const value of ["", "not-json", "[]", JSON.stringify([uid,uid]), JSON.stringify(["bad uid"]), JSON.stringify(Array(3).fill("x"))]) {
    assert.equal((await worker.fetch(request(),{...stageEnv,STAGE_ALLOWED_UIDS:JSON.stringify([uid]),STAGE_ADDITIONAL_ALLOWED_UIDS:value})).status,503,"malformed supplement fails closed even for a base-listed UID");
  }
  assert.equal((await worker.fetch(request(),{...stageEnv,STAGE_ALLOWED_UIDS:"not-json",STAGE_ADDITIONAL_ALLOWED_UIDS:JSON.stringify([uid])})).status,503,"valid supplement cannot bypass malformed base configuration");
  assert.equal((await worker.fetch(request(),{...stageEnv,DB:denyDb,STAGE_ALLOWED_UIDS:JSON.stringify(["other-user"])})).status,401);
  assert.equal(lookupFetches,before,"invalid or unauthorized Stage identities never reach Firebase account lookup");
  assert.equal((await worker.fetch(request(),{...stageEnv,STAGE_ALLOWED_UIDS:JSON.stringify([uid])})).status,200);
  assert.equal((await worker.fetch(request(),{...stageEnv,STAGE_ALLOWED_UIDS:JSON.stringify(["sentinel-only"]),STAGE_ADDITIONAL_ALLOWED_UIDS:JSON.stringify([uid])})).status,200,"supplement adds an exact UID without replacing the base list");
  const sentinel="existing-sentinel", originalAccount=account;
  account={localId:sentinel,email:"sentinel@example.test",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"sentinel@example.test"}]};
  const sentinelAuth=await token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`,sub:sentinel,email:"sentinel@example.test"});
  const sentinelRequest=new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${sentinelAuth}`}});
  assert.equal((await worker.fetch(sentinelRequest,{...stageEnv,STAGE_ALLOWED_UIDS:JSON.stringify([sentinel])})).status,200,"missing supplement preserves base-only sentinel behavior");
  account=originalAccount;
  const wrongKey=await webcrypto.subtle.generateKey({name:"RSASSA-PKCS1-v1_5",modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"},true,["sign","verify"]);
  const tampered=await token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`,sub:uid},wrongKey.privateKey);
  const badRequest=new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${tampered}`}});
  assert.equal((await worker.fetch(badRequest,{...stageEnv,STAGE_ALLOWED_UIDS:JSON.stringify(["sentinel-only"]),STAGE_ADDITIONAL_ALLOWED_UIDS:JSON.stringify([uid])})).status,401,"supplement-listed claims must still pass signature validation");
});

test("Stage rejects restricted domains in verified token and Google provider emails",async()=>{
  const stageProject="echo-social-test-261113", stageEnv={...env,FIREBASE_PROJECT_ID:stageProject,STAGE_ALLOWED_UIDS:JSON.stringify([uid])};
  const stageSend=auth=>worker.fetch(new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}}),stageEnv);
  account={localId:uid,email:"safe@example.test",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"safe@example.test"}]};
  for (const email of ["person@aspora.com","person@team.aspora.com","person@aspora.com.","person@dept.aspora.com.","person@nirmauni.ac.in","person@dept.nirmauni.ac.in","person@dept.nirmauni.ac.in.","person@@example.com","person@","person @example.com","person@example..com"]) {
    assert.equal((await stageSend(await token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`,email}))).status,401,`restricted token email ${email} is rejected`);
  }
  const stageAuth=overrides=>token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`,...overrides});
  for (const email of ["person@aspora.com","person@team.aspora.com","person@aspora.com.","person@dept.aspora.com.","person@nirmauni.ac.in","person@dept.nirmauni.ac.in","person@dept.nirmauni.ac.in.","person@@example.com","person@","person @example.com","person@example..com"]) {
    account.providerUserInfo=[{providerId:"google.com",email}];
    assert.equal((await stageSend(await stageAuth({email:"safe@example.test"}))).status,401,`restricted provider email ${email} is rejected`);
  }
  account.providerUserInfo=[{providerId:"google.com"}];
  assert.equal((await stageSend(await stageAuth({email:"safe@example.test"}))).status,401,"missing Google provider email fails closed");
  assert.equal((await stageSend(await token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`,email:undefined}))).status,401,"missing verified token email fails closed");
  account={localId:uid,email:"person@dept.aspora.com",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"safe@example.test"}]};
  assert.equal((await stageSend(await stageAuth({email:"safe@example.test"}))).status,401,"restricted Firebase account email is rejected");
  const supplementedSend=auth=>worker.fetch(new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}}),{...stageEnv,STAGE_ALLOWED_UIDS:JSON.stringify(["sentinel-only"]),STAGE_ADDITIONAL_ALLOWED_UIDS:JSON.stringify([uid])});
  account={localId:uid,email:"safe@example.test",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"safe@example.test"}]};
  assert.equal((await supplementedSend(await stageAuth({email:"person@aspora.com"}))).status,401,"supplement-listed identity remains subject to blocked token domains");
  account.providerUserInfo=[{providerId:"google.com",email:"person@nirmauni.ac.in"}];
  assert.equal((await supplementedSend(await stageAuth({email:"safe@example.test"}))).status,401,"supplement-listed identity remains subject to blocked provider domains");
  account.providerUserInfo=[{providerId:"google.com",email:"safe@example.test"}];
  account={localId:uid,emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"safe@example.test"}]};
  assert.equal((await stageSend(await stageAuth({email:"safe@example.test"}))).status,401,"missing Firebase account email fails closed");
  account.providerUserInfo=[{providerId:"google.com",email:"safe@dept.nirmauni.ac.in.attacker.test"}];
  account.email="safe@example.test";
  assert.equal((await stageSend(await stageAuth({email:"safe@notaspora.com"}))).status,200,"lookalike domains remain allowed");
  account.providerUserInfo=[{providerId:"google.com",email:"safe@example.test"}];
  account.email="person@aspora.com.";
  assert.equal((await stageSend(await stageAuth({email:"safe@example.test"}))).status,401,"trailing-dot restricted Firebase account email is rejected");
  account.email="safe@example.test";
  assert.equal((await stageSend(await stageAuth({email:"safe@example.test"}))).status,200,"safe synthetic Stage account remains allowed");
});

test("restricted domains remain allowed outside Stage",async()=>{
  account={localId:uid,email:"person@aspora.com",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"person@aspora.com"}]};
  assert.equal((await send("/v1/me",await token({email:"person@aspora.com"}))).status,200);
  account={localId:uid,email:"synthetic-user-1@example.test",emailVerified:true,providerUserInfo:[{providerId:"google.com",email:"synthetic-user-1@example.test"}]};
});

test("unlisted Stage UID is denied without cold-cache outbound or database calls",async()=>{
  const stageProject="echo-social-test-261113", coldWorker=(await import("../src/worker.js?stage-cold-cache")).default;
  const auth=await token({aud:stageProject,iss:`https://securetoken.google.com/${stageProject}`,sub:"other-user"});
  const beforeCerts=certFetches, beforeLookups=lookupFetches;
  const request=new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}});
  const response=await coldWorker.fetch(request,{...env,FIREBASE_PROJECT_ID:stageProject,STAGE_ALLOWED_UIDS:JSON.stringify([uid]),DB:{batch(){throw new Error("quota must not be reached");}}});
  assert.equal(response.status,401);
  assert.equal(certFetches,beforeCerts,"denied UID does not trigger JWK fetch");
  assert.equal(lookupFetches,beforeLookups,"denied UID does not trigger account lookup");
});

test("requires an explicit valid Firebase project and does not refresh for unknown keys",async()=>{
  const auth=await token();
  assert.equal((await worker.fetch(new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}}),{...env,FIREBASE_PROJECT_ID:undefined})).status,503);
  assert.equal((await worker.fetch(new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}}),{...env,FIREBASE_PROJECT_ID:"bad/project"})).status,503);
  await send("/v1/me",auth);
  const before=certFetches, unknown=await token({},key.privateKey,"attacker-key");
  assert.equal((await send("/v1/me",unknown)).status,401);
  assert.equal((await send("/v1/me",unknown)).status,401);
  assert.equal((await send("/v1/me",await token({},key.privateKey,"another-attacker-key"))).status,401);
  assert.equal(certFetches,before,"unknown kid values never force a key refresh");
});

test("caps JWK cache freshness at five minutes",async()=>{
  const expiringWorker=(await import("../src/worker.js?expiry-cache-test")).default,realNow=Date.now,start=realNow();
  const first=await send("/v1/me",await token(),{},expiringWorker),before=certFetches;
  assert.equal(first.status,200);
  try {
    Date.now=()=>start+301_000;
    assert.equal((await send("/v1/me",await token(),{},expiringWorker)).status,200);
    assert.equal(certFetches,before+1,"expired JWK cache refreshes after the five-minute cap");
  } finally { Date.now=realNow; }
});

test("rejects missing, wrong-audience, unverified and invalid-signature tokens",async()=>{
  assert.equal((await send("/v1/me")).status,401);
  assert.equal((await send("/v1/me",await token({aud:"another-project"}))).status,401);
  assert.equal((await send("/v1/me",await token({email_verified:false}))).status,401);
  assert.equal((await send("/v1/me",await token({firebase:{sign_in_provider:"password"}}))).status,401);
  const other=await webcrypto.subtle.generateKey({name:"RSASSA-PKCS1-v1_5",modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:"SHA-256"},true,["sign","verify"]);
  assert.equal((await send("/v1/me",await token({},other.privateKey))).status,401);
});

test("requires both a Google sign-in token and a linked Google provider",async()=>{
  const before=lookupFetches;
  assert.equal((await send("/v1/me",await token({firebase:{sign_in_provider:"password"}}))).status,401);
  assert.equal(lookupFetches,before,"non-Google sign-in is rejected before account lookup");
  account={localId:uid,emailVerified:true,providerUserInfo:[{providerId:"password"}]};
  assert.equal((await send("/v1/me",await token())).status,401,"Google token requires a linked Google account");
  account={localId:uid,emailVerified:true,providerUserInfo:[{providerId:"google.com"}]};
});

test("fails closed on IP limits and applies the strict account quota before Firebase lookup",async()=>{
  const auth=await token(),before=lookupFetches,keysBefore=rateKeys.length;
  ipAllowed=false;
  assert.equal((await send("/v1/me",auth)).status,429);
  assert.equal(lookupFetches,before,"IP limit blocks Firebase lookup");
  ipAllowed=true;
  const noIp=new Request("https://social.test/v1/me",{headers:{authorization:`Bearer ${auth}`,"x-forwarded-for":"203.0.113.1"}});
  assert.equal((await worker.fetch(noIp,env)).status,503,"untrusted forwarded IP is not a fallback");
  assert.equal((await worker.fetch(new Request("https://social.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.10",authorization:`Bearer ${auth}`}}),{...env,IP_RATE_LIMITER:undefined})).status,503,"missing limiter fails closed");
  quotaExhausted=true;
  assert.equal((await send("/v1/me",auth)).status,429);
  assert.equal(lookupFetches,before,"account quota blocks Firebase lookup");
  quotaExhausted=false;
  const options=await worker.fetch(new Request("https://social.test/v1/me",{method:"OPTIONS"}),{DB:env.DB});
  assert.equal(options.status,204,"CORS preflight stays available without auth or rate bindings");
  assert.equal(rateKeys.length,keysBefore+2,"only requests with Cloudflare IP and a configured limiter reach it");
});

test("fails closed for disabled, unverified, revoked identities and lookup outages",async()=>{
  account={localId:uid,emailVerified:true,disabled:true,providerUserInfo:[{providerId:"google.com"}]};
  assert.equal((await send("/v1/me",await token())).status,401);
  account={localId:uid,emailVerified:false,providerUserInfo:[{providerId:"google.com"}]};
  assert.equal((await send("/v1/me",await token())).status,401);
  const revoked=await token(); account={localId:uid,emailVerified:true,providerUserInfo:[{providerId:"google.com"}],validSince:String(Math.floor(Date.now()/1000)+1)};
  assert.equal((await send("/v1/me",revoked)).status,401);
  account={localId:uid,emailVerified:true,providerUserInfo:[{providerId:"google.com"}]}; lookupFailure=true;
  assert.equal((await send("/v1/me",await token())).status,503);
  lookupFailure=false;
});

test("caps streamed JSON bodies and requires profile setup before friend reads",async()=>{
  const auth=await token();
  const oversized=await send("/v1/me",auth,{method:"PUT",headers:{"content-type":"application/json"},body:JSON.stringify({payload:"x".repeat(9000)})});
  assert.equal(oversized.status,413);
  assert.equal((await send("/v1/friends",auth)).status,409);
});
