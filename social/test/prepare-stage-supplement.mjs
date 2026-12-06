const PINNED = Object.freeze({
  workerName: "echo-social-stage-api-37b893f6ee144296",
  projectId: "echo-social-test-261113",
  databaseName: "echo-social-stage-bbb14eddeb44",
  databaseId: "f88735a9-cc58-44a0-8fd1-c446868bdc69",
  rateLimiterName: "IP_RATE_LIMITER",
  rateLimiterNamespaceId: "26111431",
  rateLimit: 60,
  ratePeriod: 60,
  inviteBaseUrl: "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite",
  // Independent read-only Cloudflare v6 module-content check supplied 2026-12-05.
  sourceHash: "8882b37028dad5acfaa9e46333834941fa38f1e14de890164495800699da435b",
  versionNumber: 6,
  versionId: "6d2a3e7c-0bfd-4f59-9d5f-78f2334dc6aa",
});

const GUARD_ERROR = "stage_supplement_precondition_failed";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

function expectedBindings(includeSupplement) {
  return [
    { type: "plain_text", name: "FIREBASE_PROJECT_ID", value: PINNED.projectId },
    { type: "plain_text", name: "INVITE_BASE_URL", value: PINNED.inviteBaseUrl },
    { type: "d1", name: "DB", databaseName: PINNED.databaseName, databaseId: PINNED.databaseId },
    { type: "ratelimit", name: "IP_RATE_LIMITER", namespaceId: PINNED.rateLimiterNamespaceId, limit: PINNED.rateLimit, period: PINNED.ratePeriod },
    { type: "secret_text", name: "FIREBASE_API_KEY" },
    { type: "secret_text", name: "STAGE_ALLOWED_UIDS" },
    ...(includeSupplement ? [{ type: "secret_text", name: "STAGE_ADDITIONAL_ALLOWED_UIDS" }] : []),
  ].sort((a, b) => a.name.localeCompare(b.name));
}

function stable(value) { return JSON.stringify(value); }

function validUid(uid) {
  return typeof uid === "string" && /^[A-Za-z0-9_-]{1,128}$/.test(uid);
}

function snapshot(metadata) {
  if (!metadata || typeof metadata !== "object") throw new Error(GUARD_ERROR);
  const versions = metadata.versions;
  if (!Array.isArray(versions) || versions.length === 0) throw new Error(GUARD_ERROR);
  const active = versions.filter(version => version?.active === true && version?.trafficPercent === 100);
  if (active.length !== 1 || versions.some(version => version?.active === true && version?.trafficPercent !== 100)) throw new Error(GUARD_ERROR);
  const version = active[0];
  if (version.number !== PINNED.versionNumber || version.id !== PINNED.versionId
      || version.id !== metadata.latestVersionId || version.id !== metadata.activeVersionId) throw new Error(GUARD_ERROR);
  if (metadata.workerName !== PINNED.workerName || metadata.projectId !== PINNED.projectId
      || metadata.databaseName !== PINNED.databaseName || metadata.databaseId !== PINNED.databaseId
      || metadata.rateLimiterName !== PINNED.rateLimiterName
      || metadata.rateLimiterNamespaceId !== PINNED.rateLimiterNamespaceId
      || metadata.rateLimit !== PINNED.rateLimit || metadata.ratePeriod !== PINNED.ratePeriod
      || metadata.inviteBaseUrl !== PINNED.inviteBaseUrl) throw new Error(GUARD_ERROR);
  const secrets = metadata.secretBindings;
  if (!Array.isArray(secrets) || secrets.length !== 2
      || !secrets.some(item => item.name === "FIREBASE_API_KEY" && item.type === "secret_text")
      || !secrets.some(item => item.name === "STAGE_ALLOWED_UIDS" && item.type === "secret_text")
      || secrets.some(item => item.name === "STAGE_ADDITIONAL_ALLOWED_UIDS")) throw new Error(GUARD_ERROR);
  if (stable(metadata.bindings) !== stable(expectedBindings(false))) throw new Error(GUARD_ERROR);
  if (metadata.sourceHash !== PINNED.sourceHash) throw new Error(GUARD_ERROR);
  return JSON.stringify({
    workerName: metadata.workerName, projectId: metadata.projectId,
    databaseName: metadata.databaseName, databaseId: metadata.databaseId,
    rateLimiterName: metadata.rateLimiterName, rateLimiterNamespaceId: metadata.rateLimiterNamespaceId,
    rateLimit: metadata.rateLimit, ratePeriod: metadata.ratePeriod, inviteBaseUrl: metadata.inviteBaseUrl,
    sourceHash: metadata.sourceHash,
    activeVersionId: metadata.activeVersionId, latestVersionId: metadata.latestVersionId,
    versions: versions.map(item => ({ id: item?.id, number: item?.number, active: item?.active, trafficPercent: item?.trafficPercent })),
    secretBindings: [...secrets].map(item => ({ name: item.name, type: item.type })).sort((a, b) => a.name.localeCompare(b.name)),
    bindings: metadata.bindings,
  });
}

