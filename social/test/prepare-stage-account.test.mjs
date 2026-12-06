import test from "node:test";
import assert from "node:assert/strict";
import { prepareStageAccount } from "./prepare-stage-account.mjs";

const selected = "stage-owner@example.test";
const validUser = (email = selected) => ({
  localId: "synthetic-uid",
  email,
  emailVerified: true,
  disabled: false,
  providerUserInfo: [{ providerId: "google.com", email }],
});

test("performs one exact single-email lookup and returns only the in-memory UID", async () => {
  const calls = [];
  const result = await prepareStageAccount(selected, async emails => {
    calls.push(emails);
    return { users: [validUser()] };
  });
  assert.deepEqual(calls, [[selected]]);
  assert.deepEqual(result, { uid: "synthetic-uid" });
  assert.equal(Object.keys(result).join(","), "uid");
});

test("accepts Firebase enabled-account responses with omitted disabled and rejects explicit disabled", async () => {
  const { disabled: _omitted, ...withoutDisabled } = validUser();
  assert.deepEqual(await prepareStageAccount(selected, async () => ({ users: [withoutDisabled] })), { uid: "synthetic-uid" });
  await assert.rejects(prepareStageAccount(selected, async () => ({ users: [{ ...withoutDisabled, disabled: true }] })));
  await assert.rejects(prepareStageAccount(selected, async () => ({ users: [{ ...withoutDisabled, disabled: "false" }] })));
});

test("rejects malformed and excluded email domains before lookup", async () => {
  let calls = 0;
  const lookup = async () => { calls += 1; return { users: [] }; };
  for (const email of ["x", " a@example.test", "a..b@example.test", "a@@example.test", "user@aspora.com", "user@sub.aspora.com", "user@AspOrA.com", "user@sub.AspOrA.com", "user@nirmauni.ac.in", "user@sub.nirmauni.ac.in"]) {
    await assert.rejects(prepareStageAccount(email, lookup));
  }
  assert.deepEqual(await prepareStageAccount("user@notaspora.com", async () => ({ users: [validUser("user@notaspora.com")] })), { uid: "synthetic-uid" });
  assert.equal(calls, 0);
});

test("rejects non-unique, wrong, unverified, disabled, or non-Google-linked responses", async () => {
  const variants = [
    { users: [] },
    { users: [validUser(), validUser()] },
    { users: [{ ...validUser(), email: "other@example.test" }] },
    { users: [{ ...validUser(), emailVerified: false }] },
    { users: [{ ...validUser(), disabled: true }] },
    { users: [{ ...validUser(), providerUserInfo: [{ providerId: "google.com", email: "other@example.test" }] }] },
    { users: [{ ...validUser(), providerUserInfo: [{ providerId: "password", email: selected }] }] },
    {},
    undefined,
    { users: [{ ...validUser(), localId: "" }] },
    { users: [{ ...validUser(), localId: "bad\u0000uid" }] },
    { users: [{ ...validUser(), localId: "u".repeat(129) }] },
  ];
  for (const response of variants) await assert.rejects(prepareStageAccount(selected, async () => response));
});

test("does not expose a failed lookup transport message", async () => {
  await assert.rejects(
    prepareStageAccount(selected, async () => { throw new Error("sensitive synthetic transport detail"); }),
    error => error.message === "stage_account_lookup_failed",
  );
});
