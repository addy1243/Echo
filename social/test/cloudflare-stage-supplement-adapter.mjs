import { createHash } from "node:crypto";
import { readFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";

const SCOPE = Object.freeze({
  accountId: "00000000000000000000000000000000",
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
  versionNumber: 6,
  versionId: "6d2a3e7c-0bfd-4f59-9d5f-78f2334dc6aa",
  maxResponseBytes: 256 * 1024,
  maxContentBytes: 8 * 1024 * 1024,
  timeoutMs: 20_000,
  wranglerConfigSha256: "32aff0e6ad9442e56fc18dc9e7e89a1a9492fa1e80bcc40b59aa90a3c76bbc26",
});

const ERROR = "stage_supplement_precondition_failed";
const API_BASE = "https://api.cloudflare.com/client/v4";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const UID = /^[A-Za-z0-9_-]{1,128}$/;

function fail() { throw new Error(ERROR); }

async function readBoundedResponse(response) {
  if (!response || response.status < 200 || response.status >= 300 || !response.body) {
    try { await response?.body?.cancel(); } catch { }
    fail();
  }
  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > SCOPE.maxResponseBytes) {
        value.fill(0);
        await reader.cancel();
        fail();
      }
      chunks.push(Buffer.from(value));
      value.fill(0);
    }
    const buffer = Buffer.concat(chunks, total);
    try { return JSON.parse(buffer.toString("utf8")); }
    finally {
      buffer.fill(0);
      for (const chunk of chunks) chunk.fill(0);
    }
  } finally { reader.releaseLock(); }
}

function unwrap(value, key) {
  if (!value || typeof value !== "object" || value.success !== true
      || (Array.isArray(value.errors) && value.errors.length !== 0)) fail();
  const container = value.result ?? value;
  const result = container?.[key];
  if (result === undefined) fail();
  return result;
}

function versionList(value) {
  const items = unwrap(value, "items");
  if (!Array.isArray(items) || items.length === 0 || items.length > 100) fail();
  const seen = new Set();
  return items.map(item => {
    const id = item?.id;
    const number = item?.number;
    if (typeof id !== "string" || !UUID.test(id) || !Number.isSafeInteger(number) || number < 1 || seen.has(id)) fail();
    seen.add(id);
    return { id, number };
  });
}

function deployment(value) {
  const deployments = unwrap(value, "deployments");
  const first = Array.isArray(deployments) ? deployments[0] : undefined;
  const versions = first?.versions;
  if (typeof first?.id !== "string" || !UUID.test(first.id) || !Array.isArray(versions) || versions.length !== 1) fail();
  const active = versions[0];
  if (typeof active.version_id !== "string" || !UUID.test(active.version_id) || active.percentage !== 100) fail();
  return { deploymentId: first.id, activeVersionId: active.version_id, versions: [{ versionId: active.version_id, percentage: active.percentage }] };
}

async function readBoundedBytes(response) {
  if (!response || response.status < 200 || response.status >= 300 || !response.body) {
    try { await response?.body?.cancel(); } catch { }
    fail();
  }
  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > SCOPE.maxContentBytes) {
        value.fill(0);
        await reader.cancel();
        fail();
      }
      chunks.push(Buffer.from(value));
      value.fill(0);
    }
    return Buffer.concat(chunks, total);
  } finally {
    reader.releaseLock();
    for (const chunk of chunks) chunk.fill(0);
  }
}

function multipartBoundary(contentType) {
  const match = /^multipart\/form-data\s*;\s*boundary=(?:"([^"\r\n]+)"|([^;\s]+))(?:\s*;[^\r\n]*)?$/i.exec(contentType ?? "");
  const boundary = match?.[1] ?? match?.[2];
  if (!boundary || boundary.length > 70 || !/^[0-9A-Za-z'()+_,\-./:=?]+$/.test(boundary)) fail();
  return boundary;
}

function multipartHeaders(buffer, start, end) {
  const text = buffer.subarray(start, end).toString("latin1");
  const headers = Object.create(null);
  for (const line of text.split("\r\n")) {
    const colon = line.indexOf(":");
    if (colon < 1) fail();
    const key = line.slice(0, colon).trim().toLowerCase();
    const value = line.slice(colon + 1).trim();
    if (!key || Object.hasOwn(headers, key)) fail();
    headers[key] = value;
  }
  const disposition = /^form-data\s*;\s*name="([^"]+)"(?:\s*;\s*filename="([^"]*)")?$/i.exec(headers["content-disposition"] ?? "");
  if (!disposition) fail();
  return { name: disposition[1], filename: disposition[2], contentType: headers["content-type"] ?? "" };
}

