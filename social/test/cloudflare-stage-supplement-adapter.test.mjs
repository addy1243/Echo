import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { createCloudflareStageSupplementAdapter, hashActiveStageModule } from "./cloudflare-stage-supplement-adapter.mjs";
import { prepareStageSupplement } from "./prepare-stage-supplement.mjs";

const activeId = "6d2a3e7c-0bfd-4f59-9d5f-78f2334dc6aa";
const candidateId = "9bc58f0e-33f0-4b78-832e-247f9b7ae201";
const worker = "echo-social-stage-api-37b893f6ee144296";
const account = "00000000000000000000000000000000";
const uid = "synthetic-selected-uid";
const token = "synthetic-cloudflare-token-value";
const sourceHash = "8882b37028dad5acfaa9e46333834941fa38f1e14de890164495800699da435b";
const oldId = "8bc58f0e-33f0-4b78-832e-247f9b7ae201";
const deploymentId = "7bc58f0e-33f0-4b78-832e-247f9b7ae201";
const config = await readFile(fileURLToPath(new URL("../../../echo-social-stage-api-plan/wrangler.toml", import.meta.url)));

function bindings({ supplement = false, secretValue = false } = {}) {
  const secrets = [
    { name: "FIREBASE_API_KEY", type: "secret_text" },
    { name: "STAGE_ALLOWED_UIDS", type: "secret_text" },
    ...(supplement ? [{ name: "STAGE_ADDITIONAL_ALLOWED_UIDS", type: "secret_text" }] : []),
  ];
  if (secretValue) secrets[0].text = "synthetic-sealed-value";
  return [
    { type: "plain_text", name: "FIREBASE_PROJECT_ID", text: "echo-social-test-261113" },
    { type: "plain_text", name: "INVITE_BASE_URL", text: "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite" },
    { type: "d1", name: "DB", database_id: "f88735a9-cc58-44a0-8fd1-c446868bdc69" },
    { type: "ratelimit", name: "IP_RATE_LIMITER", namespace_id: "26111431", simple: { limit: 60, period: 60 } },
    ...secrets,
  ];
}

function fixtures({ candidate = false, secretValue = false, activeTraffic = 100, projectId = "echo-social-test-261113", mutateActiveAfterFirstRead = false } = {}) {
  const candidateBindings = bindings({ supplement: candidate, secretValue });
  let activeDetailsReads = 0;
  return async url => {
    const parsed = new URL(url);
    assert.equal(parsed.protocol, "https:");
    assert.equal(parsed.hostname, "api.cloudflare.com");
    assert.equal(parsed.pathname.split("/")[4], account);
    const tail = parsed.pathname.split(`/workers/scripts/${worker}/`)[1];
    let body;
    if (tail === "versions") {
      body = { items: candidate
        ? [{ id: candidateId, number: 7 }, { id: activeId, number: 6 }, { id: oldId, number: 5 }]
        : [{ id: activeId, number: 6 }, { id: oldId, number: 5 }] };
    } else if (tail === "deployments") {
      body = { deployments: [{ id: deploymentId, versions: [{ version_id: activeId, percentage: activeTraffic }] }] };
    } else if (tail === "content/v2") {
      throw new Error("adapter should use the injected synthetic module digest");
    } else if (tail === `versions/${activeId}`) {
      const activeBindings = bindings({ secretValue });
      activeDetailsReads++;
      activeBindings[0].text = mutateActiveAfterFirstRead && activeDetailsReads > 1 ? "changed-after-hash" : projectId;
      body = { id: activeId, number: 6, resources: { script: { etag: "synthetic-code-etag" }, bindings: activeBindings } };
    } else if (tail === `versions/${candidateId}` && candidate) {
      body = { id: candidateId, number: 7, resources: { script: { etag: "synthetic-code-etag" }, bindings: candidateBindings } };
    } else {
      throw new Error("unexpected synthetic endpoint");
    }
    return Response.json({ success: true, result: body });
  };
}

