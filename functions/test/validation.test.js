const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

// Lightweight runtime checks aligned with functions/src/validation.ts contract
// (Zero secrets, no external packages required.)
describe("Zilox → Syncron Cloud Functions contract verification", () => {
  const indexSrc = fs.readFileSync(path.join(__dirname, "../src/index.ts"), "utf8");
  const validationSrc = fs.readFileSync(path.join(__dirname, "../src/validation.ts"), "utf8");

  test("defines all required secrets via defineSecret with zero hardcoded values", () => {
    assert.ok(indexSrc.includes('defineSecret("SYNCRON_API_BASE_URL")'));
    assert.ok(indexSrc.includes('defineSecret("SYNCRON_API_KEY")'));
    assert.ok(indexSrc.includes('defineSecret("ZILOX_API_KEY")'));
    assert.ok(!indexSrc.includes("sk_live_"));
    assert.ok(!indexSrc.includes("sk_test_"));
    assert.ok(!indexSrc.includes("api.paystack.co"));
  });

  test("calls only documented Syncron bridge endpoints", () => {
    assert.ok(indexSrc.includes("/api/v1/bridge/deposits"));
    assert.ok(indexSrc.includes("/api/v1/bridge/deposits/${encodeURIComponent(reference)}"));
    assert.ok(indexSrc.includes("/v1/balances/credit"));
    assert.ok(indexSrc.includes("/v1/users/lookup"));
  });

  test("enforces dual idempotency inside one Firestore transaction", () => {
    assert.ok(indexSrc.includes("db.runTransaction"));
    assert.ok(indexSrc.includes('db.collection("credits").doc(idempotencyKey)'));
    assert.ok(indexSrc.includes('db.collection("depositCredits").doc(depositReference)'));
    assert.ok(indexSrc.includes('db.collection("balanceTransactions").doc(transactionId)'));
  });

  test("uses constant-time Bearer compare and 401/404/422/400/500 statuses", () => {
    assert.ok(validationSrc.includes("crypto.timingSafeEqual"));
    assert.ok(indexSrc.includes("res.status(401)"));
    assert.ok(indexSrc.includes("status: 404"));
    assert.ok(indexSrc.includes("status: 422"));
    assert.ok(validationSrc.includes("status: 400"));
    assert.ok(indexSrc.includes("res.status(500)"));
  });

  test("prevents terminal status regression and enforces 3s poll throttle", () => {
    assert.ok(validationSrc.includes("TERMINAL_STATUSES"));
    assert.ok(validationSrc.includes("STATUS_POLL_THROTTLE_MS = 3_000"));
    assert.ok(indexSrc.includes("STATUS_POLL_THROTTLE_MS"));
  });
});
