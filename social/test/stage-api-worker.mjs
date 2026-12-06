import worker from "../src/worker.js";

// The Stage deployment must never accept credentials from another Firebase project.
export default { fetch(request, env, context) {
  if (env.FIREBASE_PROJECT_ID !== "echo-social-test-261113") {
    return Response.json({error:{code:"identity_unavailable",message:"identity unavailable"}}, {status:503,headers:{"cache-control":"no-store"}});
  }
  return worker.fetch(request, env, context);
} };
