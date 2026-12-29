# Zelox Backend & Telegram Linking Integration Spec

## 1. Context & Existing Deployment
- **Backend Base URL:** `https://bank-transfer-gateway-design.vercel.app`
- **Client:** Zelox Android App (Kotlin / Jetpack Compose)
- **Cloud Database:** Google Cloud Firestore (via Firebase Admin SDK)
  - **CRITICAL:** Zelox uses a **named Firestore database** (NOT `(default)`). Configure Firebase Admin SDK with `getFirestore(app, process.env.FIRESTORE_DATABASE_ID)` so reads/writes hit the exact database used by the Android app.

### Existing Endpoints That Must Keep Working
- `POST /api/v1/payments/create`
- `POST /api/v1/payments/submit-proof`
- `GET /api/v1/payments/status/{payment_id}`
- `POST /api/v1/withdrawals/create`
- `GET /api/v1/withdrawals/status/{withdrawal_id}`
- `POST /api/v1/auth/send-otp`
- `POST /api/v1/auth/verify-otp`
- `POST /api/v1/admin/broadcast-email`
- `POST /api/admin/session`
- `GET /api/admin/support/{ticketId}`
- `GET /api/admin/support/{ticketId}/photos/{updateId}`

---

## 2. Existing Firestore Data Model (Must Stay Compatible)
- **Canonical Account Identifier:** `username` normalized as `username.trim().replace(/^@/, "").toLowerCase()`.
- **Collection `users/{username}`:**
  - `username` (string, lowercase)
  - `email` (string, lowercase)
  - `fullName` (string)
  - `passwordHash` (string — currently plaintext in legacy client records; see Section 3)
  - `withdrawalPin` (string — 4–6 numeric digits; currently plaintext in legacy records; see Section 3)
  - `boundTelegramId` (string — Telegram numeric `from.id` as string)
  - `isWithdrawalActivated` (boolean)
  - `isWithdrawalLocked` (boolean)
  - `isDeactivated` (boolean)
  - `backupJson` (stringified JSON snapshot)
  - `updatedAt` (epoch ms number)
  - **IMPORTANT Sync Behavior:** When the Android app calls `downloadUserBackup`, it parses `backupJson` first if present, and overrides `isWithdrawalActivated`, `boundTelegramId`, `isAutoWithdrawalActive`, and `autoWithdrawalTime` from top-level document fields. Whenever the backend updates `boundTelegramId` or `isWithdrawalActivated` on `users/{username}`, always update the **top-level fields** (`boundTelegramId`, `isWithdrawalActivated`, `withdrawalActivatedAt`, `updatedAt`).
- **Collection `telegram_locks/{telegramId}`:**
  - Enforces 1-to-1 uniqueness (`1 Telegram numeric user ID <-> 1 Zelox username`).
  - Document ID is the trimmed string of Telegram's numeric `from.id`.
- **Collection `telegram_fraud_logs`:**
  - Audit records read by the Zelox Admin Panel with fields:
    `type` (string, e.g. `"DOUBLE_ACTIVATION_ATTEMPT"`), `telegramId` (string), `telegramUsername` (string), `boundUsername` (string), `attemptedUsername` (string), `existingBoundTelegramId` (string), `timestamp` (epoch ms number).
- **Security Note:** Currently, `firestore.rules` allows open client access and the Android app checks passwords/PINs locally. Before relying on backend approvals, lock down direct client writes/reads to sensitive credential fields and verify user sessions + password/PIN hashes on the Vercel backend.

---

## 3. Required Backend Auth & Secret Verification Upgrade
1. **User Session Issuance (`POST /api/v1/auth/session` or `/api/v1/auth/login`):**
   - Authenticate `identifier` (`username` or `email`) + `password` on the server against `users/{username}`.
   - Support gradual migration from legacy plaintext `passwordHash` / `withdrawalPin` fields to salted server-side hashes (`Argon2id` or `bcrypt`, e.g., stored in a server-only collection such as `user_secrets/{username}`).
   - Issue a signed, short-lived **`ZELOX_USER_SESSION_TOKEN`** (JWT / HMAC or opaque server session) containing `sub = canonical_username`, `iat`, `exp`.
   - Validate this user token on protected user endpoints (and when upgrading `POST /api/v1/withdrawals/create`).
