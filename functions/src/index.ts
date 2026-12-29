import crypto from "node:crypto";
import express from "express";
import { initializeApp } from "firebase-admin/app";
import { FieldValue, getFirestore } from "firebase-admin/firestore";
import { HttpsError, onCall, onRequest } from "firebase-functions/v2/https";
import { defineSecret } from "firebase-functions/params";
import {
  BridgeStatus,
  DEFAULT_RETURN_URL,
  STATUS_POLL_THROTTLE_MS,
  SYNCRON_TIMEOUT_MS,
  TERMINAL_STATUSES,
  constantTimeBearerMatch,
  isAllowedReturnUrl,
  isValidUuid,
  normalizeBridgeStatus,
  normalizeSyncronBaseUrl,
  resolveNextStatus,
  validateCreditPayload,
  validateNgnAmount,
} from "./validation";

const FIRESTORE_DATABASE_ID = "ai-studio-android-zenithpo-3728fc48-400e-451b-8b32-f47923fde8bc";

initializeApp();
const db = getFirestore(FIRESTORE_DATABASE_ID);

const SYNCRON_API_BASE_URL = defineSecret("SYNCRON_API_BASE_URL");
const SYNCRON_API_KEY = defineSecret("SYNCRON_API_KEY");
const ZILOX_API_KEY = defineSecret("ZILOX_API_KEY");

interface SyncronCreateResponse {
  success?: boolean;
  reference?: string;
  checkoutUrl?: string;
  status?: string;
  ngnAmount?: number;
  usdAmount?: number;
  exchangeRate?: number;
  createdAt?: string;
  error?: string;
  message?: string;
}

interface SyncronStatusResponse {
  success?: boolean;
  reference?: string;
  status?: string;
  ngnAmount?: number;
  usdAmount?: number;
  exchangeRate?: number;
  paidAt?: string | null;
  creditedAt?: string | null;
  ziloxTransactionId?: string | null;
  message?: string | null;
  error?: string;
}

function round2(val: number): number {
  return Math.round(val * 100) / 100;
}

async function fetchWithTimeout(url: string, init: RequestInit): Promise<Response> {
  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), SYNCRON_TIMEOUT_MS);
  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } finally {
    clearTimeout(timeoutId);
  }
}

function toPublicDepositResponse(doc: Record<string, unknown>) {
  return {
    reference: String(doc.reference ?? ""),
    checkoutUrl: String(doc.checkoutUrl ?? ""),
    ngnAmount: Number(doc.ngnAmount ?? 0),
    usdAmount: Number(doc.usdAmount ?? 0),
    exchangeRate: Number(doc.exchangeRate ?? 0),
    status: normalizeBridgeStatus(doc.status),
    paidAt: doc.paidAt ?? null,
    creditedAt: doc.creditedAt ?? null,
    ziloxTransactionId: doc.ziloxTransactionId ?? null,
    message: doc.message ?? null,
    createdAt: doc.createdAt ?? null,
  };
}

/**
 * Resolves a Zilox user document by either direct doc ID (`users/{uid}`) or by
 * `ownerUid == ziloxUserId` (used by the existing Android app schema where docs are keyed by username).
 */
async function resolveUserDocRef(
  tx: FirebaseFirestore.Transaction,
  ziloxUserId: string
): Promise<FirebaseFirestore.DocumentSnapshot | null> {
  const directRef = db.collection("users").doc(ziloxUserId);
  const directSnap = await tx.get(directRef);
  if (directSnap.exists) return directSnap;

  const ownerQuery = db.collection("users").where("ownerUid", "==", ziloxUserId).limit(2);
  const ownerSnap = await tx.get(ownerQuery);
  if (ownerSnap.empty) return null;
  const nonAdmin = ownerSnap.docs.find((d) => d.id.toLowerCase() !== "admin");
  return nonAdmin ?? ownerSnap.docs[0];
}

