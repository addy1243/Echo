import test from "node:test";
import assert from "node:assert/strict";
import landing from "./stage-invite-landing.mjs";
const cert = Array(32).fill("AB").join(":");
const get = (path, env = { STAGE_CERT_SHA256: cert }, method = "GET") => landing.fetch(new Request(`https://stage.example${path}`, { method }), env);
test("Stage invite landing uses a non-executable, non-caching page", async () => {
  const response = get("/invite?private-query=ignored#token=secret");
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("location"), null);
  assert.equal(response.headers.get("cache-control"), "no-store");
  assert.match(response.headers.get("content-security-policy"), /default-src 'none'/);
  const body = await response.text();
  assert.ok(!body.includes("secret") && !body.includes("private-query"));
});
test("association is scoped to the Stage package and configured signing certificate", async () => {
  const response = get("/.well-known/assetlinks.json");
  assert.match(response.headers.get("content-type"), /^application\/json/);
  const [association] = await response.json();
  assert.deepEqual(association.relation, ["delegate_permission/common.handle_all_urls"]);
  assert.equal(association.target.namespace, "android_app");
  assert.equal(association.target.package_name, "dev.echo.music.stage");
  assert.deepEqual(association.target.sha256_cert_fingerprints, [cert]);
  assert.equal(get("/.well-known/assetlinks.json", {}).status, 503);
  assert.equal(get("/.well-known/assetlinks.json", { STAGE_CERT_SHA256: "invalid" }).status, 503);
  assert.equal(get("/invite", {}, "POST").status, 405);
  assert.equal(get("/unknown").status, 404);
});