2. **Never trust client-supplied `username` alone** on sensitive endpoints; always derive `zelox_username` from the verified `Authorization: Bearer <ZELOX_USER_SESSION_TOKEN>` header.

---

## 4. Telegram Account Linking API Contract (End-to-End)

### Rules
- Password / Withdrawal PIN must **NEVER** be entered in Telegram.
- Approval happens **only inside the signed-in Zelox Android app**, verified on Vercel.
- Challenges are **single-use**, **5-minute TTL**, bound to Telegram's numeric `from.id`, and committed in an **atomic Firestore transaction**.
- All app responses containing auth or challenge state must return `Cache-Control: no-store`.

### Endpoint A: Create Linking Challenge (Bot Server -> Vercel)
- **Method & Path:** `POST /api/v1/telegram/link/challenges`
- **Auth Header:** `Authorization: Bearer <BOT_SERVICE_TOKEN>` (server-to-server secret, never in Android app)
- **Request JSON:**
  ```json
  {
    "telegram_user_id": "123456789",
    "telegram_username": "victor_tg",
    "telegram_display_name": "Victor",
    "idempotency_key": "8d4c6e3b-4a3e-4b2e-9a10-123456789abc"
  }
  ```
- **Server Behavior:**
  - Reject `409 TELEGRAM_ALREADY_LINKED` if `telegram_locks/{telegram_user_id}` already exists.
  - Rate-limit per `telegram_user_id` (e.g., max 5 challenges / 15 min) and invalidate prior `PENDING` challenges for the same `telegram_user_id`.
  - Generate CSPRNG `challenge_id` (UUID v4) and high-entropy short fallback `linking_code` (e.g., 8–10 uppercase alphanumeric chars, stored hashed via SHA-256).
  - Store in `telegram_link_challenges/{challenge_id}`:
    - `challengeId`, `codeHash`, `telegramUserId`, `telegramUsername`, `telegramDisplayName`
    - `status: "PENDING"`, `failedAttempts: 0`, `maxAttempts: 5`
    - `createdAt`, `expiresAt` (`now + 300_000 ms`), `consumedAt: null`, `approvedUsername: null`
- **Response `201 Created`:**
  ```json
  {
    "challenge_id": "0f2e6a1c-9b8d-4e3f-8c1a-7e6d5c4b3a21",
    "linking_code": "K9M4P7X2Q8",
    "app_deep_link": "zelox://link-telegram?challenge_id=0f2e6a1c-9b8d-4e3f-8c1a-7e6d5c4b3a21",
    "expires_at": 1796793600000,
    "ttl_seconds": 300
  }
  ```

### Endpoint B: Inspect Challenge Before Approval (Zelox App -> Vercel)
- **Method & Path:** `GET /api/v1/telegram/link/challenges/{challenge_id_or_code}`
- **Auth Header:** `Authorization: Bearer <ZELOX_USER_SESSION_TOKEN>`
- **Server Behavior:**
  - Verify `ZELOX_USER_SESSION_TOKEN` -> `zelox_username`.
  - Reject `409 ACCOUNT_ALREADY_LINKED` if `users/{zelox_username}.boundTelegramId` is already set.
  - Lookup challenge by `challenge_id` or `SHA256(normalized_code)`.
  - Return `404` if missing, `410 CHALLENGE_EXPIRED` if `expiresAt <= now`, `409 CHALLENGE_ALREADY_USED` if `status !== "PENDING"`.
- **Response `200 OK`:**
  ```json
  {
    "challenge_id": "0f2e6a1c-9b8d-4e3f-8c1a-7e6d5c4b3a21",
    "status": "PENDING",
    "telegram_user_id_masked": "***6789",
    "telegram_username": "victor_tg",
    "telegram_display_name": "Victor",
    "expires_at": 1796793600000
  }
  ```

### Endpoint C: Approve Challenge Inside Zelox (Zelox App -> Vercel)
- **Method & Path:** `POST /api/v1/telegram/link/challenges/{challenge_id}/approve`
- **Auth Header:** `Authorization: Bearer <ZELOX_USER_SESSION_TOKEN>`
- **Request JSON:**
  ```json
  {
    "verification_secret": "<withdrawalPin or account password>",
    "secret_type": "WITHDRAWAL_PIN",
    "confirm_telegram_match": true
  }
  ```