/** Extracts and hashes only the pinned entry module; body bytes stay in bounded memory. */
export async function hashActiveStageModule(response) {
  let body;
  try {
    const boundary = multipartBoundary(response?.headers?.get("content-type"));
    body = await readBoundedBytes(response);
    const marker = Buffer.from(`--${boundary}`, "ascii");
    const headerSeparator = Buffer.from("\r\n\r\n", "ascii");
    const partMarker = Buffer.from(`\r\n--${boundary}`, "ascii");
    if (!body.subarray(0, marker.length).equals(marker)) fail();
    let cursor = marker.length;
    let moduleStart = -1;
    let moduleEnd = -1;
    let fileParts = 0;
    while (true) {
      if (body.subarray(cursor, cursor + 2).toString("ascii") === "--") {
        cursor += 2;
        if (body.subarray(cursor).toString("ascii") !== "\r\n") fail();
        cursor += 2;
        break;
      }
      if (body.subarray(cursor, cursor + 2).toString("ascii") !== "\r\n") fail();
      cursor += 2;
      const headerEnd = body.indexOf(headerSeparator, cursor);
      if (headerEnd < cursor || headerEnd - cursor > 8192) fail();
      const headers = multipartHeaders(body, cursor, headerEnd);
      const partStart = headerEnd + headerSeparator.length;
      const partEnd = body.indexOf(partMarker, partStart);
      if (partEnd < partStart) fail();
      if (headers.filename !== undefined) {
        fileParts++;
        if (headers.name !== "stage-api-worker.js" || headers.filename !== "stage-api-worker.js"
            || !/^(?:application|text)\/(?:javascript\+module|javascript)(?:\s*;.*)?$/i.test(headers.contentType)) fail();
        moduleStart = partStart;
        moduleEnd = partEnd;
      } else fail();
      cursor = partEnd + 2 + marker.length;
      if (!body.subarray(cursor, cursor + 2).equals(Buffer.from("\r\n", "ascii"))
          && body.subarray(cursor, cursor + 2).toString("ascii") !== "--") fail();
    }
    if (cursor !== body.length || fileParts !== 1 || moduleStart < 0) fail();
    return {
      sourceHash: createHash("sha256").update(body.subarray(moduleStart, moduleEnd)).digest("hex"),
    };
  } catch { throw new Error(ERROR); }
  finally { body?.fill(0); }
}

function versionDetails(value, expectedId, expectedNumber) {
  if (!value || typeof value !== "object" || value.success !== true
      || (Array.isArray(value.errors) && value.errors.length !== 0)) fail();
  const details = value.result ?? value;
  if (!details || details.id !== expectedId || details.number !== expectedNumber) fail();
  const resources = details.resources;
  const bindings = resources?.bindings;
  const scriptEtag = resources?.script?.etag;
  if (!Array.isArray(bindings) || typeof scriptEtag !== "string" || scriptEtag.length === 0 || scriptEtag.length > 256) fail();
  return { bindings, scriptEtag };
}

function normalizedBindings(bindings) {
  const seen = new Set();
  const secretBindings = [];
  let projectId;
  let inviteBaseUrl;
  let databaseId;
  let rateLimit;
  let ratePeriod;
  let rateLimiterNamespaceId;
  const canonical = [];

  for (const binding of bindings) {
    if (!binding || typeof binding !== "object" || typeof binding.name !== "string" || typeof binding.type !== "string" || seen.has(binding.name)) fail();
    seen.add(binding.name);
    if (binding.type === "secret_text") {
      // The version API may include a secret's value. Accept only the names-only shape.
      if (Object.keys(binding).some(key => key !== "name" && key !== "type")) fail();
      secretBindings.push({ name: binding.name, type: binding.type });
      canonical.push({ type: binding.type, name: binding.name });
    } else if (binding.type === "plain_text" && binding.name === "FIREBASE_PROJECT_ID") {
      if (Object.keys(binding).some(key => !["name", "type", "text"].includes(key))) fail();
      projectId = binding.text;
      canonical.push({ type: "plain_text", name: binding.name, value: binding.text });
    } else if (binding.type === "plain_text" && binding.name === "INVITE_BASE_URL") {
      if (Object.keys(binding).some(key => !["name", "type", "text"].includes(key))) fail();
      inviteBaseUrl = binding.text;
      canonical.push({ type: "plain_text", name: binding.name, value: binding.text });
    } else if (binding.type === "d1" && binding.name === "DB") {
      const ids = [binding.database_id, binding.id].filter(value => value !== undefined);
      if (Object.keys(binding).some(key => !["name", "type", "database_id", "id"].includes(key))
          || ids.length === 0 || ids.some(value => value !== ids[0])) fail();
      databaseId = ids[0];
      canonical.push({ type: "d1", name: "DB", databaseName: SCOPE.databaseName, databaseId });
    } else if (binding.type === "ratelimit" && binding.name === SCOPE.rateLimiterName) {
      if (Object.keys(binding).some(key => !["name", "type", "namespace_id", "simple"].includes(key))
          || !binding.simple || Object.keys(binding.simple).some(key => !["limit", "period"].includes(key))) fail();
      rateLimiterNamespaceId = binding.namespace_id;
      rateLimit = binding.simple?.limit;
      ratePeriod = binding.simple?.period;
      canonical.push({ type: "ratelimit", name: binding.name, namespaceId: binding.namespace_id, limit: rateLimit, period: ratePeriod });
    } else fail();
  }

  if (projectId !== SCOPE.projectId || inviteBaseUrl !== SCOPE.inviteBaseUrl
      || databaseId !== SCOPE.databaseId || rateLimiterNamespaceId !== SCOPE.rateLimiterNamespaceId
      || rateLimit !== SCOPE.rateLimit || ratePeriod !== SCOPE.ratePeriod
      || !secretBindings.some(item => item.name === "FIREBASE_API_KEY")
      || !secretBindings.some(item => item.name === "STAGE_ALLOWED_UIDS")
      || secretBindings.some(item => item.name !== "FIREBASE_API_KEY" && item.name !== "STAGE_ALLOWED_UIDS" && item.name !== "STAGE_ADDITIONAL_ALLOWED_UIDS")) fail();

  canonical.sort((a, b) => a.name.localeCompare(b.name));
  secretBindings.sort((a, b) => a.name.localeCompare(b.name));
  return { bindings: canonical, secretBindings, projectId, inviteBaseUrl, databaseId, rateLimit, ratePeriod, rateLimiterNamespaceId };
}