function canonicalBindings({ supplement = false } = {}) {
  return [
    { type: "plain_text", name: "FIREBASE_PROJECT_ID", value: "echo-social-test-261113" },
    { type: "plain_text", name: "INVITE_BASE_URL", value: "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite" },
    { type: "d1", name: "DB", databaseName: "echo-social-stage-bbb14eddeb44", databaseId: "f88735a9-cc58-44a0-8fd1-c446868bdc69" },
    { type: "ratelimit", name: "IP_RATE_LIMITER", namespaceId: "26111431", limit: 60, period: 60 },
    { type: "secret_text", name: "FIREBASE_API_KEY" },
    { type: "secret_text", name: "STAGE_ALLOWED_UIDS" },
    ...(supplement ? [{ type: "secret_text", name: "STAGE_ADDITIONAL_ALLOWED_UIDS" }] : []),
  ].sort((a, b) => a.name.localeCompare(b.name));
}

function syntheticModuleResponse({ secretValue = false } = {}) {
  const boundary = "test-stage-boundary-7f3a";
  const content = "export default { fetch() { return new Response('synthetic'); } };\n";
  const body = [
    `--${boundary}\r\nContent-Disposition: form-data; name="stage-api-worker.js"; filename="stage-api-worker.js"\r\nContent-Type: application/javascript+module\r\n\r\n${content}`,
    `\r\n--${boundary}--\r\n`,
  ].join("");
  assert.equal(secretValue, false, "content response contains no binding metadata or secret values");
  return { response: new Response(body, { headers: { "content-type": `multipart/form-data; boundary=${boundary}` } }), content };
}

const activeModuleHash = async () => ({ sourceHash });

test("reads the pinned active Stage v6 metadata and only names of its secret bindings", async () => {
  const requests = [];
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    fetchImpl: async (url, options) => {
      requests.push({ url, options });
      assert.equal(options.method, "GET");
      assert.equal(options.redirect, "error");
      assert.equal(options.cache, "no-store");
      assert.equal(options.headers.authorization, `Bearer ${token}`);
      return fixtures()(url);
    },
    activeModuleHashImpl: activeModuleHash,
    readFileImpl: async () => config,
  });
  const result = await adapter.readMetadata();
  assert.equal(result.workerName, worker);
  assert.equal(result.activeVersionId, activeId);
  assert.equal(result.latestVersionId, activeId);
  assert.equal(result.projectId, "echo-social-test-261113");
  assert.equal(result.databaseId, "f88735a9-cc58-44a0-8fd1-c446868bdc69");
  assert.equal(result.rateLimit, 60);
  assert.deepEqual(result.secretBindings.map(binding => binding.name).sort(), ["FIREBASE_API_KEY", "STAGE_ALLOWED_UIDS"]);
  assert.equal(requests.length, 5, "v6 version bindings are reread after content hashing");
  assert.equal(result.versions.length, 1, "older historical versions are omitted from the helper contract");
  assert.deepEqual(result.bindings, canonicalBindings());
  assert(requests.every(request => request.url.startsWith(`https://api.cloudflare.com/client/v4/accounts/${account}/workers/scripts/${worker}/`)));
});

test("fails closed without surfacing a secret value returned in version metadata", async () => {
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    fetchImpl: fixtures({ secretValue: true }),
    readFileImpl: async () => config,
  });
  await assert.rejects(adapter.readMetadata(), error => error.message === "stage_supplement_precondition_failed"
    && !error.message.includes("synthetic-sealed-value"));
});

test("hashes the exact named module from bounded multipart content without exposing it", async () => {
  const { response, content } = syntheticModuleResponse();
  const result = await hashActiveStageModule(response);
  assert.equal(result.sourceHash, createHash("sha256").update(content).digest("hex"));
  assert.deepEqual(Object.keys(result), ["sourceHash"], "bindings come from version metadata, not content");
});

test("integrates the module-only content response and fails closed on a non-pinned synthetic digest", async () => {
  const requested = [];
  const contentResponse = syntheticModuleResponse().response;
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    fetchImpl: async (url, options) => {
      requested.push(new URL(url).pathname);
      if (new URL(url).pathname.endsWith("/content/v2")) return contentResponse;
      return fixtures()(url, options);
    },
    readFileImpl: async () => config,
  });
  await assert.rejects(adapter.readMetadata(), error => error.message === "stage_supplement_precondition_failed");
  assert(requested.some(path => path.endsWith("/content/v2")), "the module-only response reached the adapter's real parser");
  assert.equal(requested.filter(path => path.endsWith("/versions/" + activeId)).length, 1,
    "the synthetic digest mismatch aborts before the required post-hash metadata reread");
});

