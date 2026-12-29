# Zelox Android Source — Export & Firestore Collections Reference

> **Security & Sanitization Notice**
> - This export excludes `.env`, `local.properties`, `debug.keystore`, `debug.keystore.base64`, `app/google-services.json`, service-account JSONs, and build/IDE directories.
> - Hardcoded Firebase project IDs, API keys, database IDs, and default admin access passcodes have been replaced with `YOUR_*` / `CHANGE_ME_*` placeholders in the exported source.
> - Production `firestore.rules` was **not modified** in the workspace and is included as-is for reference.
> - No real user data is included; `InvestmentRepository.seedMockMarketPlansIfNeeded()` only seeds a local placeholder `"admin"` user if none exists locally.

---

## 1. Key Source Files by Requested Feature

### Login & Session Verification
- `app/src/main/java/com/example/ui/InvestmentViewModel.kt` — `login(...)`, `register(...)`, `verifyEmailOtpAndProceed(...)`, `restoreUserFromBackup(...)`
- `app/src/main/java/com/example/data/InvestmentRepository.kt` — local credential lookup (`getUserOneShot`, `getUserByEmailOneShot`), Room persistence, and cloud restore merge
- `app/src/main/java/com/example/data/EmailOtpClient.kt` — `POST /api/v1/auth/send-otp`, `POST /api/v1/auth/verify-otp` (`SIGNUP`, `LOGIN_NEW_DEVICE`, `ADMIN_TEST`)
- `app/src/main/java/com/example/ui/screens/Screens.kt` — `LoginScreen`, `SignUpScreen`
- `app/src/main/java/com/example/ui/screens/PostLoginAuthLockScreen.kt` & `app/src/main/java/com/example/data/SecurityRepository.kt` — device PIN / Pattern / Face lock & encrypted local session storage

### Account Recovery, Cloud Restore, Password/PIN Reset & Decommission
*(Note: The app currently does not expose a self-service "Forgot Password" email reset flow; recovery is handled via cloud backup restore on login, admin-assisted credential updates, and account decommission archival.)*
- `app/src/main/java/com/example/ui/InvestmentViewModel.kt` — cloud restore during `login(...)`, `adminChangeUserPassword(...)`, `adminSetUserWithdrawalPin(...)`, `changeUserWithdrawalPin(...)`, `decommissionUserAccount(...)`
- `app/src/main/java/com/example/data/InvestmentRepository.kt` — `restoreUserFromBackup(...)`, `adminUpdateUserPassword(...)`, `updateUserWithdrawalPin(...)`, `decommissionUser(...)`
- `app/src/main/java/com/example/data/FirebaseFirestoreManager.kt` — `downloadUserBackup(...)`, `archiveDeletedAccount(...)`, `checkIsCredentialRestricted(...)`, `deleteActiveUser(...)`
- `app/src/main/java/com/example/ui/screens/AccountDecommissionSubTab.kt` & `app/src/main/java/com/example/ui/components/AdminDeletedAccountsTab.kt`

### Firestore Reads & Writes
- `app/src/main/java/com/example/data/FirebaseFirestoreManager.kt` — all direct `FirebaseFirestore` collection reads/writes
- `firebase-blueprint.json` — blueprint schema definitions (`User`, `AdminSettings`, `Transaction`)
- `firestore.rules` — current Firestore rules (unchanged)

### Withdrawals & Mandatory Payout Setup
- `app/src/main/java/com/example/data/ExternalPaymentGatewayClient.kt` & `ExternalPaymentGatewayModels.kt` — `POST /api/v1/withdrawals/create`, `GET /api/v1/withdrawals/status/{withdrawal_id}`
- `app/src/main/java/com/example/data/WithdrawalProfilePolicy.kt` — enforces withdrawal PIN, bank details, and bank-matching account `fullName`
- `app/src/main/java/com/example/ui/components/MandatoryPayoutSetupOverlay.kt` — mandatory setup modal blocking access until PIN, bank details, and matching name are saved
- `app/src/main/java/com/example/ui/screens/GatewayWithdrawalPanel.kt` — gateway withdrawal UI & status polling
- `app/src/main/java/com/example/data/InvestmentRepository.kt` — `withdrawCash(...)`, `validateWithdrawalPrerequisites(...)`, `completeMandatoryPayoutProfile(...)`
- `app/src/main/java/com/example/ui/InvestmentViewModel.kt` — `withdraw(...)`, `refreshGatewayWithdrawalStatus(...)`, `completeMandatoryPayoutProfile(...)`

