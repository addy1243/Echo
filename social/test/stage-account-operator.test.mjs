import test from "node:test";
import assert from "node:assert/strict";
import { EventEmitter } from "node:events";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { PassThrough, Readable, Writable } from "node:stream";
import { getGcloudAccessToken, makeStageLookup, runStageLookupFromStdin } from "./stage-account-operator.mjs";

const email = "stage-owner@example.test";
const uid = "synthetic-uid-only-in-memory";
const token = "synthetic-access-token-with-safe-length";
const valid = { users: [{ localId: uid, email, emailVerified: true, disabled: false, providerUserInfo: [{ providerId: "google.com", email }] }] };

test("uses one fixed isolated-project lookup and keeps the UID out of returned UI text", async () => {
  const calls = [];
  const lookup = makeStageLookup({
    tokenProvider: async () => token,
    fetchImpl: async (url, options) => {
      calls.push({ url, options });
      return Response.json(valid);
    },
  });
  const result = await lookup(email);
  assert.deepEqual(result, { uid });
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://identitytoolkit.googleapis.com/v1/projects/echo-social-test-261113/accounts:lookup");
  assert.equal(calls[0].options.method, "POST");
  assert.equal(calls[0].options.redirect, "error");
  assert.deepEqual(JSON.parse(calls[0].options.body), { email: [email] });
  assert.equal(calls[0].options.headers.authorization, `Bearer ${token}`);
  assert.equal(calls[0].options.headers["x-goog-user-project"], "echo-social-test-261113");
  assert.doesNotMatch(calls[0].options.headers["x-goog-user-project"], new RegExp(`${email}|${uid}|${token}`));
  assert.match(calls[0].options.signal.constructor.name, /AbortSignal/);
  assert.doesNotMatch(JSON.stringify(result), /email|access-token/);
});

test("rejects invalid response shapes and oversized response bodies with sanitized errors", async () => {
  for (const body of [{ users: [] }, { users: [valid.users[0], valid.users[0]] }, { users: [{ ...valid.users[0], emailVerified: false }] }, {}]) {
    await assert.rejects(makeStageLookup({ tokenProvider: async () => token, fetchImpl: async () => Response.json(body) })(email), e => e.message === "stage_identity_state_failed");
  }
  const oversized = new Response(new ReadableStream({ start(controller) { controller.enqueue(new Uint8Array(65_537)); controller.close(); } }));
  await assert.rejects(makeStageLookup({ tokenProvider: async () => token, fetchImpl: async () => oversized })(email), e => e.message === "stage_transport_failed");
});

test("sanitizes transport, token, and malformed email failures and makes no lookup for invalid email", async () => {
  let fetches = 0;
  const lookup = makeStageLookup({ tokenProvider: async () => { throw new Error(`private ${email}`); }, fetchImpl: async () => { fetches++; } });
  await assert.rejects(lookup(email), e => e.message === "stage_config_failed");
  const noToken = makeStageLookup({ tokenProvider: async () => token, fetchImpl: async () => { fetches++; throw new Error(`private ${uid}`); } });
  await assert.rejects(noToken("user@aspora.com"), e => e.message === "stage_config_failed");
  assert.equal(fetches, 0);
});

test("stdin runner prints only a generic status and passes no identity to output", async () => {
  let written = "";
  const output = new Writable({ write(chunk, encoding, done) { written += chunk.toString(); done(); } });
  const ok = await runStageLookupFromStdin({
    input: Readable.from([`${email}\n`]), output, tokenProvider: async () => token,
    fetchImpl: async () => Response.json(valid),
  });
  assert.equal(ok, true);
  assert.equal(written, "OK\n");
  assert.doesNotMatch(written, new RegExp(`${email}|${uid}|${token}`));
  written = "";
  const fail = await runStageLookupFromStdin({ input: Readable.from([`${email}\n`]), output, tokenProvider: async () => { throw new Error(email); }, fetchImpl: async () => assert.fail("network must not be called") });
  assert.equal(fail, false);
  assert.equal(written, "FAIL_CONFIG\n");
});

test("reports only fixed auth, transport, identity-state, and configuration classes", async () => {
  const run = async ({ status = 200, body = valid, tokenProvider = async () => token, fetchImpl } = {}) => {
    let written = "";
    const output = new Writable({ write(chunk, _encoding, done) { written += chunk.toString(); done(); } });
    await runStageLookupFromStdin({
      input: Readable.from([`${email}\n`]), output, tokenProvider,
      fetchImpl: fetchImpl ?? (async () => status === 200 ? Response.json(body) : new Response("private synthetic response", { status })),
    });
    return written;
  };
  assert.equal(await run({ status: 403 }), "FAIL_AUTH\n");
  assert.equal(await run({ status: 503 }), "FAIL_TRANSPORT\n");
  assert.equal(await run({ body: { users: [{ ...valid.users[0], disabled: true }] } }), "FAIL_IDENTITY_STATE\n");
  assert.equal(await run({ tokenProvider: async () => { throw new Error(`private ${email}`); } }), "FAIL_CONFIG\n");
});

test("Windows-path CLI entrypoint runs under a real Node subprocess without invoking gcloud for invalid input", () => {
  const script = fileURLToPath(new URL("./stage-account-operator.mjs", import.meta.url));
  const child = spawnSync(process.execPath, [script, "--stdin"], { input: "not-an-email\n", encoding: "utf8", timeout: 5_000 });
  assert.equal(child.error, undefined);
  assert.equal(child.status, 1);
  assert.equal(child.stdout, "FAIL_CONFIG\n");
  assert.equal(child.stderr, "");
});

test("gcloud token is requested through the child pipe, stderr is ignored, and timeout is sanitized", async () => {
  let invocation;
  const fakeSpawn = (file, args, options) => {
    invocation = { file, args, options };
    const child = new EventEmitter();
    child.stdout = new PassThrough();
    child.stderr = new PassThrough();
    child.kill = () => { queueMicrotask(() => child.emit("close", null)); };
    queueMicrotask(() => { child.stdout.end(token); child.stderr.end(`sensitive ${email}`); child.emit("close", 0); });
    return child;
  };
  assert.equal(await getGcloudAccessToken({ spawnImpl: fakeSpawn }), token);
  assert.equal(invocation.file, "cmd.exe");
  assert.deepEqual(invocation.args, ["/d", "/s", "/c", "gcloud.cmd auth print-access-token"]);
  assert.equal(invocation.options.stdio[0], "ignore");
  assert.equal(invocation.options.windowsHide, true);

  const hangingSpawn = (_file, _args, _options) => {
    const child = new EventEmitter();
    child.stdout = new PassThrough();
    child.stderr = new PassThrough();
    child.kill = () => { child.emit("close", null); };
    return child;
  };
  await assert.rejects(getGcloudAccessToken({ spawnImpl: hangingSpawn, timeoutMs: 5 }), e => e.message === "stage_operator_unavailable");
});