test("rejects candidate metadata containing any secret value generically", async () => {
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    activeModuleHashImpl: activeModuleHash,
    fetchImpl: fixtures({ candidate: true, secretValue: true }),
    readFileImpl: async () => config,
  });
  await assert.rejects(adapter.writeSecretFromStdin("STAGE_ADDITIONAL_ALLOWED_UIDS", JSON.stringify([uid])), error =>
    error.message === "stage_supplement_precondition_failed" && !error.message.includes("synthetic-sealed-value"));
});

test("PATCHes only the supplemental secret and leaves the new version unpromoted", async () => {
  const calls = [];
  let candidateExists = false;
  const patchPath = `/client/v4/accounts/${account}/workers/workers/${worker}/versions/latest`;
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    activeModuleHashImpl: activeModuleHash,
    fetchImpl: async (url, options) => {
      calls.push({ url, options });
      if (options.method === "PATCH") {
        assert.equal(new URL(url).pathname, patchPath);
        assert.equal(options.redirect, "error");
        assert.equal(options.cache, "no-store");
        assert.equal(options.headers["content-type"], "application/merge-patch+json");
        assert.deepEqual(JSON.parse(options.body), { env: { STAGE_ADDITIONAL_ALLOWED_UIDS: { type: "secret_text", text: JSON.stringify([uid]) } } });
        candidateExists = true;
        return Response.json({ success: true, result: { id: candidateId } });
      }
      return fixtures({ candidate: candidateExists })(url, options);
    },
    readFileImpl: async () => config,
  });
  const candidate = await adapter.writeSecretFromStdin("STAGE_ADDITIONAL_ALLOWED_UIDS", JSON.stringify([uid]));
  assert.deepEqual(candidate, { id: candidateId });
  const patches = calls.filter(call => call.options.method === "PATCH");
  assert.equal(patches.length, 1, "a lost/failed response is never retried");
  assert(patches[0].url.startsWith(`https://api.cloudflare.com/client/v4/accounts/${account}/workers/workers/${worker}/versions/latest`));
  assert.equal(patches[0].options.headers.authorization, `Bearer ${token}`);
  assert.equal(JSON.stringify(patches[0].options.headers).includes(uid), false);
  assert.equal(patches[0].options.body.includes(uid), true, "the selected UID exists only in the in-memory request body");
  assert.equal(calls.some(call => call.url.includes("deployments") && call.options.method !== "GET"), false);
});

test("requires an injected token provider; it does not launch Wrangler or read credentials", async () => {
  assert.throws(() => createCloudflareStageSupplementAdapter({ fetchImpl: async () => { throw new Error("unused"); } }),
    error => error.message === "stage_supplement_precondition_failed");
  let calls = 0;
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => { calls++; return token; },
    fetchImpl: fixtures(),
    activeModuleHashImpl: activeModuleHash,
    readFileImpl: async () => config,
  });
  await adapter.readMetadata();
  assert(calls > 0);
  assert.equal(calls, 5, "includes a second v6 metadata read after module hashing");
});

test("fails generically on a secret value in PATCH response without exposing it", async () => {
  let patchCount = 0;
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    activeModuleHashImpl: activeModuleHash,
    readFileImpl: async () => config,
    fetchImpl: async (url, options) => {
      if (options.method === "PATCH") {
        patchCount++;
        return Response.json({ success: true, result: { type: "secret_text", name: "STAGE_ADDITIONAL_ALLOWED_UIDS", text: "sealed-synthetic-response" } });
      }
      return fixtures()(url, options);
    },
  });
  await assert.rejects(adapter.writeSecretFromStdin("STAGE_ADDITIONAL_ALLOWED_UIDS", JSON.stringify([uid])), error =>
    error.message === "stage_supplement_precondition_failed" && !error.message.includes("sealed-synthetic-response"));
  assert.equal(patchCount, 1);
});

/*
 * The direct API mutation mirrors Wrangler's locally inspected fixed PATCH:
 * /accounts/{account}/workers/workers/{script}/versions/latest with a single
 * secret_text env merge patch. It creates a version and does not deploy it.
 */

