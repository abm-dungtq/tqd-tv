# AGENTS.md — Self-Hosting & Deployment Playbook for User AI Agents

If a user forked or cloned this repository and asked you to set up **TQD KidGuard / TQD-TV** on their own Cloudflare account and Android devices, follow this exact playbook.

> [!CAUTION]
> **Secret & Key Hygiene:** NEVER commit, print, or echo API tokens, Telegram bot tokens, Chat IDs, Cloudflare Account IDs, keystore passwords, `phone-kids/keystore.properties`, or `.jks`/`.keystore` files in Git commits, terminal output, or documentation.

---

## 1. Prerequisites to Verify First

Check what tools exist on the user's machine before editing:
- **Node.js 20+** and **Wrangler CLI** (`npx wrangler --version`, authenticated via `npx wrangler login` or CI env `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID`).
- **JDK 17** (`JAVA_HOME` + `keytool`) and **Android SDK** (Build-Tools / Platform `android-34` + `adb`).
- **Git** (`git` & optional `gh` CLI).
- **Windows PowerShell 5.1 caveats:** Never chain commands with `&&` or `||` (use `;` and check `$LASTEXITCODE`). Keep ADB authorization stable by starting a persistent daemon (`adb.exe nodaemon server`) if short-lived commands drop the RSA prompt.

---

## 2. Inputs to Collect from the User Before Editing

Ask only for what isn't already known:
1. **Backend public URL (`<YOUR_DOMAIN>`):** Either a custom Cloudflare domain (e.g. `kids.yourdomain.com`) OR a free Cloudflare Workers subdomain (`<worker-name>.<subdomain>.workers.dev`).
2. **User's GitHub fork (`<YOUR_OWNER>/<YOUR_REPO>`):** Needed so OTA redirects (`/phone.apk`, `/tablet.apk`, `/tv.apk`) pull the user's own signed APKs from GitHub Raw.
3. **Target Android devices:** Phone (`phone-kids/`), Tablet (`launcher/tablet/`), and/or Smart TV (`launcher/app/`), plus USB/Wi-Fi ADB access if you will install directly.
4. **Optional Telegram approval bot:** Instruct the user to enter their Telegram Bot Token & Chat ID **only inside the deployed Web UI (`📊 Thống kê → Cài đặt Telegram`)** — never store them in files or code.

---

## 3. Exact Customization Map for a Self-Hosted Fork

Update **these 5 places** cleanly (replace upstream URLs/IDs with the user's own values):

| File | What to Replace | Purpose |
| :--- | :--- | :--- |
| `cloudflare-worker/wrangler.toml` | Copy from `cloudflare-worker/wrangler.example.toml`: set unique `name`, new `database_id` from `wrangler d1 create`, and either set `routes` to user's custom domain or leave `routes` commented for `*.workers.dev`. | Binds Worker + user's own D1 database (`tqd_parental_db`). |
| `cloudflare-worker/build-worker.mjs` | Line 47: update `apkUrl` base from `https://tv.tqd.me/` to `https://<YOUR_DOMAIN>/`. | Emits correct `apkUrl` into `releases/version.json` & `worker.js`. |
| `cloudflare-worker/src/api.js` | 1) Fallback `apkUrl` constants (lines 13, 24)<br>2) Raw APK redirects `/phone.apk`, `/tablet.apk`, `/tv.apk` (lines 897, 909, 915) -> `https://raw.githubusercontent.com/<YOUR_OWNER>/<YOUR_REPO>/main/releases/...`<br>3) Telegram HTML links & `setWebhook` URL (lines 1583, 1757, 1785, 2142, 2236) -> `https://<YOUR_DOMAIN>` | Ensures OTA redirects, `/api/app/latest`, and Telegram callbacks point to the user's own fork/domain. *(Note: the **first** account registered on a fresh D1 DB automatically receives `role = 'admin'`; no username edit needed.)* |
| `phone-kids/app/src/main/java/com/tqd/kidsphone/ApiClient.java` | Line 22: change `BASE_URL` to `"https://<YOUR_DOMAIN>"`. | Points the Android Phone app to the user's Cloudflare backend. |
| `launcher/tablet/src/main/java/com/gathin/tabletguard/ApiClient.java` | Line 22: change `BASE_URL` to `"https://<YOUR_DOMAIN>"` *(if deploying Tablet Guard)*. | Points the Tablet app to the user's Cloudflare backend. |

---

## 4. End-to-End Automated Setup Sequence

Execute these steps **in order** (notably, Git push of `releases/*.apk` must happen before or alongside `wrangler deploy` so `/phone.apk` matches `version.json` SHA-256):

### Step A — Provision Cloudflare D1 Database & Apply Schema
```bash
cd cloudflare-worker
npx wrangler login
npx wrangler d1 create tqd-parental-db
# Copy the returned database_id into cloudflare-worker/wrangler.toml
npx wrangler d1 execute tqd-parental-db --remote --file=schema.sql
```

### Step B — Generate Persistent Release Keystore (OUTSIDE Git)
A persistent keystore guarantees OTA auto-updates work seamlessly across machines and future builds.
1. Generate a 25-year RSA 2048 keystore outside the repo (for example `~/.tqd-secrets/kidguard-release.jks` or `C:\TQD\.secrets\kidguard-release.jks`) with a strong random password generated in memory (**do NOT print the password**).
2. Create gitignored `phone-kids/keystore.properties` from `phone-kids/keystore.properties.example`:
   ```properties
   storeFile=/ABSOLUTE/PATH/OUTSIDE/REPO/kidguard-release.jks
   storePassword=<SECRET_IN_MEMORY_NEVER_ECHO>
   keyAlias=tqd_kidguard
   keyPassword=<SECRET_IN_MEMORY_NEVER_ECHO>
   ```
