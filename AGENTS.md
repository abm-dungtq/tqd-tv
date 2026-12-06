# AGENTS.md — Self-Hosting & Multi-Platform Deployment Playbook for User AI Agents

If a user forked or cloned this repository and asked you to set up **TQD KidGuard / TQD-TV** on **their own infrastructure** (Docker, Node.js on VPS/Home Server/NAS/Raspberry Pi, Railway, Render, Fly.io, Coolify, Cloud Run, **OR** Cloudflare Workers + D1, **OR** LAN/Existing Server), follow this exact playbook. Never force Cloudflare if the user prefers self-hosting elsewhere.

> [!CAUTION]
> **Secret & Key Hygiene:** NEVER commit, print, or echo API tokens, Telegram bot tokens, Chat IDs, Cloudflare Account IDs, keystore passwords, `phone-kids/keystore.properties`, or `.jks`/`.keystore` files in Git commits, terminal output, or documentation.

---

## 1. Prerequisites to Verify First

Check what tools exist on the user's machine before editing:
- **For Option 1 (Node.js / Docker Self-Host):** Node.js 22+ (with built-in `node:sqlite`) and/or Docker (`docker compose`). Zero Cloudflare account or npm dependencies required.
- **For Option 2 (Cloudflare Workers + D1):** Node.js 20+ and **Wrangler CLI** (`npx wrangler --version`, authenticated via `npx wrangler login` or CI env `CLOUDFLARE_API_TOKEN` + `CLOUDFLARE_ACCOUNT_ID`).
- **JDK 17** (`JAVA_HOME` + `keytool`) and **Android SDK** (Build-Tools / Platform `android-34` + `adb`).
- **Git** (`git` & optional `gh` CLI).
- **Windows PowerShell 5.1 caveats:** Never chain commands with `&&` or `||` (use `;` and check `$LASTEXITCODE`). Keep ADB authorization stable by starting a persistent daemon (`adb.exe nodaemon server`) if short-lived commands drop the RSA prompt.

---

## 2. Inputs to Collect from the User Before Editing

Ask only for what isn't already known:
1. **Hosting choice (USER CHOICE — never force Cloudflare):**
   - **Option 1 — Self-Host Node.js 22+ / Docker (`server/node-server.mjs`, `Dockerfile`, `docker-compose.yml`):** Best for VPS, Mini PC, Synology/TrueNAS NAS, Raspberry Pi, Railway, Render, Fly.io, Coolify, Dokploy, or Google Cloud Run. Uses local SQLite (`./data/tqd-parental.db`) and serves APKs directly from `releases/`. Note: Android 9+ enforces HTTPS for `ApiClient.BASE_URL` unless the user puts Caddy/Nginx/Cloudflare Tunnel/Tailscale Funnel/PaaS HTTPS in front of port `8787` (or explicitly adds `android:usesCleartextTraffic="true"` for trusted home LAN only).
   - **Option 2 — Cloudflare Workers + D1:** Serverless free tier using `cloudflare-worker/wrangler.toml`.
   - **Option 3 — No Backend / Existing Server / Local TV Only:** Build/install APKs pointing to an existing backend URL, or use Smart TV Launcher's local Wi-Fi remote (`http://<TV-IP>:8686`).
2. **Backend public URL (`<YOUR_DOMAIN>`):** e.g. `https://kids.yourdomain.com`, PaaS URL (`https://yourapp.up.railway.app`), or `https://<worker>.<subdomain>.workers.dev`.
3. **User's GitHub fork (`<YOUR_OWNER>/<YOUR_REPO>`):** Optional for Option 1 (since Node/Docker serves `releases/*.apk` directly from disk!), required for Option 2 OTA redirects (`/phone.apk`, `/tablet.apk`, `/tv.apk`).
4. **Target Android devices:** Phone (`phone-kids/`), Tablet (`launcher/tablet/`), and/or Smart TV (`launcher/app/`), plus USB/Wi-Fi ADB access if you will install directly.
5. **Optional Telegram approval bot:** Instruct the user to enter their Telegram Bot Token & Chat ID **only inside the deployed Web UI (`📊 Thống kê → Cài đặt Telegram`)** — never store them in files or code.

---

## 3. Exact Customization Map for a Self-Hosted Instance

Update **these clean places** depending on the chosen hosting option:

