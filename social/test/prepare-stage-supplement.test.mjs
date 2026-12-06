import test from "node:test";
import assert from "node:assert/strict";
import { prepareStageSupplement } from "./prepare-stage-supplement.mjs";

const activeId = "6d2a3e7c-0bfd-4f59-9d5f-78f2334dc6aa";
const candidateId = "a5dba8ad-4c6e-4ab1-9c2f-4086ec5ed7fc";
const selectedUid = "synthetic-selected-uid";
const metadata = () => ({
  workerName: "echo-social-stage-api-37b893f6ee144296",
  projectId: "echo-social-test-261113",
  databaseName: "echo-social-stage-bbb14eddeb44",
  databaseId: "f88735a9-cc58-44a0-8fd1-c446868bdc69",
  rateLimiterName: "IP_RATE_LIMITER",
  rateLimiterNamespaceId: "26111431",
  rateLimit: 60,
  ratePeriod: 60,
  inviteBaseUrl: "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite",
  sourceHash: "8882b37028dad5acfaa9e46333834941fa38f1e14de890164495800699da435b",
  activeVersionId: activeId,
  latestVersionId: activeId,
  versions: [{ id: activeId, number: 6, active: true, trafficPercent: 100 }],
  secretBindings: [{ name: "FIREBASE_API_KEY", type: "secret_text" }, { name: "STAGE_ALLOWED_UIDS", type: "secret_text" }],
  bindings: [
    { type: "plain_text", name: "FIREBASE_PROJECT_ID", value: "echo-social-test-261113" },
    { type: "plain_text", name: "INVITE_BASE_URL", value: "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite" },
    { type: "d1", name: "DB", databaseName: "echo-social-stage-bbb14eddeb44", databaseId: "f88735a9-cc58-44a0-8fd1-c446868bdc69" },
    { type: "ratelimit", name: "IP_RATE_LIMITER", namespaceId: "26111431", limit: 60, period: 60 },
    { type: "secret_text", name: "FIREBASE_API_KEY" },
    { type: "secret_text", name: "STAGE_ALLOWED_UIDS" },
  ].sort((a, b) => a.name.localeCompare(b.name)),
});

const candidateMetadata = () => {
  const value = metadata();
  value.latestVersionId = candidateId;
  value.versions.push({ id: candidateId, number: 7, active: false, trafficPercent: 0, sourceHash: value.sourceHash, bindings: [...value.bindings, { type: "secret_text", name: "STAGE_ADDITIONAL_ALLOWED_UIDS" }].sort((a, b) => a.name.localeCompare(b.name)) });
  value.secretBindings.push({ name: "STAGE_ADDITIONAL_ALLOWED_UIDS", type: "secret_text" });
  value.bindings.push({ type: "secret_text", name: "STAGE_ADDITIONAL_ALLOWED_UIDS" });
  value.bindings.sort((a, b) => a.name.localeCompare(b.name));
  return value;
};

test("valid pinned state performs one stdin-equivalent write and does not activate", async () => {
  const writes = [];
  let reads = 0;
  const result = await prepareStageSupplement(selectedUid, {
    readMetadata: async () => ++reads < 3 ? metadata() : candidateMetadata(),
    writeSecretFromStdin: async (name, stdin) => { writes.push({ name, stdin }); return { id: candidateId }; },
  });
  assert.deepEqual(writes, [{ name: "STAGE_ADDITIONAL_ALLOWED_UIDS", stdin: JSON.stringify([selectedUid]) }]);
  assert.deepEqual(result, { candidateVersionId: candidateId, activated: false });
});

