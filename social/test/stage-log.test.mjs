import { test } from "node:test";
import { strict as assert } from "node:assert";
import { stageAction } from "./stage-log.mjs";

test("stage logs classify actions without exposing dynamic names or tokens", () => {
  assert.equal(stageAction("GET", "/v1/users/private-name?token=secret"), "lookup");
  assert.equal(stageAction("POST", "/v1/requests/private-id/accept"), "accept_request");
  assert.equal(stageAction("DELETE", "/v1/blocks/private-id"), "unblock");
  assert.equal(stageAction("POST", "/v1/invites/redeem"), "redeem_invite");
  assert.equal(stageAction("GET", "/unknown/private-name"), "unknown");
});