| File | Option 1 (Node/Docker/PaaS) | Option 2 (Cloudflare Workers + D1) | Purpose |
| :--- | :--- | :--- | :--- |
| `PUBLIC_BASE_URL` & `GITHUB_RAW_BASE` | Set env `PUBLIC_BASE_URL=https://<YOUR_DOMAIN>` in `docker-compose.yml` or PaaS env (or auto-detected from `X-Forwarded-Proto` + `Host`). | Copy `cloudflare-worker/wrangler.example.toml` -> `wrangler.toml`; set `name`, `database_id` from `wrangler d1 create`, optional `routes`, and `[vars]` `PUBLIC_BASE_URL` + `GITHUB_RAW_BASE`. *(No manual edits to `src/api.js` needed!)* | Sets Telegram webhook callback, `/api/app/latest` `apkUrl`, and APK redirects automatically. |
| `cloudflare-worker/build-worker.mjs` | Optional (reads local APK SHA-256 into `worker.js` / `version.json`). | Same: run after updating APK so SHA-256 matches `releases/*.apk`. | Keeps `worker.js` & `version.json` in sync with signed APKs. |
| `phone-kids/app/src/main/java/com/tqd/kidsphone/ApiClient.java` | Line 22: change `BASE_URL` to `"https://<YOUR_DOMAIN>"`. | Line 22: change `BASE_URL` to `"https://<YOUR_DOMAIN>"`. | Points the Android Phone app to the user's own backend. |
| `launcher/tablet/src/main/java/com/gathin/tabletguard/ApiClient.java` | Line 22: change `BASE_URL` to `"https://<YOUR_DOMAIN>"` *(if deploying Tablet Guard)*. | Line 22: change `BASE_URL` to `"https://<YOUR_DOMAIN>"`. | Points the Tablet app to the user's own backend. |

*(Note: In both Option 1 SQLite and Option 2 D1, the **first** account registered on a fresh database automatically receives `role = 'admin'` — no hardcoded username edit needed.)*

---

## 4. End-to-End Automated Setup Sequence

### Step A — Provision Backend Hosting (Pick Option 1 OR Option 2)

#### Option 1: Docker / Node.js 22+ / VPS / Railway / Render / Fly.io (No Cloudflare needed)
- **Docker Compose (VPS / Mini PC / NAS / Coolify / Dokploy):**
  ```bash
  PUBLIC_BASE_URL=https://<YOUR_DOMAIN> docker compose up -d --build
  ```
- **Bare Node.js 22+ (with reverse proxy Caddy/Nginx/Tailscale Funnel providing HTTPS):**
  ```bash
  PORT=8787 DB_PATH=./data/tqd-parental.db PUBLIC_BASE_URL=https://<YOUR_DOMAIN> node server/node-server.mjs
  ```
- SQLite database schema auto-initializes on first request and stores data in `./data/tqd-parental.db` (gitignored).

#### Option 2: Cloudflare Workers + D1
```bash
cd cloudflare-worker
npx wrangler login
npx wrangler d1 create tqd-parental-db
# Copy returned database_id + [vars] PUBLIC_BASE_URL / GITHUB_RAW_BASE into cloudflare-worker/wrangler.toml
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

### Step D — Bundle & Run Both E2E Test Suites
```bash
node cloudflare-worker/build-worker.mjs
node server/test-node-server.mjs
node cloudflare-worker/test-api.mjs
```
Require exit code `0` (`ALL STANDALONE NODE + SQLITE E2E CHECKS PASSED!` & `ALL 17 END-TO-END WORKER + D1 TEST GROUPS PASSED!`) before continuing.

### Step E — Pre-Commit Secret Scan & Push to User's GitHub Fork
Run this regex check against staged files before every commit:
```bash
git diff --cached --name-only -z --diff-filter=ACMR \
  | xargs -0 git grep --cached -nE '(AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|(^|[^A-Za-z0-9])sk-(proj-|live_|test_)?[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{35}|[0-9]{8,10}:[A-Za-z0-9_-]{35}|[a-z][a-z0-9+.-]*://[^/[:space:]:@]+:[^/[:space:]@]+@)' -- \
  | cut -d: -f1,2
```
Confirm zero secret hits, then commit and push `origin main`.

### Step F — Start / Deploy Chosen Backend & Verify 4 Live Health Checks
- **Option 1 (Node/Docker/PaaS):** ensure your container/service is running with `PUBLIC_BASE_URL=https://<YOUR_DOMAIN>` (and HTTPS reverse proxy ready).
- **Option 2 (Cloudflare):**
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
