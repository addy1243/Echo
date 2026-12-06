import test from "node:test";
import assert from "node:assert/strict";
import stageWorker from "./stage-api-worker.mjs";

test("Stage entrypoint refuses absent or unexpected Firebase projects", async () => {
  for (const project of [undefined, "", "echo-85da4", "echo-social-test-261113-typo"]) {
    const response = await stageWorker.fetch(new Request("https://stage.test/v1/me"), {FIREBASE_PROJECT_ID:project});
    assert.equal(response.status,503);
    assert.equal((await response.json()).error.code,"identity_unavailable");
  }
});

test("Stage entrypoint delegates exact test project to normal authentication", async () => {
  const response = await stageWorker.fetch(new Request("https://stage.test/v1/me",{headers:{"cf-connecting-ip":"198.51.100.1"}}), {
    FIREBASE_PROJECT_ID:"echo-social-test-261113", IP_RATE_LIMITER:{async limit(){return {success:true};}}
  });
  assert.equal(response.status,401);
});
