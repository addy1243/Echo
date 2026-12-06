import assert from "node:assert/strict";
const base = "http://127.0.0.1:18799";
async function call(user, path, method = "GET", body, headers = {}) {
  const response = await fetch(base + path, { method, headers: { authorization: `Bearer ${user}`, ...(body ? { "content-type": "application/json" } : {}), ...headers }, ...(body ? { body: JSON.stringify(body) } : {}) });
  const text = await response.text();
  return { status: response.status, data: text ? JSON.parse(text) : {} };
}
assert.equal((await call("real.firebase.token", "/v1/me")).status, 403);
assert.equal((await call("stage-alice", "/v1/me", "GET", undefined, { origin: "https://other.example" })).status, 403);
for (const name of ["alice", "bob"]) {
  const user = `stage-${name}`;
  const me = await call(user, "/v1/me");
  assert.equal(me.status, 200); assert.equal(me.data.setupComplete, false);
  const profile = await call(user, "/v1/me", "PUT", { username: `stage_${name}`, displayName: name, avatar: "avatar_1", onlineVisible: true, currentSongVisible: true, setupEpoch: me.data.setupEpoch });
  assert.equal(profile.status, 200);
}
const found = await call("stage-alice", "/v1/users/STAGE_BOB");
assert.equal(found.status, 200);
assert.equal((await call("stage-alice", "/v1/requests", "POST", { userId: found.data.userId, expectedVersion: found.data.relationshipVersion })).status, 201);
const incoming = await call("stage-bob", "/v1/requests?direction=incoming");
assert.equal(incoming.data.items.length, 1);
const request = incoming.data.items[0];
assert.equal((await call("stage-bob", `/v1/requests/${request.userId}/accept`, "POST", { expectedVersion: request.version })).status, 200);
assert.equal((await call("stage-alice", "/v1/friends")).data.items.length, 1);
assert.equal((await call("stage-bob", "/v1/friends")).data.items.length, 1);
console.log("Stage fixture smoke passed: synthetic-only access and shared friend flow");