### Telegram Linking & Anti-Fraud
- `app/src/main/java/com/example/data/TelegramActivationHelper.kt` — username normalization, `/activate` command formatting, deep-link builder (`https://t.me/<bot>?start=activate_<username>`)
- `app/src/main/java/com/example/ui/screens/Components.kt` — `WithdrawalActivationDialog`
- `app/src/main/java/com/example/ui/InvestmentViewModel.kt` — `checkWithdrawalActivationStatus(...)`, `adminUnlinkUserTelegram(...)`, `refreshTelegramFraudLogs(...)`
- `app/src/main/java/com/example/data/FirebaseFirestoreManager.kt` — `unlinkUserTelegramLock(...)`, `downloadTelegramFraudLogs(...)`
- `vercel-telegram-handoff/VERCEL_PROMPT_SPEC.md` & `ENV_CHECKLIST.env.example` — backend linking contract & environment checklist for the Telegram bot / Vercel gateway

---

## 2. Firestore Collections Used by Each Feature

All direct Firestore reads and writes in the Android client live in `app/src/main/java/com/example/data/FirebaseFirestoreManager.kt`.

| Feature | Firestore Collection(s) | Operations & Document Keys | Purpose |
| :--- | :--- | :--- | :--- |
| **Login & Cloud Session Restore** | `users`<br>`investments`<br>`transactions`<br>`restricted_credentials`<br>`deleted_accounts` | **Read** `users/{username}`, query `users` by `email` or `username`; **Read** `investments` & `transactions` where `username == targetUser`; **Read** `deleted_accounts/{username}` & `restricted_credentials/{username\|email}` | Restores full user profile, balances, withdrawal PIN, bank details, and history during login on a new/cleared device; blocks login/signup for decommissioned or restricted credentials. |
| **Account Recovery / Admin Password & PIN Reset / Backup Sync** | `users`<br>`investments`<br>`transactions` | **Write** (`SetOptions.merge()`) `users/{username}`, `investments/{username}_{id}_{planId}`, `transactions/{username}_{id}_{timestamp}` | Persists updated `passwordHash`, `withdrawalPin`, `fullName`, bank fields, `backupJson`, balances, contracts, and transactions via `saveUserBackup(...)` so changes survive reinstalls. |
| **Account Decommission (Permanent Delete)** | `deleted_accounts`<br>`restricted_credentials`<br>`users` | **Write** `deleted_accounts/{username}`, `restricted_credentials/{username}` & `restricted_credentials/{email}`; **Delete** `users/{username}`; **Read** all `deleted_accounts` (Admin) | Archives forensic snapshot of terminated account, blocks username/email reuse on future signup, and removes active `users` doc. |
| **Withdrawals & Mandatory Payout Setup** | `users`<br>`transactions`<br>`admin_settings` | **Write/Read** `users/{username}` (stores `withdrawalPin`, `bankName`, `accountNumber`, `accountName`, `fullName`, `cashBalance`, `isWithdrawalActivated`, `boundTelegramId`, `backupJson`); **Write/Read** `transactions/{username}_{id}_{timestamp}`; **Read/Write** `admin_settings/{key}` | Syncs mandatory payout profile & withdrawal PIN, records withdrawal transactions, and stores admin-configured withdrawal limits/gateway flags (`admin_settings`). Note: actual payout dispatch uses HTTPS calls to the Vercel gateway (`/api/v1/withdrawals/*`). |
| **Telegram Linking & Anti-Fraud** | `users`<br>`telegram_locks`<br>`telegram_fraud_logs` | **Read** `users/{username}` (`isWithdrawalActivated`, `boundTelegramId`, `withdrawalActivatedAt`); **Delete** `telegram_locks/{telegramId}` & **Update** `users/{username}` (`unlinkUserTelegramLock`); **Read** `telegram_fraud_logs` (ordered by `timestamp` desc, limit 100) | Android reads activation status written by the external bot/backend on `users/{username}`, lets admins revoke/unlink a Telegram lock (`telegram_locks` + `users`), and displays double-activation fraud attempts from `telegram_fraud_logs`. |
| **Transaction Disputes & Admin Sync** | `transaction_reports`<br>`admin_settings`<br>`users` | **Write/Read** `transaction_reports/{reportId}` (and query by `username`); **Read/Write** `admin_settings/{settingKey}` (including `ping_test`); **Read** all `users` (`downloadAllUsers`) | User transaction report submission/sync, connectivity check (`ping_test`), global admin configuration sync, and admin user table sync. |

### Collections Mentioned in `firestore.rules` / External Docs (Not Directly Written by `FirebaseFirestoreManager.kt`)
- `support_messages` — Declared in `firestore.rules`, currently stored locally in Room / `backupJson` on Android (`AdminSupportConversationsTab` fetches live tickets from the Vercel gateway `/api/admin/support/{ticketId}` instead).
- `notifications` — Declared in `firestore.rules` (and noted in `BACKEND_GATEWAY_HANDOFF.md` for optional backend payment-approval alerts); Android client stores notifications locally in Room / `backupJson`.