test("all initial guard failures abort before the injected write", async () => {
  const variants = [
    null,
    { ...metadata(), workerName: "wrong" },
    { ...metadata(), projectId: "wrong" },
    { ...metadata(), databaseName: "wrong" },
    { ...metadata(), databaseId: "wrong" },
    { ...metadata(), rateLimiterName: "wrong" },
    { ...metadata(), rateLimiterNamespaceId: "wrong" },
    { ...metadata(), rateLimit: 30 },
    { ...metadata(), ratePeriod: 10 },
    { ...metadata(), inviteBaseUrl: "https://wrong.example.test/invite" },
    { ...metadata(), sourceHash: "wrong-deployed-code-digest" },
    { ...metadata(), secretBindings: [{ name: "STAGE_ALLOWED_UIDS", type: "secret_text" }] },
    { ...metadata(), secretBindings: [{ name: "FIREBASE_API_KEY", type: "plain_text" }, { name: "STAGE_ALLOWED_UIDS", type: "secret_text" }] },
    { ...metadata(), bindings: [] },
    { ...metadata(), activeVersionId: "drift" },
    { ...metadata(), latestVersionId: "drift" },
    { ...metadata(), versions: [{ id: activeId, number: 5, active: true, trafficPercent: 100 }] },
    { ...metadata(), versions: [{ id: activeId, number: 6, active: true, trafficPercent: 50 }] },
    { ...metadata(), versions: [{ id: activeId, number: 6, active: true, trafficPercent: 100 }, { id: "other", number: 5, active: true, trafficPercent: 100 }] },
  ];
  for (const bad of variants) {
    let writes = 0;
    await assert.rejects(prepareStageSupplement(selectedUid, {
      readMetadata: async () => bad,
      writeSecretFromStdin: async () => { writes++; return { id: "candidate" }; },
    }), error => error.message === "stage_supplement_precondition_failed");
    assert.equal(writes, 0);
  }
});

test("invalid selected UID and metadata drift between reads abort before write", async () => {
  for (const uid of ["", "bad uid", "x".repeat(129), null]) {
    let writes = 0;
    await assert.rejects(prepareStageSupplement(uid, {
      readMetadata: async () => metadata(),
      writeSecretFromStdin: async () => { writes++; return { id: "candidate" }; },
    }));
    assert.equal(writes, 0);
  }
  let reads = 0;
  let writes = 0;
  await assert.rejects(prepareStageSupplement(selectedUid, {
    readMetadata: async () => { reads++; const value = metadata(); if (reads === 2) value.latestVersionId = "raced-version"; return value; },
    writeSecretFromStdin: async () => { writes++; return { id: "candidate" }; },
  }));
  assert.equal(reads, 2);
  assert.equal(writes, 0);
});

test("rejects malformed candidate IDs and candidate metadata drift after one write", async () => {
  for (const returnedId of ["not-a-uuid", activeId]) {
    let writes = 0;
    await assert.rejects(prepareStageSupplement(selectedUid, {
      readMetadata: async () => metadata(),
      writeSecretFromStdin: async () => { writes++; return { id: returnedId }; },
    }));
    assert.equal(writes, 1);
  }
  for (const alter of [
    value => { value.activeVersionId = candidateId; },
    value => { value.versions[1].active = true; },
    value => { value.versions[1].number = 8; },
    value => { value.versions.push({ id: "unexpected-version-id", number: 8, active: false, trafficPercent: 0 }); },
    value => { value.versions.push({ id: "unexpected-active-id", number: 8, active: true, trafficPercent: 1 }); },
    value => { value.versions[1].sourceHash = "different-source"; },
    value => { value.versions[1].bindings = []; },
    value => { value.secretBindings[0].type = "plain_text"; },
    value => { value.rateLimiterNamespaceId = "drift"; },
  ]) {
    let reads = 0;
    let writes = 0;
    await assert.rejects(prepareStageSupplement(selectedUid, {
      readMetadata: async () => {
        reads++;
        const value = reads < 3 ? metadata() : candidateMetadata();
        if (reads === 3) alter(value);
        return value;
      },
      writeSecretFromStdin: async () => { writes++; return { id: candidateId }; },
    }), error => error.message === "stage_supplement_precondition_failed");
    assert.equal(writes, 1);
  }
});

test("sanitizes an ambiguous write-then-throw callback failure", async () => {
  let writes = 0;
  await assert.rejects(prepareStageSupplement(selectedUid, {
    readMetadata: async () => metadata(),
    writeSecretFromStdin: async () => { writes++; throw new Error(`write may have committed for ${selectedUid}`); },
  }), error => error.message === "stage_supplement_precondition_failed" && !error.message.includes(selectedUid));
  assert.equal(writes, 1);
});

test("callback errors are sanitized and never include the selected UID", async () => {
  const sensitive = `transport failure for ${selectedUid}`;
  await assert.rejects(prepareStageSupplement(selectedUid, {
    readMetadata: async () => { throw new Error(sensitive); },
    writeSecretFromStdin: async () => { throw new Error(sensitive); },
  }), error => error.message === "stage_supplement_precondition_failed" && !error.message.includes(selectedUid));
  await assert.rejects(prepareStageSupplement(selectedUid, {
    readMetadata: async () => metadata(),
    writeSecretFromStdin: async () => { throw new Error(sensitive); },
  }), error => error.message === "stage_supplement_precondition_failed" && !error.message.includes(selectedUid));
});