- **Server Behavior:**
  1. Verify `ZELOX_USER_SESSION_TOKEN` -> `zelox_username`. Reject `403` if `isDeactivated` or `isWithdrawalLocked`.
  2. Require `confirm_telegram_match === true`.
  3. Verify `verification_secret` on the server against the hashed `withdrawalPin` (when `secret_type == "WITHDRAWAL_PIN"`) or hashed login password (when `"ACCOUNT_PASSWORD"`).
     - On wrong secret: atomically increment `failedAttempts`; if `failedAttempts >= maxAttempts`, set `status = "LOCKED"` and return `423 CHALLENGE_LOCKED`; otherwise return `401 INVALID_CREDENTIALS` with `attempts_remaining`.
  4. In one Firestore `runTransaction`:
     - Re-read `telegram_link_challenges/{challenge_id}`, `users/{zelox_username}`, and `telegram_locks/{telegramUserId}`.
     - Ensure `challenge.status === "PENDING"` and `challenge.expiresAt > now` (else `409` / `410`).
     - Ensure `users/{zelox_username}.boundTelegramId` is empty and `telegram_locks/{telegramUserId}` does not exist; if conflict, log to `telegram_fraud_logs` and return `409`.
     - Update challenge: `status = "APPROVED"`, `approvedUsername = zelox_username`, `consumedAt = now`.
     - Update `users/{zelox_username}`: `boundTelegramId = telegramUserId`, `isWithdrawalActivated = true`, `withdrawalActivatedAt = now`, `updatedAt = now`.
     - Create `telegram_locks/{telegramUserId}`: `{ username: zelox_username, telegramId: telegramUserId, telegramUsername, linkedAt: now }`.
- **Response `200 OK`:**
  ```json
  {
    "challenge_id": "0f2e6a1c-9b8d-4e3f-8c1a-7e6d5c4b3a21",
    "status": "APPROVED",
    "zelox_username": "victor_node",
    "telegram_username": "victor_tg",
    "linked_at": 1796793420000
  }
  ```

### Endpoint D: Cancel Challenge (Zelox App -> Vercel)
- **Method & Path:** `POST /api/v1/telegram/link/challenges/{challenge_id}/cancel`
- **Auth Header:** `Authorization: Bearer <ZELOX_USER_SESSION_TOKEN>`
- Transitions `PENDING` -> `CANCELLED` (single-use termination).

### Endpoint E: Bot Status Poll or Signed Webhook (Bot <-> Vercel)
- **Poll:** `GET /api/v1/telegram/link/challenges/{challenge_id}` with `Authorization: Bearer <BOT_SERVICE_TOKEN>`
- **Webhook (optional):** `POST <BOT_WEBHOOK_URL>` signed with `X-Zelox-Timestamp` + `X-Zelox-Signature: HMAC-SHA256(WEBHOOK_SECRET, timestamp + "." + rawBody)`
- **Response / Webhook JSON:**
  ```json
  {
    "challenge_id": "0f2e6a1c-9b8d-4e3f-8c1a-7e6d5c4b3a21",
    "status": "APPROVED",
    "telegram_user_id": "123456789",
    "zelox_username": "victor_node",
    "approved_at": 1796793420000
  }
  ```
  - Only expose `zelox_username` when `status === "APPROVED"`. Never return PINs, passwords, tokens, or bank details to the bot.

---

## 5. Telegram Bot Behavior
- On `/start` or `/link`:
  - Read Telegram's authenticated `message.from.id` (never trust a typed `@username` as identity).
  - Call Endpoint A (`POST /api/v1/telegram/link/challenges`).
  - Reply with the `app_deep_link` button/URL and the fallback `linking_code` plus expiry countdown (5 minutes).
  - Explicitly warn the user: *"Never type your Zelox password or withdrawal PIN in Telegram. Open the Zelox app to approve."*
- Once Endpoint E reports `APPROVED`, confirm to the user in Telegram that their Zelox account `@<zelox_username>` is linked.
- Remove or disable the old unauthenticated `/activate <username>` flow once this flow is live.

---

## 6. Required Deliverables Back From Vercel
Once deployed, return an integration summary containing:
1. Exact deployed endpoint paths, request/response field names, and HTTP error codes (including user login/session endpoint).
2. Exact deep-link URL format (`zelox://link-telegram?...` or `https://...`) so the Android manifest & Navigation graph can match it.
3. Confirmation of `secret_type` enforced (`WITHDRAWAL_PIN`, `ACCOUNT_PASSWORD`, or both).
