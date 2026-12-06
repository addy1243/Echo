const blockedDomains = ["aspora.com", "nirmauni.ac.in"];

function isPermittedEmail(email) {
  if (typeof email !== "string" || email.length < 3 || email.length > 320 || email !== email.trim() || /\s/.test(email)) return false;
  const parts = email.split("@");
  if (parts.length !== 2) return false;
  const [local, rawDomain] = parts;
  if (!/^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+$/.test(local) || local.startsWith(".") || local.endsWith(".") || local.includes("..")) return false;
  const domain = rawDomain.toLowerCase();
  const labels = domain.split(".");
  if (labels.length < 2 || labels.some(label => !/^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$/.test(label))) return false;
  return !blockedDomains.some(blocked => domain === blocked || domain.endsWith(`.${blocked}`));
}

/**
 * Validates one privately selected account using an injected Firebase Admin lookup.
 * The transport receives one email in one request; identifiers stay only in the returned value.
 */
export async function prepareStageAccount(selectedEmail, lookup) {
  if (!isPermittedEmail(selectedEmail)) throw new Error("stage_account_email_not_permitted");
  if (typeof lookup !== "function") throw new Error("stage_account_lookup_unavailable");

  let response;
  try {
    response = await lookup([selectedEmail]);
  } catch (error) {
    // Do not propagate transport messages that might contain request or account data.
    const safeCodes = new Set(["stage_auth_failed", "stage_transport_failed", "stage_config_failed", "stage_operator_unavailable"]);
    throw new Error(safeCodes.has(error?.message) ? error.message : "stage_account_lookup_failed");
  }
  const users = response?.users;
  if (!Array.isArray(users) || users.length !== 1) throw new Error("stage_account_lookup_not_unique");

  const [user] = users;
  // Firebase may omit disabled when the account is enabled; only an explicit true blocks it.
  if (user?.email !== selectedEmail || user.emailVerified !== true || user.disabled === true || (user.disabled !== undefined && user.disabled !== false)) {
    throw new Error("stage_account_state_invalid");
  }
  const googleAccounts = Array.isArray(user.providerUserInfo)
    ? user.providerUserInfo.filter(provider => provider?.providerId === "google.com")
    : [];
  if (!googleAccounts.some(provider => provider.email === selectedEmail) || typeof user.localId !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(user.localId)) {
    throw new Error("stage_account_google_identity_invalid");
  }
  return Object.freeze({ uid: user.localId });
}
