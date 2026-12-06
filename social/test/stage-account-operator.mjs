import { spawn } from "node:child_process";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";
import { prepareStageAccount } from "./prepare-stage-account.mjs";

const PROJECT_ID = "echo-social-test-261113";
const LOOKUP_URL = `https://identitytoolkit.googleapis.com/v1/projects/${PROJECT_ID}/accounts:lookup`;
const MAX_RESPONSE_BYTES = 64 * 1024;

function safeError(code) { return Object.assign(new Error(code), { code }); }

export function makeStageLookup({ tokenProvider, fetchImpl = fetch }) {
  if (typeof tokenProvider !== "function") throw safeError("stage_config_failed");
  return email => prepareStageAccount(email, async exactEmails => {
    if (exactEmails.length !== 1 || exactEmails[0] !== email || email.length >= 256) throw safeError("stage_config_failed");
      let token;
      try { token = await tokenProvider(); } catch { throw safeError("stage_config_failed"); }
      if (typeof token !== "string" || token.length < 20 || token.length > 16_384 || /\s/.test(token)) throw safeError("stage_config_failed");
    let response;
    try {
      response = await fetchImpl(LOOKUP_URL, {
        method: "POST",
        redirect: "error",
        signal: AbortSignal.timeout(10_000),
        headers: {
          authorization: `Bearer ${token}`,
          "content-type": "application/json",
          "x-goog-user-project": PROJECT_ID,
        },
        body: JSON.stringify({ email: exactEmails }),
      });
    } catch { throw safeError("stage_transport_failed"); }
    if (!response.ok) throw safeError(response.status === 401 || response.status === 403 ? "stage_auth_failed" : "stage_transport_failed");
    return await readBoundedJson(response, MAX_RESPONSE_BYTES);
  }).catch(error => {
    const code = ["stage_auth_failed", "stage_transport_failed", "stage_config_failed"].includes(error?.message)
      ? error.message
      : ["stage_account_lookup_not_unique", "stage_account_state_invalid", "stage_account_google_identity_invalid"].includes(error?.message)
        ? "stage_identity_state_failed"
        : ["stage_account_email_not_permitted", "stage_account_lookup_unavailable", "stage_operator_unavailable", "bad_input"].includes(error?.message)
          ? "stage_config_failed" : "stage_transport_failed";
    throw safeError(code);
  });
}

async function readBoundedJson(response, maxBytes) {
  if (!response.body) throw safeError("stage_transport_failed");
  const reader = response.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel();
        throw safeError("stage_transport_failed");
      }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  try {
    const bytes = new Uint8Array(total);
    let offset = 0;
    for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
    return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes));
  } catch { throw safeError("stage_transport_failed"); }
}

export function getGcloudAccessToken({ executable = "cmd.exe", spawnImpl = spawn, timeoutMs = 20_000 } = {}) {
  return new Promise((resolve, reject) => {
    let stdout = "";
    let failed = false;
    let child;
    try {
      // Fixed cmd.exe command: no user-controlled value reaches the shell command line.
      child = spawnImpl(executable, ["/d", "/s", "/c", "gcloud.cmd auth print-access-token"], { stdio: ["ignore", "pipe", "pipe"], windowsHide: true });
    } catch { reject(safeError("stage_operator_unavailable")); return; }
    child.stdout.setEncoding("utf8");
    child.stderr.resume(); // Drain and discard all diagnostic text.
    const timer = setTimeout(() => { failed = true; child.kill(); }, timeoutMs);
    child.stdout.on("data", chunk => {
      if (stdout.length + chunk.length > 16_384) { failed = true; child.kill(); }
      else stdout += chunk;
    });
    child.on("error", () => { failed = true; });
    child.on("close", code => {
      clearTimeout(timer);
      const token = stdout.trim();
      stdout = "";
      if (failed || code !== 0 || token.length < 20 || /\s/.test(token)) reject(safeError("stage_operator_unavailable"));
      else resolve(token);
    });
  });
}

export function currentOperatorFileUrl(path = process.argv[1]) {
  return path ? pathToFileURL(resolve(path)).href : "";
}

export async function runStageLookupFromStdin({ input, output, tokenProvider, fetchImpl = fetch }) {
  let raw = "";
  try {
    for await (const chunk of input) {
      raw += chunk.toString("utf8");
      if (raw.length > 512) throw safeError("bad_input");
    }
    const email = raw.replace(/\r?\n$/, "");
    await makeStageLookup({ tokenProvider, fetchImpl })(email);
    output.write("OK\n");
    return true;
  } catch (error) {
    const status = {
      stage_auth_failed: "FAIL_AUTH",
      stage_transport_failed: "FAIL_TRANSPORT",
      stage_identity_state_failed: "FAIL_IDENTITY_STATE",
      stage_config_failed: "FAIL_CONFIG",
    }[error?.message] ?? "FAIL_CONFIG";
    output.write(`${status}\n`);
    return false;
  } finally { raw = ""; }
}

if (process.argv[1] && import.meta.url === currentOperatorFileUrl() && process.argv[2] === "--stdin") {
  const succeeded = await runStageLookupFromStdin({ input: process.stdin, output: process.stdout, tokenProvider: getGcloudAccessToken });
  process.exitCode = succeeded ? 0 : 1;
}
