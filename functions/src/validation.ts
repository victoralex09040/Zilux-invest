import crypto from "node:crypto";

export type BridgeStatus = "PENDING" | "PAID" | "CREDITED" | "FAILED";

export const TERMINAL_STATUSES: ReadonlySet<BridgeStatus> = new Set(["CREDITED", "FAILED"]);
export const MIN_NGN_AMOUNT = 100;
export const MAX_NGN_AMOUNT = 1_000_000;
export const MAX_USD_CREDIT = 1_000;
export const STATUS_POLL_THROTTLE_MS = 3_000;
export const SYNCRON_TIMEOUT_MS = 15_000;
export const DEFAULT_RETURN_URL = "zilox://wallet/deposit";

const UUID_REGEX =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export function isValidUuid(value: unknown): value is string {
  return typeof value === "string" && UUID_REGEX.test(value.trim());
}

export function hasAtMostTwoDecimals(n: number): boolean {
  if (!Number.isFinite(n)) return false;
  return Math.abs(Math.round(n * 100) - n * 100) < 1e-6;
}

export function validateNgnAmount(value: unknown): { ok: true; value: number } | { ok: false; message: string } {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    return { ok: false, message: "ngnAmount must be a valid finite number." };
  }
  if (value < MIN_NGN_AMOUNT || value > MAX_NGN_AMOUNT) {
    return { ok: false, message: `ngnAmount must be between ${MIN_NGN_AMOUNT} and ${MAX_NGN_AMOUNT}.` };
  }
  if (!hasAtMostTwoDecimals(value)) {
    return { ok: false, message: "ngnAmount may have at most 2 decimal places." };
  }
  return { ok: true, value: Math.round(value * 100) / 100 };
}

export function validateCreditPayload(body: unknown):
  | {
      ok: true;
      data: {
        ziloxUserId: string;
        email: string | null;
        amountUsd: number;
        currency: "USD";
        idempotencyKey: string;
        depositReference: string;
      };
    }
  | { ok: false; status: number; message: string } {
  if (!body || typeof body !== "object") {
    return { ok: false, status: 400, message: "Request body must be a JSON object." };
  }
  const obj = body as Record<string, unknown>;
  const ziloxUserId = typeof obj.ziloxUserId === "string" ? obj.ziloxUserId.trim() : "";
  const rawEmail = typeof obj.email === "string" ? obj.email.trim().toLowerCase() : "";
  const amountUsd = obj.amountUsd;
  const currency = typeof obj.currency === "string" ? obj.currency.trim().toUpperCase() : "";
  const idempotencyKey = typeof obj.idempotencyKey === "string" ? obj.idempotencyKey.trim() : "";
  const depositReference = typeof obj.depositReference === "string" ? obj.depositReference.trim() : "";

  if (!ziloxUserId || ziloxUserId.length > 128) {
    return { ok: false, status: 400, message: "ziloxUserId is required and must be <= 128 chars." };
  }
  if (rawEmail && rawEmail.length > 160) {
    return { ok: false, status: 400, message: "email must be <= 160 chars." };
  }
  if (typeof amountUsd !== "number" || !Number.isFinite(amountUsd) || amountUsd <= 0 || amountUsd > MAX_USD_CREDIT) {
    return { ok: false, status: 400, message: `amountUsd must be a finite number > 0 and <= ${MAX_USD_CREDIT}.` };
  }
  if (!hasAtMostTwoDecimals(amountUsd)) {
    return { ok: false, status: 400, message: "amountUsd may have at most 2 decimal places." };
  }
  if (currency !== "USD") {
    return { ok: false, status: 400, message: "currency must be 'USD'." };
  }
  if (!idempotencyKey || idempotencyKey.length > 160) {
    return { ok: false, status: 400, message: "idempotencyKey is required and must be <= 160 chars." };
  }
  if (!depositReference || depositReference.length > 160) {
    return { ok: false, status: 400, message: "depositReference is required and must be <= 160 chars." };
  }

  return {
    ok: true,
    data: {
      ziloxUserId,
      email: rawEmail || null,
      amountUsd: Math.round(amountUsd * 100) / 100,
      currency: "USD",
      idempotencyKey,
      depositReference,
    },
  };
}

export function constantTimeBearerMatch(authHeader: string | undefined, expectedSecret: string): boolean {
  if (!authHeader || !expectedSecret) return false;
  const parts = authHeader.trim().split(" ");
  if (parts.length !== 2 || parts[0].toLowerCase() !== "bearer") return false;
  const provided = parts[1];
  const a = Buffer.from(provided, "utf8");
  const b = Buffer.from(expectedSecret, "utf8");
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function isAllowedReturnUrl(url: string): boolean {
  const clean = url.trim();
  return clean.startsWith("https://") || clean.startsWith("zilox://");
}

export function normalizeBridgeStatus(raw: unknown): BridgeStatus {
  const upper = typeof raw === "string" ? raw.trim().toUpperCase() : "";
  if (upper === "PAID" || upper === "CREDITED" || upper === "FAILED") {
    return upper;
  }
  return "PENDING";
}

export function resolveNextStatus(current: BridgeStatus, incoming: BridgeStatus): BridgeStatus {
  // Terminal statuses must never move backwards.
  if (TERMINAL_STATUSES.has(current)) return current;
  const rank: Record<BridgeStatus, number> = {
    PENDING: 0,
    PAID: 1,
    CREDITED: 2,
    FAILED: 2,
  };
  return rank[incoming] >= rank[current] ? incoming : current;
}

export function normalizeSyncronBaseUrl(rawBase: string): string {
  return rawBase.trim().replace(/\/+$/, "");
}
