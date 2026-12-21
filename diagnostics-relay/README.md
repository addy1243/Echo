# Optional Echo diagnostics relay

**Cloudflare Workers Free: deployed, publisher secret configured.** The [Firebase alternative](firebase/README.md) requires Blaze for deployment and is inactive. The Worker imports shared JavaScript validation and source generation from that directory but requires no Firebase account, runtime or billing. Keep app builds disconnected until live GitHub delivery is verified. HTTP 202 alone does not prove GitHub write access.

## Cloudflare Workers Free

Use **one** implementation. `cloudflare/` is the serverless alternative to the Python service below. Use a Workers Free account with SQLite-backed Durable Objects, not a paid plan. Free quotas are shared and may interrupt reporting. Do not enable billing or switch plans automatically.

1. In `cloudflare/` with Node 24+, run `node generate.mjs`, `node --test relay.test.mjs` and `npx wrangler@4.176.0 deploy --dry-run`. The build regenerates the allowed source names from tracked Kotlin files. Do not deploy from a partial or unreviewed checkout.
2. Sign in with `npx wrangler login`, verify the intended account and free plan, and check for an existing `echo-diagnostics` Worker before deploying. Check the provider's edge logging and privacy settings separately. Worker observability is disabled; the edge still sees request IP addresses.
3. After approval, deploy with `npx wrangler deploy`. The Worker returns 503 for valid requests until `ECHO_ISSUES_TOKEN` is configured via the encrypted Worker secret prompt. Use a repository-scoped Issues-only credential as below, never the developer's `gh` login. Never put credentials in a build variable or command argument. Follow repository secret custody rules.
4. Verify the deployed HTTPS endpoint rejects malformed events and accepts a controlled report. Confirm its exact public issue, grouping and later update before shipping. Cron checks every 15 minutes; limits below apply plus a global 10,000 accepted reports/day. An ambiguous creation is held for manual reconciliation, not retried blindly.
5. Only after approval, set the non-secret Actions variable `ECHO_DIAGNOSTICS_ENDPOINT` to the verified `https://<worker-host>/v1/errors` URL for Android and Windows production workflows. Omission disables the feature. Stage stays isolated. A new endpoint requires fresh consent and must not inherit pending reports.

### Android device context (deployed schema 2; clients not enabled)

Keep the compatible Worker in place before shipping: an older relay rejects schema 2 with HTTP 400 and the client discards rejected reports. Keep `/v1/errors` and existing issue mappings. Schema 1 remains supported for Windows and older Android clients. The standalone Python alternative is legacy schema 1 only. Recheck generated source lists against the final tracked client tree before rollout.