// ============================================================================
// 1. Callable: createDeposit({ ngnAmount, idempotencyKey })
// ============================================================================
export const createDeposit = onCall(
  { secrets: [SYNCRON_API_BASE_URL, SYNCRON_API_KEY] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in before starting a deposit.");
    }
    const uid = request.auth.uid;
    const email = (request.auth.token.email ?? "").trim().toLowerCase();
    if (!email) {
      throw new HttpsError(
        "failed-precondition",
        "Your account has no email address. Please add an email before depositing."
      );
    }

    const payload = (request.data ?? {}) as Record<string, unknown>;
    const amtCheck = validateNgnAmount(payload.ngnAmount);
    if (!amtCheck.ok) {
      throw new HttpsError("invalid-argument", amtCheck.message);
    }
    if (!isValidUuid(payload.idempotencyKey)) {
      throw new HttpsError("invalid-argument", "idempotencyKey must be a valid UUID.");
    }
    const idempotencyKey = payload.idempotencyKey.trim();

    // Return existing session if this idempotencyKey was already created by this user.
    const existingSnap = await db
      .collection("deposits")
      .where("idempotencyKey", "==", idempotencyKey)
      .where("userId", "==", uid)
      .limit(1)
      .get();
    if (!existingSnap.empty) {
      return toPublicDepositResponse(existingSnap.docs[0].data());
    }

    // Look up optional display username
    let displayUsername = "";
    const ownerLookup = await db.collection("users").where("ownerUid", "==", uid).limit(2).get();
    if (!ownerLookup.empty) {
      const nonAdmin = ownerLookup.docs.find((d) => d.id.toLowerCase() !== "admin") ?? ownerLookup.docs[0];
      displayUsername = String(nonAdmin.data().username ?? nonAdmin.id);
    }

    const rawReturnUrl = typeof payload.returnUrl === "string" ? payload.returnUrl.trim() : DEFAULT_RETURN_URL;
    const returnUrl = isAllowedReturnUrl(rawReturnUrl) ? rawReturnUrl : DEFAULT_RETURN_URL;

    const baseUrl = normalizeSyncronBaseUrl(SYNCRON_API_BASE_URL.value());
    const apiKey = SYNCRON_API_KEY.value().trim();
    if (!baseUrl || !apiKey) {
      throw new HttpsError("internal", "Deposit service is not configured.");
    }

    let syncronRes: Response;
    try {
      syncronRes = await fetchWithTimeout(`${baseUrl}/api/v1/bridge/deposits`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-api-key": apiKey,
          "Idempotency-Key": idempotencyKey,
        },
        body: JSON.stringify({
          ziloxUserId: uid,
          email,
          username: displayUsername || undefined,
          ngnAmount: amtCheck.value,
          returnUrl,
        }),
      });
    } catch {
      throw new HttpsError("unavailable", "Unable to reach checkout service. Please try again.");
    }

    const json = (await syncronRes.json().catch(() => ({}))) as SyncronCreateResponse;
    if (!syncronRes.ok || !json.success || !json.reference || !json.checkoutUrl) {
      throw new HttpsError(
        syncronRes.status >= 400 && syncronRes.status < 500 ? "invalid-argument" : "unavailable",
        json.message || "Could not create checkout session. Please try again."
      );
    }

    const nowMs = Date.now();
    const record = {
      reference: json.reference,
      userId: uid,
      email,
      username: displayUsername,
      ngnAmount: Number(json.ngnAmount ?? amtCheck.value),
      usdAmount: Number(json.usdAmount ?? 0),
      exchangeRate: Number(json.exchangeRate ?? 0),
      status: normalizeBridgeStatus(json.status),
      idempotencyKey,
      returnUrl,
      checkoutUrl: json.checkoutUrl,
      createdAt: json.createdAt ?? new Date(nowMs).toISOString(),
      createdAtMs: nowMs,
      updatedAt: FieldValue.serverTimestamp(),
      paidAt: null,
      creditedAt: null,
      ziloxTransactionId: null,
      message: null,
      lastStatusCheckAt: nowMs,
    };

    await db.collection("deposits").doc(json.reference).set(record, { merge: true });
    return toPublicDepositResponse(record);
  }
);