async function verifyLocalConfig(readFileImpl) {
  let bytes;
  try { bytes = await readFileImpl(fileURLToPath(new URL("../../../echo-social-stage-api-plan/wrangler.toml", import.meta.url))); }
  catch { fail(); }
  const hash = createHash("sha256").update(bytes).digest("hex");
  if (hash !== SCOPE.wranglerConfigSha256) fail();
}

/**
 * Creates a Cloudflare metadata adapter for the isolated Stage Worker.
 * Auth and response bodies remain in process memory. All subprocess output and
 * network failures are suppressed; no secret binding with a value is accepted.
 */
export function createCloudflareStageSupplementAdapter({
  fetchImpl = fetch,
  tokenProvider,
  activeModuleHashImpl,
  readFileImpl = readFile,
  timeoutMs = SCOPE.timeoutMs,
} = {}) {
  if (typeof tokenProvider !== "function") fail();
  async function apiRequest(path, { method = "GET", body } = {}) {
    let token = "";
    try {
      token = await tokenProvider();
      if (typeof token !== "string" || token.length < 20 || token.length > 16_384 || /\s/.test(token)) fail();
      const response = await fetchImpl(`${API_BASE}/${path}`, {
        method,
        redirect: "error",
        cache: "no-store",
        signal: AbortSignal.timeout(timeoutMs),
        headers: {
          authorization: `Bearer ${token}`,
          accept: "application/json",
          ...(body === undefined ? {} : { "content-type": "application/merge-patch+json" }),
        },
        ...(body === undefined ? {} : { body: JSON.stringify(body) }),
      });
      return response;
    } catch { throw new Error(ERROR); }
    finally { token = ""; }
  }

  const scriptPath = `accounts/${SCOPE.accountId}/workers/scripts/${SCOPE.workerName}`;
  async function apiGet(path) { return readBoundedResponse(await apiRequest(`${scriptPath}/${path}`)); }

  async function getActiveModuleHash() {
    if (activeModuleHashImpl) return activeModuleHashImpl();
    return hashActiveStageModule(await apiRequest(`${scriptPath}/content/v2`));
  }

  async function readMetadata() {
    try {
      await verifyLocalConfig(readFileImpl);
      const [versionsResponse, deploymentsResponse] = await Promise.all([
        apiGet("versions?per_page=10"),
        apiGet("deployments?per_page=1"),
      ]);
      const listed = versionList(versionsResponse);
      const deploymentBeforeHash = deployment(deploymentsResponse);
      const activeVersionId = deploymentBeforeHash.activeVersionId;
      const latest = listed[0];
      const active = listed.find(item => item.id === activeVersionId);
      if (!active || active.id !== SCOPE.versionId || active.number !== SCOPE.versionNumber) fail();
      const viewedIds = [...new Set([active.id, latest.id])];
      const details = new Map();
      for (const version of viewedIds) {
        const listedVersion = listed.find(item => item.id === version);
        if (!listedVersion) fail();
        const response = await apiGet(`versions/${version}`);
        details.set(version, versionDetails(response, version, listedVersion.number));
      }
      const latestDetails = details.get(latest.id);
      const baseDetails = details.get(active.id);
      const latestBindings = normalizedBindings(latestDetails.bindings);
      const baseBindings = normalizedBindings(baseDetails.bindings);
      if (latestDetails.scriptEtag !== baseDetails.scriptEtag) fail();
      const activeModule = await getActiveModuleHash();
      if (activeModule?.sourceHash !== SCOPE.sourceHash) fail();
      const activeAfterHash = versionDetails(await apiGet(`versions/${active.id}`), active.id, active.number);
      const activeBindingsAfterHash = normalizedBindings(activeAfterHash.bindings);
      if (activeAfterHash.scriptEtag !== baseDetails.scriptEtag
          || JSON.stringify(activeBindingsAfterHash.bindings) !== JSON.stringify(baseBindings.bindings)) fail();
      const deploymentAfterHash = deployment(await apiGet("deployments?per_page=1"));
      if (JSON.stringify(deploymentBeforeHash) !== JSON.stringify(deploymentAfterHash)) fail();
      const normalizedVersions = active.id === latest.id
        ? [{ ...active, active: true, trafficPercent: 100, sourceHash: activeModule.sourceHash, bindings: baseBindings.bindings }]
        : [
          { ...active, active: true, trafficPercent: 100, sourceHash: activeModule.sourceHash, bindings: baseBindings.bindings },
          // The candidate module is not separately retrievable here; equal version ETags attest its code stayed unchanged.
          { ...latest, active: false, trafficPercent: 0, sourceHash: activeModule.sourceHash, bindings: latestBindings.bindings },
        ];
      return {
        workerName: SCOPE.workerName,
        projectId: latestBindings.projectId,
        databaseName: SCOPE.databaseName,
        databaseId: latestBindings.databaseId,
        rateLimiterName: SCOPE.rateLimiterName,
        rateLimiterNamespaceId: latestBindings.rateLimiterNamespaceId,
        rateLimit: latestBindings.rateLimit,
        ratePeriod: latestBindings.ratePeriod,
        inviteBaseUrl: latestBindings.inviteBaseUrl,
        sourceHash: activeModule.sourceHash,
        activeVersionId,
        latestVersionId: latest.id,
        versions: normalizedVersions,
        bindings: latestBindings.bindings,
        secretBindings: latestBindings.secretBindings,
      };
    } catch { throw new Error(ERROR); }
  }

  async function writeSecretFromStdin(name, value) {
    try {
      if (name !== "STAGE_ADDITIONAL_ALLOWED_UIDS" || typeof value !== "string" || value.length > 256) fail();
      const parsed = JSON.parse(value);
      if (!Array.isArray(parsed) || parsed.length !== 1 || typeof parsed[0] !== "string" || !UID.test(parsed[0])) fail();
      const before = await readMetadata();
      const currentLatest = before.versions.find(item => item.id === before.latestVersionId);
      if (before.activeVersionId !== SCOPE.versionId || before.latestVersionId !== SCOPE.versionId
          || currentLatest?.number !== SCOPE.versionNumber
          || before.secretBindings.some(binding => binding.name === name)) fail();
      await verifyLocalConfig(readFileImpl);
      const patchResponse = await apiRequest(
        `accounts/${SCOPE.accountId}/workers/workers/${SCOPE.workerName}/versions/latest`,
        { method: "PATCH", body: { env: { [name]: { type: "secret_text", text: value } } } },
      );
      const patchBody = await readBoundedResponse(patchResponse);
      if (!patchBody || patchBody.success !== true || (Array.isArray(patchBody.errors) && patchBody.errors.length !== 0)) fail();
      rejectSecretValues(patchBody);
      const current = await readMetadata();
      const latestCandidate = current.versions.find(item => item.id === current.latestVersionId);
      if (current.activeVersionId !== SCOPE.versionId || current.latestVersionId === SCOPE.versionId
          || latestCandidate?.number !== SCOPE.versionNumber + 1
          || !current.secretBindings.some(binding => binding.name === name)) fail();
      return { id: current.latestVersionId };
    } catch { throw new Error(ERROR); }
  }

  return Object.freeze({ readMetadata, writeSecretFromStdin });
}

function rejectSecretValues(value) {
  if (Array.isArray(value)) {
    for (const item of value) rejectSecretValues(item);
  } else if (value && typeof value === "object") {
    if (value.type === "secret_text" && Object.keys(value).some(key => key !== "type" && key !== "name")) fail();
    for (const item of Object.values(value)) rejectSecretValues(item);
  }
}

export const cloudflareStageSupplementScope = Object.freeze({
  workerName: SCOPE.workerName,
  versionId: SCOPE.versionId,
  versionNumber: SCOPE.versionNumber,
});