The operator-submitted Stage fixture uses version `0.0.0` and code `-90003`; the Worker adds a fixed synthetic label. This is not an authenticated origin or a Stage app upload. Do not replay it. Check [#11](https://github.com/addy1243/Echo/issues/11) after the normal 24-hour refresh cooldown.

Android schema 2 appends manufacturer, model, system RAM range (under 4 GiB, 4 to under 8 GiB, 8 GiB or more), and Echo’s battery optimization exemption. Unrecognized hardware becomes OTHER; unavailable readings become UNKNOWN. Rare combinations could be recognizable in public examples. Never use hardware for grouping or user counts. New consent is required even at the same URL.

Run `./gradlew :core:test` from the project root, then `node generate.mjs && node --test relay.test.mjs client-contract.test.mjs` in `diagnostics-relay/cloudflare`. The generated pairs must exactly match the Kotlin catalog. Review each addition as public data and retain the literal map format.

### Local HTTPS check

Run `npx wrangler@4.176.0 dev runtime-check.mjs --config wrangler.toml --local --ip 127.0.0.1 --port 18793` from `cloudflare/` and GET `http://127.0.0.1:18793/`. Expect 204. This local-only entry point constructs the real publisher request in workerd with a mock transport. Never deploy the test entry point. Keep `fetch_redirect_error` with the pinned compatibility date: without it, `redirect: 'error'` fails before sending. Do not enable redirect following for authenticated requests.

Run `./gradlew :core:test --rerun-tasks` from the root, then `node generate.mjs && node --test relay.test.mjs client-contract.test.mjs` in `cloudflare/`. This compares the packaged client source list to the relay list and parses both Kotlin-generated HTTP bodies. Generate from the same revision as the clients. Regenerate before releases. A missing client list suppresses locations rather than allowing arbitrary file names.

In `cloudflare/` use `npx wrangler@4.176.0 dev --local --ip 127.0.0.1 --port 18787 --local-protocol https --persist-to "$(mktemp -d)" --var ECHO_ISSUES_TOKEN:local-test-only` with no real secrets. POST each generated `../../core/build/diagnostics-contract/{android,windows}.txt` as binary `text/plain` to `https://127.0.0.1:18787/v1/errors` trusting the local test certificate only. Expect 202, malformed or Origin-bearing requests 400, valid submission 61 within a minute 429. Stop the server; never trigger the live publisher during this check. Node tests mock GitHub.

### Cost and abuse limits

Check [Workers limits](https://developers.cloudflare.com/workers/platform/limits/) and [SQLite Durable Object pricing](https://developers.cloudflare.com/durable-objects/platform/pricing/) before use. Free includes 100,000 Worker requests/day, 10 ms CPU per request and five Cron triggers per account. Durable Objects have separate limits including 100,000 requests, 13,000 GB-s, 5 million row reads and 100,000 row writes per day. Use the included workers.dev hostname. No automatic paid fallback. Invalid requests still consume compute, and anonymous clients can forge or replay valid events and starve legitimate traffic. Expect dropped or delayed reports if quotas are exhausted. Local latency does not prove production CPU use.

## Self-hosted Python alternative

One small, single-process service; Python 3.11+ with SQLite, Git, and a trusted Echo checkout. No pip packages. From `diagnostics-relay/`, run `python3 -B -m unittest -v` (loopback, temporary SQLite, mocked GitHub only).

1. Use an isolated non-root user, read-only verified checkout including Git metadata, and a private persistent state directory (0700) outside the checkout. At startup `git ls-files` builds the frame allowlist from tracked `src/main` Kotlin files. Refresh the checkout and restart when shipping new sources. Unknown files reject the entire report.
2. Set `ECHO_RELAY_DB` to an absolute SQLite filename in that directory. Back it up securely; losing the mapping can duplicate issues. Inject `ECHO_ISSUES_TOKEN` through the service manager's secret store, never through the app, command line, source or logs. Use an expiring fine-grained bot token restricted to **addy1243/Echo**, Issues read/write only (plus required metadata). Confirm Issues are enabled and public. The destination is fixed; no redirects or configured proxy for outbound requests. Restrict egress to GitHub API HTTPS and necessary DNS. Disable core dumps, tracing and request capture.
3. Supervise **one** `python3 -IB /absolute/path/to/diagnostics-relay/relay.py` instance. Do not share the DB between instances. The listener is `127.0.0.1:8787` only; isolate it from untrusted local processes. Never expose Python's HTTP server directly.
4. Put a buffering TLS reverse proxy on the same host. Expose only exact `POST https://<host>/v1/errors` (no query, no redirects, reject plaintext). Bound concurrency, header size, timeouts and global request rate at the edge. Cap the body at 1024 bytes; reject ambiguous framing and compression. Forward a single Content-Length and text/plain Content-Type, not credentials, forwarding headers, cookies or client IP. Disable access/error logs, body spooling, analytics and IP retention at **every** layer including hosting/CDN. Do not retry POST automatically. Configure the app endpoint only after proxy and privacy checks.

## Delivery and maintenance

On the first Durable Object startup after the status update, SQLite adds nullable `reports.outcome`. Inspect `SELECT hits, published, issue, due, outcome FROM reports WHERE signature = 'android UI ArithmeticException'` in Data Studio (`echo-v1`). NULL means no recorded attempt under this version, not success. `reserved` marks a started attempt, not proof that GitHub received it. Outcomes are `published`, `configuration`, `transport`, `timeout`, `invalid_response` or `http_<status>`. Do not reset `issue=-1` based on this field alone. No response body or exception message is stored.

The Worker clears examples on the first working scheduled sweep after a fixed 30-day window starting with the first example in each batch. New hits do not extend that window. An expired batch is also discarded on the next report for that group. Counts and issue mappings remain. This does not remove provider backups or public GitHub history. A disabled scheduler or missing secret delays cleanup.

The Worker signals a generic scheduled failure on missing configuration or publication failure. A GitHub 401, 403 or 429 permits a later create attempt after the six-hour cooldown. Network errors, unexpected statuses and malformed success responses are ambiguous: check GitHub manually instead of resending.

`202` means stored, not published. `429` or `5xx` means retry later. Python limits attempts and the Worker limits accepted submissions to 60 per minute globally without visitor identifiers. A sender can exhaust that budget or falsify reports; counts are submissions, not distinct users. Only validated structured fields are rendered. SQLite retains counters, the five most recent distinct examples, issue mapping and scheduling state, not raw requests or addresses. Platform + area + first exception bounds storage to 672 groups. Different codes/locations can share a group.

Python checks for pending work every 30 seconds; the Worker checks every 15 minutes. Persistent spacing: one write attempt per 15 minutes globally, one create per six hours, one refresh per group per day if changed. Edits replace the **entire issue body**, never add comments or reopen issues. Keep human notes in comments. Public issue history remains after opt-out.

Check `SELECT signature, hits, published, issue FROM reports WHERE hits > published AND example != ''` locally for backlog. NULL means pending creation. An ambiguous create stays at `issue = -1` to avoid replay. Stop the publisher, resolve credentials/connectivity, and check GitHub for the exact `[Diagnostics] <signature>` bot issue. For that row only, set `issue` to its verified positive number, or to NULL only if certain none was created; never map an unrelated issue. Failed edits remain pending for the next daily attempt. Do not reset the DB to recover from an outage.