test("composes the Cloudflare adapter with the guarded preparation flow", async () => {
  let candidateExists = false;
  const writes = [];
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    activeModuleHashImpl: activeModuleHash,
    readFileImpl: async () => config,
    fetchImpl: async (url, options) => {
      if (options.method === "PATCH") {
        writes.push({ url, body: options.body });
        candidateExists = true;
        return Response.json({ success: true, result: { id: candidateId } });
      }
      return fixtures({ candidate: candidateExists })(url, options);
    },
  });
  const result = await prepareStageSupplement(uid, adapter);
  assert.deepEqual(result, { candidateVersionId: candidateId, activated: false });
  assert.equal(writes.length, 1);
  assert.equal(new URL(writes[0].url).pathname, `/client/v4/accounts/${account}/workers/workers/${worker}/versions/latest`);
  assert.equal(JSON.parse(writes[0].body).env.STAGE_ADDITIONAL_ALLOWED_UIDS.text, JSON.stringify([uid]));
});

test("uses only the injected ephemeral token and ignores ambient credential overrides", async () => {
  const original = { token: process.env.CLOUDFLARE_API_TOKEN, account: process.env.CLOUDFLARE_ACCOUNT_ID };
  process.env.CLOUDFLARE_API_TOKEN = "synthetic-ambient-token";
  process.env.CLOUDFLARE_ACCOUNT_ID = "wrong-account";
  let tokenCalls = 0;
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => { tokenCalls++; return token; },
    fetchImpl: async (url, options) => {
      assert.equal(options.headers.authorization, `Bearer ${token}`);
      return fixtures()(url, options);
    },
    activeModuleHashImpl: activeModuleHash,
    readFileImpl: async () => config,
  });
  try {
    await adapter.readMetadata();
    assert.equal(tokenCalls, 5);
  } finally {
    if (original.token === undefined) delete process.env.CLOUDFLARE_API_TOKEN;
    else process.env.CLOUDFLARE_API_TOKEN = original.token;
    if (original.account === undefined) delete process.env.CLOUDFLARE_ACCOUNT_ID;
    else process.env.CLOUDFLARE_ACCOUNT_ID = original.account;
  }
});

test("rejects API errors, scope drift, oversized bodies, and invalid secret names generically", async () => {
  const cases = [
    async () => Response.json({ success: false, errors: [{ message: uid }] }, { status: 403 }),
    fixtures({ activeTraffic: 50 }),
  ];
  for (const fetchImpl of cases) {
    const adapter = createCloudflareStageSupplementAdapter({ tokenProvider: async () => token, fetchImpl, readFileImpl: async () => config });
    await assert.rejects(adapter.readMetadata(), error => error.message === "stage_supplement_precondition_failed");
  }
  const adapter = createCloudflareStageSupplementAdapter({ tokenProvider: async () => token, fetchImpl: fixtures(), readFileImpl: async () => Buffer.from("wrong config") });
  await assert.rejects(adapter.readMetadata(), error => error.message === "stage_supplement_precondition_failed");
  const oversized = createCloudflareStageSupplementAdapter({ tokenProvider: async () => token, fetchImpl: async () => new Response("x".repeat(256 * 1024 + 1)), readFileImpl: async () => config });
  await assert.rejects(oversized.readMetadata(), error => error.message === "stage_supplement_precondition_failed");
  await assert.rejects(adapter.writeSecretFromStdin("FIREBASE_API_KEY", "x"), error => error.message === "stage_supplement_precondition_failed");
  await assert.rejects(adapter.writeSecretFromStdin("STAGE_ADDITIONAL_ALLOWED_UIDS", JSON.stringify(["not safe uid"])), error => error.message === "stage_supplement_precondition_failed");
});

test("rejects deployment drift between active-module hashing and metadata completion", async () => {
  let deploymentReads = 0;
  const fixture = fixtures();
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    activeModuleHashImpl: activeModuleHash,
    readFileImpl: async () => config,
    fetchImpl: async (url, options) => {
      if (new URL(url).pathname.endsWith("/deployments")) {
        deploymentReads++;
        if (deploymentReads === 2) return Response.json({ success: true, result: { deployments: [{ id: oldId, versions: [{ version_id: activeId, percentage: 100 }] }] } });
      }
      return fixture(url, options);
    },
  });
  await assert.rejects(adapter.readMetadata(), error => error.message === "stage_supplement_precondition_failed");
});

test("rejects v6 binding drift detected by the post-hash metadata reread", async () => {
  const adapter = createCloudflareStageSupplementAdapter({
    tokenProvider: async () => token,
    activeModuleHashImpl: activeModuleHash,
    fetchImpl: fixtures({ mutateActiveAfterFirstRead: true }),
    readFileImpl: async () => config,
  });
  await assert.rejects(adapter.readMetadata(), error => error.message === "stage_supplement_precondition_failed");
});
