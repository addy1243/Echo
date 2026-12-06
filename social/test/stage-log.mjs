import { appendFileSync } from "node:fs";

// Never include request paths or payloads: path segments can contain names or tokens.
export function stageAction(method, rawUrl) {
  let path;
  try { path = new URL(rawUrl, "http://localhost").pathname; } catch { return "unknown"; }
  if (path === "/v1/me") return method === "GET" ? "load_profile" : method === "PUT" ? "save_profile" : "unknown";
  if (path === "/v1/me/social" && method === "DELETE") return "delete_profile";
  if (/^\/v1\/users\/[^/]+$/.test(path) && method === "GET") return "lookup";
  if (path === "/v1/friends" && method === "GET") return "load_friends";
  if (/^\/v1\/friends\/[^/]+$/.test(path) && method === "DELETE") return "remove_friend";
  if (path === "/v1/requests") return method === "GET" ? "load_requests" : method === "POST" ? "send_request" : "unknown";
  const request = path.match(/^\/v1\/requests\/[^/]+\/(accept|decline|cancel)$/);
  if (request && method === "POST") return `${request[1]}_request`;
  if (path === "/v1/blocks" && method === "GET") return "load_blocks";
  if (/^\/v1\/blocks\/[^/]+$/.test(path)) return method === "PUT" ? "block" : method === "DELETE" ? "unblock" : "unknown";
  if (path === "/v1/invites" && method === "POST") return "create_invite";
  if (path === "/v1/invites/redeem" && method === "POST") return "redeem_invite";
  return "unknown";
}
export function logStageRequest(file, action, status, elapsedMs) {
  const line = `${new Date().toISOString()} action=${action} status=${status} duration_ms=${elapsedMs}\n`;
  try { appendFileSync(file, line, { encoding: "utf8", mode: 0o600 }); }
  catch { console.error("Stage action log could not be written"); }
  process.stdout.write(line);
}
