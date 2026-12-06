const securityHeaders = {
  "cache-control": "no-store",
  "content-security-policy": "default-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'",
  "referrer-policy": "no-referrer",
  "x-content-type-options": "nosniff",
  "x-robots-tag": "noindex, nofollow",
};

// Stage-only static landing: invite tokens stay in the URL fragment on the device.
export default {
  fetch(request, env) {
    const url = new URL(request.url);
    if (request.method !== "GET" && request.method !== "HEAD") return new Response(null, { status: 405, headers: { ...securityHeaders, allow: "GET, HEAD" } });
    if (url.pathname === "/.well-known/assetlinks.json") {
      const cert = env.STAGE_CERT_SHA256 || "";
      if (!/^(?:[0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(cert)) return new Response(null, { status: 503, headers: securityHeaders });
      return new Response(request.method === "HEAD" ? null : JSON.stringify([{ relation: ["delegate_permission/common.handle_all_urls"], target: { namespace: "android_app", package_name: "dev.echo.music.stage", sha256_cert_fingerprints: [cert] } }]), { headers: { ...securityHeaders, "content-type": "application/json; charset=utf-8" } });
    }
    if (url.pathname === "/invite") return new Response(request.method === "HEAD" ? null : "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><title>Echo Stage invite</title><h1>Echo Stage invite</h1><p>Copy the full address into Friends in Echo Stage. This is a test link.</p></html>", { headers: { ...securityHeaders, "content-type": "text/html; charset=utf-8" } });
    return new Response(null, { status: 404, headers: securityHeaders });
  },
};