3. Verify `git status --short` does **NOT** show `keystore.properties` or any `.jks` file.

### Step C — Build Signed Android Release APK
- **Linux / macOS:**
  ```bash
  cd phone-kids
  ./gradlew assembleRelease
  cp app/build/outputs/apk/release/app-release.apk ../releases/tqd-kids-phone.apk
  ```
- **Windows PowerShell 5.1** (if `gradlew.bat` is absent in `phone-kids/`):
  ```powershell
  cd phone-kids
  & "$env:JAVA_HOME\bin\java.exe" -Xmx1536m "-Dorg.gradle.appname=gradlew" -classpath "gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain assembleRelease
  Copy-Item "app\build\outputs\apk\release\app-release.apk" "..\releases\tqd-kids-phone.apk" -Force
  ```
- Confirm release signing via `keytool -printcert -jarfile app/build/outputs/apk/release/app-release.apk` (must NOT show `Android Debug`).

### Step D — Bundle Worker & Run All 17 E2E Tests
```bash
node cloudflare-worker/build-worker.mjs
node cloudflare-worker/test-api.mjs
```
Require exit code `0` (`ALL 17 END-TO-END WORKER + D1 TEST GROUPS PASSED!`) before continuing.

### Step E — Pre-Commit Secret Scan & Push to User's GitHub Fork
Run this regex check against staged files before every commit:
```bash
git diff --cached --name-only -z --diff-filter=ACMR \
  | xargs -0 git grep --cached -nE '(AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|(^|[^A-Za-z0-9])sk-(proj-|live_|test_)?[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{35}|[0-9]{8,10}:[A-Za-z0-9_-]{35}|[a-z][a-z0-9+.-]*://[^/[:space:]:@]+:[^/[:space:]@]+@)' -- \
  | cut -d: -f1,2
```
Confirm zero secret hits, then commit and push `origin main`.

### Step F — Deploy Cloudflare Worker & Verify 4 Live Health Checks
```bash
cd cloudflare-worker
npx wrangler deploy
```
Verify **all 4 checks** against `https://<YOUR_DOMAIN>` before reporting `healthy`:
1. `GET https://<YOUR_DOMAIN>/` → HTTP `200` (contains `tabRewards`).
2. `GET https://<YOUR_DOMAIN>/api/app/latest` → HTTP `200` (`phone.versionCode == 9`, `sizeBytes` & `sha256` match `releases/version.json`).
3. `GET https://<YOUR_DOMAIN>/phone.apk` (or raw APK URL at pushed commit) → HTTP `200`, byte length matches `sizeBytes`.
4. `GET https://<YOUR_DOMAIN>/api/proofs/1/image` (unauthenticated) → HTTP `401`.

### Step G — Install on Child's Android Phone & Bootstrap v4.0 Permissions
Run `./scripts/install-phone-kids.sh <SERIAL>` (or equivalent ADB commands):
- If upgrading from an older APK signed with a different keystore (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`), uninstall the old package first (`adb uninstall com.tqd.kidsphone`; deactivate Device Admin first if `DELETE_FAILED_DEVICE_POLICY_MANAGER` occurs).
- Ensure all v4.0 permissions are granted: `CALL_PHONE`, `CAMERA`, `GET_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`, `REQUEST_INSTALL_PACKAGES`, `CallNotificationListenerService` (`cmd notification allow_listener`), `KioskAccessibilityService`, and `set-home-activity`.
- Launch `com.tqd.kidsphone/.MainActivity --ez enter_kids_mode true` and verify zero crashes in `logcat` + `KidsGuardService` running (`isForeground=true`).

### Step H — Final User Onboarding
1. Ask the user to open `https://<YOUR_DOMAIN>` and register the **first account** (automatically promoted to `admin`), then pair the phone using its 6-digit pairing code.
2. In `📱 Ứng dụng`, enter Dad/Mom phone numbers, labels, daily quota, bedtime, and Zalo call rules.
3. (Optional) In `📊 Thống kê → Telegram`, paste Bot Token + Chat ID from `@BotFather` for 1-tap photo proof approval.
4. Remind the user to back up their external `.jks` keystore + `keystore.properties` safely outside Git, and on Huawei/Xiaomi/OPPO disable battery optimization / enable Autostart for `TQD KidGuard`.

---

## 5. Non-Negotiable Security & Kiosk Invariants

Future edits MUST preserve these protections:
- **Never allowlist `com.android.contacts`** — OEM Contacts exposes Settings, Huawei/Google Account, and SMS escapes; parent calling uses `Intent.ACTION_CALL` straight to `com.android.incallui`.
- **Never use `AudioManager.MODE_IN_COMMUNICATION`** to pause the screen-time timer or hide Kiosk lock — Roblox/Free Fire voice chat triggers that mode and allows unlimited free play.
- **Never expose `/api/proofs/:id/image` without parent session auth** (`401` unauthenticated, `404` cross-user).
- **Never restore system camera intents** (`INTENT_ACTION_STILL_IMAGE_CAMERA`) in Kids Mode — `HomeworkCameraActivity` keeps capture in-app without writing to DCIM/Gallery.
- **Preserve lock-safe OTA bypass** in `KidsGuardService` (`allowedInstaller` hides `lockView` and returns during active `update_bypass_until_ms`).
