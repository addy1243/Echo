// Local Wrangler entry point only. Never contact GitHub or accept report data.
import { githubResult } from '../firebase/functions/protocol.mjs';
export { Reports } from './worker.mjs';

export default {
  async fetch() {
    let calls = 0;
    const original = globalThis.fetch;
    try {
      globalThis.fetch = async (url, options) => {
        // Node's fetch mock alone cannot detect incompatible workerd redirect modes.
        const request = new Request(url, options);
        if (request.redirect !== 'error' || request.method !== 'POST') throw Error();
        calls++;
        return Response.json({number:42}, {status:201});
      };
      const result = await githubResult('local-test-only', {signature:'test', example:'test', issue:null, hits:1});
      return new Response(null, {status: calls === 1 && result.number === 42 ? 204 : 500});
    } finally {
      globalThis.fetch = original;
    }
  }
};
