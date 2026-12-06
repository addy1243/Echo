import { createServer } from "node:http";
import { createRequire } from "node:module";
import { webcrypto } from "node:crypto";
import { readFile, readdir } from "node:fs/promises";
import path from "node:path";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";
import worker from "../src/worker.js";
import { stageAction, logStageRequest } from "./stage-log.mjs";

// Stage-only fixture: never forwards credentials or requests to external services.
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const temp = process.env.ECHO_CLOUDFLARE_FEASIBILITY || path.join(tmpdir(), "echo-cloudflare-feasibility");
process.env.XDG_CONFIG_HOME = path.join(temp, "xdg");
process.env.WRANGLER_SEND_METRICS = "false";
const { getPlatformProxy } = createRequire(path.join(temp, "package.json"))("wrangler");
const proxy = await getPlatformProxy({ configPath: path.join(root, "wrangler.toml"), persist: false });
const project = "echo-social-stage-test";
const env = { ...proxy.env, FIREBASE_PROJECT_ID: project, FIREBASE_API_KEY: "synthetic-only", INVITE_BASE_URL: "https://echo-social-stage-invite-72fd8f44e7d90e62.adarshpachat-personal.workers.dev/invite", IP_RATE_LIMITER: { async limit() { return { success: true }; } } };
for (const name of (await readdir(path.join(root, "migrations"))).filter(name => name.endsWith(".sql")).sort()) {
  for (const statement of (await readFile(path.join(root, "migrations", name), "utf8")).split(";").filter(s => s.trim())) await env.DB.prepare(statement).run();
}
const key = await webcrypto.subtle.generateKey({ name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" }, true, ["sign", "verify"]);
const jwk = await webcrypto.subtle.exportKey("jwk", key.publicKey);
jwk.kid = "synthetic-stage-key";
const accounts = new Map(["stage-alice", "stage-bob"].map(uid => [uid, { localId: uid, emailVerified: true, providerUserInfo: [{ providerId: "google.com" }] }]));
const b64 = value => Buffer.from(value).toString("base64url");
async function mint(uid) {
  const now = Math.floor(Date.now() / 1000);
  const input = `${b64(JSON.stringify({ alg: "RS256", kid: jwk.kid, typ: "JWT" }))}.${b64(JSON.stringify({ aud: project, iss: `https://securetoken.google.com/${project}`, sub: uid, auth_time: now, iat: now, exp: now + 3600, email_verified: true, firebase: { sign_in_provider: "google.com" } }))}`;
  return `${input}.${b64(await webcrypto.subtle.sign("RSASSA-PKCS1-v1_5", key.privateKey, new TextEncoder().encode(input)))}`;
}
globalThis.fetch = async (input, init = {}) => {
  const url = new URL(String(input));
  if (url.href === "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com") return Response.json({ keys: [jwk] });
  if (url.origin === "https://identitytoolkit.googleapis.com" && url.pathname === "/v1/accounts:lookup" && url.searchParams.get("key") === "synthetic-only") {
    const token = JSON.parse(init.body || "{}").idToken;
    const uid = JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString("utf8")).sub;
    return accounts.has(uid) ? Response.json({ users: [accounts.get(uid)] }) : new Response("", { status: 400 });
  }
  throw new Error("Stage server forbids outbound requests");
};
const logFile = process.env.ECHO_STAGE_LOG || path.join(tmpdir(), "echo-social-stage-actions.log");
const server = createServer(async (req, res) => {
  const start = Date.now(), action = stageAction(req.method, req.url);
  res.on("finish", () => logStageRequest(logFile, action, res.statusCode, Date.now() - start));
  try {
    const marker = req.headers.authorization?.match(/^Bearer (stage-alice|stage-bob)$/)?.[1];
    if (!marker || req.headers.origin || req.headers.host !== "127.0.0.1:18799") { res.writeHead(403).end(); return; }
    const chunks = []; let size = 0;
    for await (const chunk of req) { size += chunk.length; if (size > 8192) { res.writeHead(413).end(); return; } chunks.push(chunk); }
    const headers = new Headers({ authorization: `Bearer ${await mint(marker)}`, "cf-connecting-ip": "127.0.0.1" });
    if (req.headers["content-type"]) headers.set("content-type", req.headers["content-type"]);
    const method = req.method || "GET";
    const response = await worker.fetch(new Request(`http://127.0.0.1:18799${req.url}`, { method, headers, ...(["GET", "HEAD"].includes(method) ? {} : { body: Buffer.concat(chunks) }) }), env);
    res.writeHead(response.status, { "content-type": response.headers.get("content-type") || "application/json", "cache-control": "no-store" });
    res.end(Buffer.from(await response.arrayBuffer()));
  } catch { if (!res.headersSent) res.writeHead(500); res.end(); }
});
server.listen(18799, "127.0.0.1", () => console.log("Stage social fixture listening on 127.0.0.1:18799; synthetic accounts only; action log enabled"));
async function shutdown() { server.close(); await proxy.dispose(); }
process.on("SIGINT", shutdown);
process.on("SIGTERM", shutdown);
