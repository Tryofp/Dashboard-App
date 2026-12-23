import assert from "node:assert/strict";

const BASE = "https://tryo-api-staging.yogafajar723.workers.dev";
const INVALID_KEY = "staging-smoke-invalid-key";

async function request(path, options = {}) {
  const response = await fetch(BASE + path, {
    redirect: "manual",
    signal: AbortSignal.timeout(25000),
    ...options
  });
  const text = await response.text();
  let body;
  try {
    body = text ? JSON.parse(text) : {};
  } catch {
    throw new Error(path + " returned non-JSON HTTP " + response.status);
  }
  return { response, body };
}

async function post(data) {
  return request("/", {
    method: "POST",
    headers: {
      "content-type": "application/json; charset=utf-8",
      accept: "application/json"
    },
    body: JSON.stringify(data)
  });
}

function expectStatus(label, actual, expected, body) {
  assert.equal(
    actual,
    expected,
    label + " expected HTTP " + expected + ", got " + actual + ": " +
      JSON.stringify(body).slice(0, 300)
  );
  console.log("PASS " + label + " (HTTP " + actual + ")");
}

const health = await request("/__staging/health");
expectStatus("Worker health", health.response.status, 200, health.body);
assert.equal(health.body.status, "success");
assert.equal(health.body.service, "tryo-api-staging");
assert.equal(health.body.productionCutover, false);

const maps = await request(
  "/__staging/waypoint-routes?limit=1&policy=collaborative-map-v2"
);
expectStatus("Map Saved read-only / Firestore", maps.response.status, 200, maps.body);
assert.equal(maps.body.status, "success");
assert.ok(Array.isArray(maps.body.routes), "Map Saved response must contain routes[]");

for (const [label, payload] of [
  ["DashboardAuth rejects invalid key", { Type: "DashboardAuth", Key: INVALID_KEY }],
  ["DashboardLogs rejects invalid key", { Type: "DashboardLogs", Key: INVALID_KEY, Tab: "tracker", Offset: 0, Limit: 1 }],
  ["Firestore usage rejects invalid key", { Type: "DashboardFirestoreUsage", Key: INVALID_KEY }],
  ["Donghua list rejects invalid key", { Type: "DashboardDonghuaList", Key: INVALID_KEY, ProgressType: "all" }]
]) {
  const result = await post(payload);
  expectStatus(label, result.response.status, 401, result.body);
  assert.equal(result.body.status, "error");
}

const invalidFcm = await post({
  Type: "FcmRegister",
  Token: "smoke-test-invalid-token",
  Platform: "android",
  AppVersion: "smoke-test"
});
expectStatus("FCM rejects malformed token without writing", invalidFcm.response.status, 400, invalidFcm.body);
assert.equal(invalidFcm.body.status, "error");

const modulesResponse = await fetch(
  "https://raw.githubusercontent.com/Tryofp/Dashboard-App/dashboard-v2/remote/modules.json",
  { signal: AbortSignal.timeout(20000), cache: "no-store" }
);
assert.equal(modulesResponse.status, 200, "Remote module manifest must be reachable");
const modules = await modulesResponse.json();
assert.equal(modules.backend?.type, "cloudflare-workers");
assert.equal(modules.backend?.endpoint, BASE);
console.log("PASS remote module manifest points to staging Worker");

const dashboardKey = (process.env.STAGING_DASHBOARD_TEST_KEY || "").trim();
assert.ok(
  dashboardKey.length >= 40,
  "GitHub Actions secret STAGING_DASHBOARD_TEST_KEY is required (use the same dashboard access key; do not put it in source code)."
);
{
  const auth = await post({ Type: "DashboardAuth", Key: dashboardKey });
  expectStatus("Dashboard authentication", auth.response.status, 200, auth.body);
  assert.equal(auth.body.status, "success");

  for (const [label, payload] of [
    ["Tracker read", { Type: "DashboardLogs", Key: dashboardKey, Tab: "tracker", Offset: 0, Limit: 1 }],
    ["Feedback read", { Type: "DashboardLogs", Key: dashboardKey, Tab: "feedback", Offset: 0, Limit: 1 }],
    ["Firestore usage read", { Type: "DashboardFirestoreUsage", Key: dashboardKey }],
    ["Donghua / Manhwa list read", { Type: "DashboardDonghuaList", Key: dashboardKey, ProgressType: "" }]
  ]) {
    const result = await post(payload);
    expectStatus(label, result.response.status, 200, result.body);
    assert.equal(result.body.status, "success", label + " must return status=success");
  }
}

console.log("Dashboard staging smoke tests completed.");
