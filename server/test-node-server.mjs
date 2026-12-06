#!/usr/bin/env node
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { startServer } from "./node-server.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.dirname(__dirname);

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "tqd-node-e2e-"));
const dbPath = path.join(tmpDir, "test.db");

let inst;
try {
  inst = await startServer({
    host: "127.0.0.1",
    port: 0,
    dbPath,
    publicBaseUrl: "https://kids.local.test"
  });

  const base = inst.baseUrl;

  // 1. UI & User Guide routes
  const rRoot = await fetch(`${base}/`);
  assert.equal(rRoot.status, 200);
  const rootHtml = await rRoot.text();
  assert.ok(rootHtml.includes("tabRewards"), "Web UI should include tabRewards");

  const rGuide = await fetch(`${base}/huongdan.html`);
  assert.equal(rGuide.status, 200);
  const guideHtml = await rGuide.text();
  assert.ok(guideHtml.includes("v4.0"), "Guide HTML should contain v4.0");

  // 2. Dynamic PUBLIC_BASE_URL release metadata & direct local APK download
  const rLatest = await fetch(`${base}/api/app/latest`);
  assert.equal(rLatest.status, 200);
  const latestJson = await rLatest.json();
  assert.equal(latestJson.phone.apkUrl, "https://kids.local.test/phone.apk?v=" + latestJson.phone.versionCode);

  const localPhoneSize = fs.statSync(path.join(repoRoot, "releases", "tqd-kids-phone.apk")).size;
  const rApk = await fetch(`${base}/phone.apk`);
  assert.equal(rApk.status, 200);
  const apkBytes = Buffer.from(await rApk.arrayBuffer());
  assert.equal(apkBytes.length, localPhoneSize, "Standalone server should stream local phone APK cleanly");

  // 3. First user registration auto-promoted to admin
  const rReg = await fetch(`${base}/api/auth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ username: "parent1", password: "Password123!", displayName: "Ba Test", defaultPin: "1601" })
  });
  assert.equal(rReg.status, 200);
  const regJson = await rReg.json();
  assert.equal(regJson.ok, true);
  assert.equal(regJson.user.role, "admin");
  const parentToken = regJson.token;
  assert.ok(parentToken);

  // 4. Register device, pair, and sync
  const rDev = await fetch(`${base}/api/device/register-code`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ deviceId: "node_e2e_phone_1", pairingCode: "112233", deviceType: "phone", model: "TestPhone" })
  });
  assert.equal(rDev.status, 200);
  const devJson = await rDev.json();
  const deviceToken = devJson.deviceToken;
  assert.ok(deviceToken);

  const rPair = await fetch(`${base}/api/devices/pair`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${parentToken}` },
    body: JSON.stringify({ pairingCode: "112233", deviceName: "Phone Be", deviceType: "phone" })
  });
  assert.equal(rPair.status, 200);

  const rSync = await fetch(`${base}/api/device/sync`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Device-Token": deviceToken },
    body: JSON.stringify({ deviceId: "node_e2e_phone_1", batteryLevel: 85, remainingSec: 600, screenOn: true, usedTodayMin: 10 })
  });
  assert.equal(rSync.status, 200);
  const syncJson = await rSync.json();
  assert.equal(syncJson.latestRelease.apkUrl, "https://kids.local.test/phone.apk?v=" + latestJson.phone.versionCode);

  // 5. Quiz submit (pass -> +5 min + 2 stars for 5/5)
  const rQuiz = await fetch(`${base}/api/device/quiz-submit`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Device-Token": deviceToken },
    body: JSON.stringify({ deviceId: "node_e2e_phone_1", subject: "math", grade: 3, correctCount: 5, totalQuestions: 5 })
  });
  assert.equal(rQuiz.status, 200);
  const quizJson = await rQuiz.json();
  assert.equal(quizJson.passed, true);
  assert.equal(quizJson.grantedMinutes, 5);
  assert.equal(quizJson.starsEarned, 2);

  // 6. Homework photo proof upload -> strict auth image fetch -> atomic resolve
  const fakeJpegB64 = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0x00, 0xff, 0xd9]).toString("base64");
  const rProof = await fetch(`${base}/api/device/submit-proof`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Device-Token": deviceToken },
    body: JSON.stringify({ deviceId: "node_e2e_phone_1", title: "Bài tập Toán", note: "Đã làm xong", photoBase64: fakeJpegB64 })
  });
  assert.equal(rProof.status, 200);
  const proofJson = await rProof.json();
  assert.ok(proofJson.proofId);

  const rImgUnauth = await fetch(`${base}/api/proofs/${proofJson.proofId}/image`);
  assert.equal(rImgUnauth.status, 401);

  const rImgAuth = await fetch(`${base}/api/proofs/${proofJson.proofId}/image`, {
    headers: { Authorization: `Bearer ${parentToken}` }
  });
  assert.equal(rImgAuth.status, 200);
  assert.equal(Buffer.from(await rImgAuth.arrayBuffer()).toString("base64"), fakeJpegB64);

  const rRes1 = await fetch(`${base}/api/proofs/resolve`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${parentToken}` },
    body: JSON.stringify({ proofId: proofJson.proofId, action: "approve", minutes: 15, note: "Giỏi lắm" })
  });
  assert.equal(rRes1.status, 200);

  const rRes2 = await fetch(`${base}/api/proofs/resolve`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${parentToken}` },
    body: JSON.stringify({ proofId: proofJson.proofId, action: "approve", minutes: 15, note: "Dup" })
  });
  assert.equal(rRes2.status, 409);

  console.log("ALL STANDALONE NODE + SQLITE E2E CHECKS PASSED!");
} finally {
  if (inst) await inst.close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
}
