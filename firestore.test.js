const { test, describe, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = "demo-no-project";
const RULES = fs.readFileSync("./firestore.rules", "utf8");

describe("Zelox zero-trust Firestore security rules", () => {
  let testEnv;

  before(async () => {
    const [host, portStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        rules: RULES,
        host,
        port: Number(portStr),
      },
    });
  });

  after(async () => {
    if (testEnv) {
      await testEnv.cleanup();
    }
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  test("unauthenticated users cannot read or write any collection", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(anonDb.collection("users").doc("alice").get());
    await assertFails(
      anonDb.collection("users").doc("alice").set({
        ownerUid: "uid_alice",
        username: "alice",
        fullName: "Alice Doe",
      })
    );
    await assertFails(anonDb.collection("admin_settings").doc("rates").get());
    await assertFails(anonDb.collection("restricted_credentials").doc("banned").get());
  });

  test("owner can create, read, and update their own user doc; cannot access another user", async () => {
    const aliceDb = testEnv
      .authenticatedContext("uid_alice", { email: "alice@example.com", email_verified: true })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("uid_bob", { email: "bob@example.com", email_verified: true })
      .firestore();

    await assertSucceeds(
      aliceDb.collection("users").doc("alice").set({
        ownerUid: "uid_alice",
        username: "alice",
        fullName: "Alice Doe",
        email: "alice@example.com",
        cashBalance: 100.0,
        referralBalance: 0.0,
        updatedAt: Date.now(),
      })
    );

    await assertSucceeds(aliceDb.collection("users").doc("alice").get());
    await assertSucceeds(
      aliceDb.collection("users").doc("alice").update({
        cashBalance: 120.0,
      })
    );

    // Cross-user read & write denied
    await assertFails(bobDb.collection("users").doc("alice").get());
    await assertFails(
      bobDb.collection("users").doc("alice").update({
        cashBalance: 9999.0,
      })
    );
    // Cannot hijack ownerUid
    await assertFails(
      aliceDb.collection("users").doc("alice").update({
        ownerUid: "uid_bob",
      })
    );
  });

  test("legacy unclaimed user doc can be read and claimed only by matching verified email", async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await ctx.firestore().collection("users").doc("legacy_user").set({
        username: "legacy_user",
        fullName: "Legacy User",
        email: "Legacy@Example.com",
        passwordHash: "OldPlain9",
        cashBalance: 250.0,
        updatedAt: Date.now(),
      });
    });

    const wrongUserDb = testEnv
      .authenticatedContext("uid_bob", { email: "bob@example.com", email_verified: true })
      .firestore();
    const unverifiedMatchDb = testEnv
      .authenticatedContext("uid_spoof", { email: "legacy@example.com", email_verified: false })
      .firestore();
    const matchingOwnerDb = testEnv
      .authenticatedContext("uid_legacy", { email: "legacy@example.com", email_verified: true })
      .firestore();

    await assertFails(wrongUserDb.collection("users").doc("legacy_user").get());
    await assertFails(
      wrongUserDb.collection("users").doc("legacy_user").update({ ownerUid: "uid_bob" })
    );
    await assertFails(unverifiedMatchDb.collection("users").doc("legacy_user").get());
    await assertFails(
      unverifiedMatchDb.collection("users").doc("legacy_user").update({ ownerUid: "uid_spoof" })
    );

    await assertSucceeds(matchingOwnerDb.collection("users").doc("legacy_user").get());
    await assertSucceeds(
      matchingOwnerDb.collection("users").doc("legacy_user").update({
        ownerUid: "uid_legacy",
        updatedAt: Date.now(),
      })
    );

    // Once claimed, even another UID with the same verified email cannot hijack it
    const otherUidSameEmailDb = testEnv
      .authenticatedContext("uid_other", { email: "legacy@example.com", email_verified: true })
      .firestore();
    await assertFails(otherUidSameEmailDb.collection("users").doc("legacy_user").get());
    await assertFails(
      otherUidSameEmailDb.collection("users").doc("legacy_user").update({ ownerUid: "uid_other" })
    );
  });

  test("rejects negative balances and invalid user schema", async () => {
    const aliceDb = testEnv
      .authenticatedContext("uid_alice", { email: "alice@example.com", email_verified: true })
      .firestore();

    await assertFails(
      aliceDb.collection("users").doc("alice").set({
        ownerUid: "uid_alice",
        username: "alice",
        fullName: "Alice Doe",
        cashBalance: -50.0,
      })
    );
    await assertFails(
      aliceDb.collection("users").doc("alice").set({
        ownerUid: "uid_alice",
        username: "",
        fullName: "Alice Doe",
      })
    );
  });

  test("investments, transactions, reports, and reward submissions enforce ownerUid", async () => {
    const aliceDb = testEnv.authenticatedContext("uid_alice").firestore();
    const bobDb = testEnv.authenticatedContext("uid_bob").firestore();

    await assertSucceeds(
      aliceDb.collection("investments").doc("alice_1").set({
        ownerUid: "uid_alice",
        username: "alice",
        planId: "plan_a",
        amount: 250.0,
        durationDays: 30,
        purchaseTimestamp: Date.now(),
      })
    );
    await assertFails(bobDb.collection("investments").doc("alice_1").get());
    await assertFails(aliceDb.collection("investments").doc("alice_1").delete());

    await assertSucceeds(
      aliceDb.collection("transactions").doc("tx_1").set({
        ownerUid: "uid_alice",
        username: "alice",
        type: "DEPOSIT",
        totalAmount: 100.0,
        status: "PENDING",
        timestamp: Date.now(),
      })
    );
    await assertFails(bobDb.collection("transactions").doc("tx_1").get());

    await assertSucceeds(
      aliceDb.collection("transaction_reports").doc("rep_1").set({
        ownerUid: "uid_alice",
        reportId: "rep_1",
        referenceId: "REF-123",
        username: "alice",
        reason: "Delayed payout",
        reportedAt: Date.now(),
        updatedAt: Date.now(),
      })
    );
    await assertFails(bobDb.collection("transaction_reports").doc("rep_1").get());

    await assertSucceeds(
      aliceDb.collection("reward_submissions").doc("sub_1").set({
        ownerUid: "uid_alice",
        submissionId: "sub_1",
        missionId: "mission_1",
        username: "alice",
        rewardAmount: 5.0,
        submittedAt: Date.now(),
        updatedAt: Date.now(),
      })
    );
    await assertFails(bobDb.collection("reward_submissions").doc("sub_1").get());
  });

  test("unverified admin email does NOT grant admin privileges", async () => {
    const spoofAdminDb = testEnv
      .authenticatedContext("uid_spoof", {
        email: "victoralex09040@gmail.com",
        email_verified: false,
      })
      .firestore();

    await assertFails(
      spoofAdminDb.collection("admin_settings").doc("rates").set({
        key: "rates",
        value: "hacked",
        updatedAt: Date.now(),
      })
    );
    await assertFails(spoofAdminDb.collection("deleted_accounts").doc("alice").get());
    await assertFails(spoofAdminDb.collection("telegram_fraud_logs").doc("log_1").get());
  });

  test("verified admin email can manage admin_settings, deleted_accounts, restricted_credentials, and read users", async () => {
    const adminDb = testEnv
      .authenticatedContext("uid_admin", {
        email: "victoralex09040@gmail.com",
        email_verified: true,
      })
      .firestore();
    const userDb = testEnv
      .authenticatedContext("uid_user", { email: "user@example.com", email_verified: true })
      .firestore();

    await assertSucceeds(
      adminDb.collection("admin_settings").doc("ping_test").set({
        key: "ping_test",
        value: "ok",
        updatedAt: Date.now(),
      })
    );
    await assertSucceeds(userDb.collection("admin_settings").doc("ping_test").get());
    await assertFails(
      userDb.collection("admin_settings").doc("ping_test").set({
        key: "ping_test",
        value: "tampered",
        updatedAt: Date.now(),
      })
    );

    await assertSucceeds(
      adminDb.collection("deleted_accounts").doc("olduser").set({
        username: "olduser",
        deletionTimestamp: Date.now(),
      })
    );
    await assertFails(userDb.collection("deleted_accounts").doc("olduser").get());

    await assertSucceeds(
      adminDb.collection("restricted_credentials").doc("olduser").set({
        credential: "olduser",
        type: "USERNAME",
        timestamp: Date.now(),
      })
    );
    await assertSucceeds(userDb.collection("restricted_credentials").doc("olduser").get());
    await assertFails(
      userDb.collection("restricted_credentials").doc("olduser").set({
        credential: "olduser",
        type: "USERNAME",
        timestamp: Date.now(),
      })
    );
  });

  test("app_error_logs allows signed-in create with ownerUid, admin-only read/delete", async () => {
    const userDb = testEnv.authenticatedContext("uid_user").firestore();
    const adminDb = testEnv
      .authenticatedContext("uid_admin", {
        email: "victoralex09040@gmail.com",
        email_verified: true,
      })
      .firestore();

    await assertSucceeds(
      userDb.collection("app_error_logs").doc("err_1").set({
        ownerUid: "uid_user",
        errorId: "err_1",
        username: "alice",
        rawMessage: "NullPointerException",
        timestamp: Date.now(),
      })
    );
    await assertFails(userDb.collection("app_error_logs").doc("err_1").get());
    await assertSucceeds(adminDb.collection("app_error_logs").doc("err_1").get());
    await assertSucceeds(adminDb.collection("app_error_logs").doc("err_1").delete());
  });

  test("admin_audit_logs allows verified admin create/read only and forbids update/delete", async () => {
    const userDb = testEnv.authenticatedContext("uid_user").firestore();
    const adminDb = testEnv
      .authenticatedContext("uid_admin", {
        email: "victoralex09040@gmail.com",
        email_verified: true,
      })
      .firestore();

    await assertFails(
      userDb.collection("admin_audit_logs").doc("aud_1").set({
        id: "aud_1",
        actor: "alice",
        target: "bob",
        action: "PASSWORD_RESET",
        details: "Forged entry",
        timestampMs: Date.now(),
      })
    );
    await assertSucceeds(
      adminDb.collection("admin_audit_logs").doc("aud_1").set({
        id: "aud_1",
        actor: "admin",
        target: "bob",
        action: "PASSWORD_RESET",
        details: "Account password reset",
        timestampMs: Date.now(),
      })
    );
    await assertFails(userDb.collection("admin_audit_logs").doc("aud_1").get());
    await assertSucceeds(adminDb.collection("admin_audit_logs").doc("aud_1").get());
    await assertFails(
      adminDb.collection("admin_audit_logs").doc("aud_1").update({
        details: "Tampered",
      })
    );
    await assertFails(adminDb.collection("admin_audit_logs").doc("aud_1").delete());
  });

  test("unknown collections are denied by default fallback", async () => {
    const adminDb = testEnv
      .authenticatedContext("uid_admin", {
        email: "victoralex09040@gmail.com",
        email_verified: true,
      })
      .firestore();

    await assertFails(adminDb.collection("mystery_collection").doc("x").get());
    await assertFails(adminDb.collection("mystery_collection").doc("x").set({ a: 1 }));
  });

  test("ownerUid queries succeed on users, investments, transactions; cross-user queries denied", async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const admin = ctx.firestore();
      await admin.collection("users").doc("alice").set({
        ownerUid: "uid_alice",
        username: "alice",
        fullName: "Alice Doe",
        email: "alice@example.com",
        cashBalance: 100.0,
        updatedAt: Date.now(),
      });
      await admin.collection("users").doc("legacy_empty").set({
        ownerUid: "",
        username: "legacy_empty",
        fullName: "Legacy Empty",
        email: "legacy.empty@example.com",
        cashBalance: 50.0,
        updatedAt: Date.now(),
      });
      await admin.collection("investments").doc("alice_inv_1").set({
        ownerUid: "uid_alice",
        username: "alice",
        planId: "p1",
        amount: 25.0,
        durationDays: 10,
        purchaseTimestamp: Date.now(),
      });
      await admin.collection("transactions").doc("alice_tx_1").set({
        ownerUid: "uid_alice",
        username: "alice",
        type: "DEPOSIT",
        totalAmount: 25.0,
        status: "APPROVED",
        timestamp: Date.now(),
      });
    });

    const aliceDb = testEnv
      .authenticatedContext("uid_alice", { email: "alice@example.com", email_verified: true })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("uid_bob", { email: "bob@example.com", email_verified: true })
      .firestore();
    const legacyDb = testEnv
      .authenticatedContext("uid_legacy", { email: "legacy.empty@example.com", email_verified: true })
      .firestore();

    await assertSucceeds(
      aliceDb.collection("users").where("ownerUid", "==", "uid_alice").limit(5).get()
    );
    await assertSucceeds(
      aliceDb
        .collection("investments")
        .where("ownerUid", "==", "uid_alice")
        .where("username", "==", "alice")
        .get()
    );
    await assertSucceeds(
      aliceDb
        .collection("transactions")
        .where("ownerUid", "==", "uid_alice")
        .where("username", "==", "alice")
        .get()
    );
    // Unscoped cross-user queries remain strictly denied
    await assertFails(bobDb.collection("users").where("ownerUid", "==", "uid_alice").get());
    await assertFails(bobDb.collection("users").where("email", "==", "alice@example.com").get());
    await assertFails(bobDb.collection("investments").where("username", "==", "alice").get());
    // Legacy unclaimed doc with empty ownerUid is discoverable only by verified matching email
    await assertSucceeds(
      legacyDb
        .collection("users")
        .where("email", "==", "legacy.empty@example.com")
        .where("ownerUid", "==", "")
        .limit(5)
        .get()
    );
    await assertFails(
      bobDb
        .collection("users")
        .where("email", "==", "legacy.empty@example.com")
        .where("ownerUid", "==", "")
        .limit(5)
        .get()
    );
  });

  test("Syncron bridge collections are server-write-only and balanceUsd is protected", async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const admin = ctx.firestore();
      await admin.collection("users").doc("alice").set({
        ownerUid: "uid_alice",
        username: "alice",
        fullName: "Alice Doe",
        email: "alice@example.com",
        balanceUsd: 10.0,
        cashBalance: 10.0,
        updatedAt: Date.now(),
      });
      await admin.collection("deposits").doc("BRG_1").set({
        reference: "BRG_1",
        userId: "uid_alice",
        ngnAmount: 2500,
        usdAmount: 1.56,
        status: "PENDING",
      });
      await admin.collection("credits").doc("BRG_1").set({
        transactionId: "tx_1",
        depositReference: "BRG_1",
        userId: "uid_alice",
        amountUsd: 1.56,
      });
      await admin.collection("depositCredits").doc("BRG_1").set({
        transactionId: "tx_1",
        idempotencyKey: "BRG_1",
        amountUsd: 1.56,
      });
      await admin.collection("balanceTransactions").doc("tx_1").set({
        userId: "uid_alice",
        type: "DEPOSIT",
        amountUsd: 1.56,
        depositReference: "BRG_1",
      });
    });

    const aliceDb = testEnv
      .authenticatedContext("uid_alice", { email: "alice@example.com", email_verified: true })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("uid_bob", { email: "bob@example.com", email_verified: true })
      .firestore();

    // Owner can read own deposits and balanceTransactions
    await assertSucceeds(aliceDb.collection("deposits").doc("BRG_1").get());
    await assertSucceeds(aliceDb.collection("deposits").where("userId", "==", "uid_alice").get());
    await assertSucceeds(aliceDb.collection("balanceTransactions").doc("tx_1").get());

    // Other users cannot read them
    await assertFails(bobDb.collection("deposits").doc("BRG_1").get());
    await assertFails(bobDb.collection("balanceTransactions").doc("tx_1").get());

    // No client can read credits / depositCredits
    await assertFails(aliceDb.collection("credits").doc("BRG_1").get());
    await assertFails(aliceDb.collection("depositCredits").doc("BRG_1").get());

    // No client can write deposits, credits, depositCredits, or balanceTransactions
    await assertFails(aliceDb.collection("deposits").doc("BRG_1").update({ status: "CREDITED" }));
    await assertFails(aliceDb.collection("deposits").doc("BRG_2").set({ userId: "uid_alice", status: "PENDING" }));
    await assertFails(aliceDb.collection("credits").doc("BRG_2").set({ amountUsd: 100 }));
    await assertFails(aliceDb.collection("depositCredits").doc("BRG_2").set({ amountUsd: 100 }));
    await assertFails(aliceDb.collection("balanceTransactions").doc("tx_2").set({ userId: "uid_alice", amountUsd: 100 }));

    // Client cannot modify or inject balanceUsd
    await assertFails(aliceDb.collection("users").doc("alice").update({ balanceUsd: 9999.0 }));
    await assertFails(
      bobDb.collection("users").doc("bob").set({
        ownerUid: "uid_bob",
        username: "bob",
        fullName: "Bob Doe",
        email: "bob@example.com",
        balanceUsd: 500.0,
        updatedAt: Date.now(),
      })
    );
  });

  test("referral_codes allows signed-in single-doc get without collection scraping and enforces ownerUid on writes", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore();
    const aliceDb = testEnv
      .authenticatedContext("uid_alice", { email: "alice@example.com", email_verified: true })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("uid_bob", { email: "bob@example.com", email_verified: true })
      .firestore();
    const adminDb = testEnv
      .authenticatedContext("uid_admin", {
        email: "victoralex09040@gmail.com",
        email_verified: true,
      })
      .firestore();

    await assertSucceeds(
      aliceDb.collection("referral_codes").doc("K7M9P2X4").set({
        ownerUid: "uid_alice",
        code: "K7M9P2X4",
        username: "alice",
        createdAt: Date.now(),
      })
    );

    // Unauthenticated denied
    await assertFails(anonDb.collection("referral_codes").doc("K7M9P2X4").get());

    // Signed-in Bob can resolve exact referral code via single-doc get, but cannot list/scrape all referral_codes
    await assertSucceeds(bobDb.collection("referral_codes").doc("K7M9P2X4").get());
    await assertFails(bobDb.collection("referral_codes").get());

    // Bob cannot hijack or overwrite Alice's referral code
    await assertFails(
      bobDb.collection("referral_codes").doc("K7M9P2X4").set({
        ownerUid: "uid_bob",
        code: "K7M9P2X4",
        username: "bob",
        createdAt: Date.now(),
      })
    );

    // Code field must match document ID
    await assertFails(
      bobDb.collection("referral_codes").doc("BBBB1111").set({
        ownerUid: "uid_bob",
        code: "MISMATCH",
        username: "bob",
        createdAt: Date.now(),
      })
    );

    // Admin can list and delete
    await assertSucceeds(adminDb.collection("referral_codes").get());
    await assertSucceeds(adminDb.collection("referral_codes").doc("K7M9P2X4").delete());
  });

  test("face_registry allows bounded LSH buckets field and bucket queries for signed-in users", async () => {
    const aliceDb = testEnv
      .authenticatedContext("uid_alice", { email: "alice@example.com", email_verified: true })
      .firestore();
    const bobDb = testEnv
      .authenticatedContext("uid_bob", { email: "bob@example.com", email_verified: true })
      .firestore();

    await assertSucceeds(
      aliceDb.collection("face_registry").doc("alice").set({
        ownerUid: "uid_alice",
        username: "alice",
        signature: "mfn1:0.1,0.2,0.3,0.4,0.5,0.6,0.7,0.8",
        buckets: ["mfn_b0_101", "mfn_b1_010"],
        enrolledAt: Date.now(),
      })
    );

    await assertSucceeds(
      bobDb.collection("face_registry")
        .where("buckets", "array-contains-any", ["mfn_b0_101", "mfn_b1_111"])
        .limit(50)
        .get()
    );

    // Reject oversized bucket list (>16)
    await assertFails(
      bobDb.collection("face_registry").doc("bob").set({
        ownerUid: "uid_bob",
        username: "bob",
        signature: "mfn1:0.1,0.2,0.3,0.4,0.5,0.6,0.7,0.8",
        buckets: Array.from({ length: 17 }, (_, i) => `b_${i}`),
        enrolledAt: Date.now(),
      })
    );
  });
});