// ============================================================================
// 2. Callable: getDepositStatus({ reference })
// ============================================================================
export const getDepositStatus = onCall(
  { secrets: [SYNCRON_API_BASE_URL, SYNCRON_API_KEY] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Sign in to check deposit status.");
    }
    const uid = request.auth.uid;
    const reference =
      typeof (request.data as Record<string, unknown> | undefined)?.reference === "string"
        ? String((request.data as Record<string, unknown>).reference).trim()
        : "";
    if (!reference || reference.length > 160) {
      throw new HttpsError("invalid-argument", "Valid deposit reference is required.");
    }

    const docRef = db.collection("deposits").doc(reference);
    const snap = await docRef.get();
    if (!snap.exists) {
      throw new HttpsError("not-found", "Deposit not found.");
    }
    const data = snap.data() ?? {};
    if (data.userId !== uid) {
      throw new HttpsError("permission-denied", "You do not have access to this deposit.");
    }

    const currentStatus: BridgeStatus = normalizeBridgeStatus(data.status);
    if (TERMINAL_STATUSES.has(currentStatus)) {
      return toPublicDepositResponse(data);
    }

    const lastCheckMs = Number(data.lastStatusCheckAt ?? 0);
    const nowMs = Date.now();
    if (nowMs - lastCheckMs < STATUS_POLL_THROTTLE_MS) {
      return toPublicDepositResponse(data);
    }

    const baseUrl = normalizeSyncronBaseUrl(SYNCRON_API_BASE_URL.value());
    const apiKey = SYNCRON_API_KEY.value().trim();
    if (!baseUrl || !apiKey) {
      return toPublicDepositResponse(data);
    }

    try {
      const syncronRes = await fetchWithTimeout(
        `${baseUrl}/api/v1/bridge/deposits/${encodeURIComponent(reference)}`,
        {
          method: "GET",
          headers: { "x-api-key": apiKey },
        }
      );
      if (!syncronRes.ok) {
        await docRef.set({ lastStatusCheckAt: nowMs, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
        return toPublicDepositResponse(data);
      }
      const json = (await syncronRes.json().catch(() => ({}))) as SyncronStatusResponse;
      if (!json.success) {
        await docRef.set({ lastStatusCheckAt: nowMs, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
        return toPublicDepositResponse(data);
      }

      const incomingStatus = normalizeBridgeStatus(json.status);
      const nextStatus = resolveNextStatus(currentStatus, incomingStatus);
      const updates: Record<string, unknown> = {
        status: nextStatus,
        lastStatusCheckAt: nowMs,
        updatedAt: FieldValue.serverTimestamp(),
      };
      if (json.paidAt != null) updates.paidAt = json.paidAt;
      if (json.creditedAt != null) updates.creditedAt = json.creditedAt;
      if (json.ziloxTransactionId != null) updates.ziloxTransactionId = json.ziloxTransactionId;
      if (json.message !== undefined) updates.message = json.message;
      if (typeof json.usdAmount === "number" && json.usdAmount > 0) updates.usdAmount = json.usdAmount;
      if (typeof json.ngnAmount === "number" && json.ngnAmount > 0) updates.ngnAmount = json.ngnAmount;

      await docRef.set(updates, { merge: true });
      return toPublicDepositResponse({ ...data, ...updates });
    } catch {
      await docRef.set({ lastStatusCheckAt: nowMs, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
      return toPublicDepositResponse(data);
    }
  }
);

// ============================================================================
// 3. Server-to-Server Express API: /v1/balances/credit & /v1/users/lookup
// ============================================================================
const api = express();
api.use(express.json({ limit: "64kb" }));

function requireBearerAuth(req: express.Request, res: express.Response, next: express.NextFunction) {
  const expected = ZILOX_API_KEY.value().trim();
  if (!constantTimeBearerMatch(req.headers.authorization, expected)) {
    res.status(401).json({ success: false, message: "Unauthorized." });
    return;
  }
  next();
}

api.get("/v1/users/lookup", requireBearerAuth, async (req, res) => {
  try {
    const email = typeof req.query.email === "string" ? req.query.email.trim().toLowerCase() : "";
    if (!email || email.length > 160) {
      res.status(400).json({ success: false, message: "Valid email query parameter is required." });
      return;
    }
    const q = await db.collection("users").where("email", "==", email).limit(5).get();
    const doc = q.docs.find((d) => d.id.toLowerCase() !== "admin") ?? q.docs[0];
    if (!doc) {
      res.status(404).json({ success: false, message: "User not found." });
      return;
    }
    const data = doc.data();
    const balanceUsd = Number(data.balanceUsd ?? data.cashBalance ?? 0);
    const ziloxUserId = String(data.ownerUid || doc.id);
    res.status(200).json({
      success: true,
      ziloxUserId,
      email: String(data.email ?? email).toLowerCase(),
      username: String(data.username ?? doc.id),
      balanceUsd: round2(balanceUsd),
    });
  } catch {
    res.status(500).json({ success: false, message: "Internal error during user lookup." });
  }
});

api.post("/v1/balances/credit", requireBearerAuth, async (req, res) => {
  const validation = validateCreditPayload(req.body);
  if (!validation.ok) {
    res.status(validation.status).json({ success: false, message: validation.message });
    return;
  }
  const { ziloxUserId, email, amountUsd, idempotencyKey, depositReference } = validation.data;

  try {
    const txResult = await db.runTransaction(async (tx) => {
      const creditRef = db.collection("credits").doc(idempotencyKey);
      const depositCreditRef = db.collection("depositCredits").doc(depositReference);

      const [existingCredit, existingDepositCredit] = await Promise.all([
        tx.get(creditRef),
        tx.get(depositCreditRef),
      ]);

      // Idempotency rule 1: same idempotencyKey returns original committed result.
      if (existingCredit.exists) {
        const prev = existingCredit.data() ?? {};
        return {
          status: 200,
          body: {
            success: true,
            transactionId: String(prev.transactionId ?? ""),
            balanceUsd: Number(prev.balanceUsd ?? 0),
          },
        };
      }

      // Idempotency rule 2: same depositReference with a new key never double-credits.
      if (existingDepositCredit.exists) {
        const prev = existingDepositCredit.data() ?? {};
        const prevUserId = String(prev.userId ?? ziloxUserId);
        const prevUserSnap = await resolveUserDocRef(tx, prevUserId);
        const currentBal = Number(prevUserSnap?.data()?.balanceUsd ?? prevUserSnap?.data()?.cashBalance ?? 0);
        return {
          status: 200,
          body: {
            success: true,
            transactionId: String(prev.transactionId ?? ""),
            balanceUsd: round2(currentBal),
          },
        };
      }

      const userSnap = await resolveUserDocRef(tx, ziloxUserId);
      if (!userSnap || !userSnap.exists) {
        return { status: 404, body: { success: false, message: "User not found." } };
      }

      const depositRef = db.collection("deposits").doc(depositReference);
      const depositSnap = await tx.get(depositRef);

      const userData = userSnap.data() ?? {};
      const storedEmail = String(userData.email ?? "").trim().toLowerCase();
      if (email && storedEmail && storedEmail !== email) {
        return { status: 422, body: { success: false, message: "Email does not match user account." } };
      }

      const currentBal = Number(userData.balanceUsd ?? userData.cashBalance ?? 0);
      const newBalanceUsd = round2(currentBal + amountUsd);
      const transactionId = `tx_${crypto.randomUUID()}`;
      const nowIso = new Date().toISOString();
      const canonicalUsername = String(userData.username ?? userSnap.id);

      // Atomically update BOTH balanceUsd (bridge spec) and cashBalance (existing Android app field).
      tx.set(
        userSnap.ref,
        {
          balanceUsd: newBalanceUsd,
          cashBalance: newBalanceUsd,
          updatedAt: Date.now(),
        },
        { merge: true }
      );

      // Immutable ledger row
      tx.set(db.collection("balanceTransactions").doc(transactionId), {
        transactionId,
        userId: ziloxUserId,
        username: canonicalUsername,
        type: "DEPOSIT",
        amountUsd,
        balanceUsd: newBalanceUsd,
        depositReference,
        idempotencyKey,
        createdAt: FieldValue.serverTimestamp(),
      });

      // Syncron / Android deposit history record
      tx.set(
        db.collection("transactions").doc(`syncron_${depositReference}`),
        {
          username: canonicalUsername,
          ownerUid: String(userData.ownerUid ?? ziloxUserId),
          planId: "SYNCRON_CREDITED",
          planName: `Syncron Checkout (Ref: ${depositReference})`,
          type: "DEPOSIT",
          totalAmount: amountUsd,
          status: "APPROVED",
          timestamp: Date.now(),
          depositMethod: "SYNCRON",
          paymentTransactionId: depositReference,
          referenceId: depositReference,
        },
        { merge: true }
      );

      // Mark deposits/{depositReference} CREDITED (never regressing terminal status)
      if (!depositSnap.exists || depositSnap.data()?.status !== "CREDITED") {
        tx.set(
          depositRef,
          {
            reference: depositReference,
            userId: ziloxUserId,
            status: "CREDITED",
            creditedAt: nowIso,
            ziloxTransactionId: transactionId,
            message: null,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }

      // Idempotency markers
      tx.set(creditRef, {
        transactionId,
        depositReference,
        userId: ziloxUserId,
        amountUsd,
        balanceUsd: newBalanceUsd,
        createdAt: FieldValue.serverTimestamp(),
      });
      tx.set(depositCreditRef, {
        transactionId,
        idempotencyKey,
        userId: ziloxUserId,
        amountUsd,
        createdAt: FieldValue.serverTimestamp(),
      });

      return {
        status: 200,
        body: {
          success: true,
          transactionId,
          balanceUsd: newBalanceUsd,
        },
      };
    });

    res.status(txResult.status).json(txResult.body);
  } catch {
    // Return 500 so Syncron automatically retries with the same idempotencyKey.
    res.status(500).json({ success: false, message: "Credit failed temporarily. Please retry." });
  }
});

export const ziloxBridgeApi = onRequest({ secrets: [ZILOX_API_KEY] }, api);