function validateCandidate(metadata, candidateId, pinnedSnapshot) {
  const parsed = JSON.parse(pinnedSnapshot);
  if (metadata?.workerName !== PINNED.workerName || metadata.projectId !== PINNED.projectId
      || metadata.databaseName !== PINNED.databaseName || metadata.databaseId !== PINNED.databaseId
      || metadata.rateLimiterName !== PINNED.rateLimiterName
      || metadata.rateLimiterNamespaceId !== PINNED.rateLimiterNamespaceId
      || metadata.rateLimit !== PINNED.rateLimit || metadata.ratePeriod !== PINNED.ratePeriod
      || metadata.inviteBaseUrl !== PINNED.inviteBaseUrl || metadata.sourceHash !== parsed.sourceHash
      || metadata.activeVersionId !== PINNED.versionId || metadata.latestVersionId !== candidateId
      || !Array.isArray(metadata.versions)) throw new Error(GUARD_ERROR);
  const pinned = metadata.versions.filter(item => item?.id === PINNED.versionId);
  const candidates = metadata.versions.filter(item => item?.id === candidateId);
  if (metadata.versions.length !== 2
      || pinned.length !== 1 || pinned[0].number !== 6 || pinned[0].active !== true || pinned[0].trafficPercent !== 100
      || candidates.length !== 1 || candidates[0].number !== 7 || candidates[0].active !== false || candidates[0].trafficPercent !== 0
      || candidates[0].sourceHash !== parsed.sourceHash) throw new Error(GUARD_ERROR);
  if (stable(metadata.bindings) !== stable(expectedBindings(true))
      || stable(candidates[0].bindings) !== stable(expectedBindings(true))) throw new Error(GUARD_ERROR);
  const expectedSecrets = [
    { name: "FIREBASE_API_KEY", type: "secret_text" },
    { name: "STAGE_ALLOWED_UIDS", type: "secret_text" },
    { name: "STAGE_ADDITIONAL_ALLOWED_UIDS", type: "secret_text" },
  ].sort((a, b) => a.name.localeCompare(b.name));
  const secrets = metadata.secretBindings;
  if (!Array.isArray(secrets) || JSON.stringify([...secrets].map(item => ({ name: item.name, type: item.type })).sort((a, b) => a.name.localeCompare(b.name))) !== JSON.stringify(expectedSecrets)) throw new Error(GUARD_ERROR);
}

/**
 * Local-only orchestration. Reads and write are not atomic; post-write failure
 * cannot undo the secret, and a write error may be ambiguous. This is no-CAS.
 */
export async function prepareStageSupplement(selectedUid, { readMetadata, writeSecretFromStdin } = {}) {
  try {
    if (!validUid(selectedUid) || typeof readMetadata !== "function" || typeof writeSecretFromStdin !== "function") throw new Error(GUARD_ERROR);
    const before = snapshot(await readMetadata());
    const immediatelyBeforeWrite = snapshot(await readMetadata());
    if (before !== immediatelyBeforeWrite) throw new Error(GUARD_ERROR);
    const candidate = await writeSecretFromStdin("STAGE_ADDITIONAL_ALLOWED_UIDS", JSON.stringify([selectedUid]));
    if (!candidate || typeof candidate.id !== "string" || !UUID.test(candidate.id) || candidate.id === PINNED.versionId) throw new Error(GUARD_ERROR);
    validateCandidate(await readMetadata(), candidate.id, before);
    return Object.freeze({ candidateVersionId: candidate.id, activated: false });
  } catch {
    throw new Error(GUARD_ERROR);
  }
}
