const assert = require("assert");
const crypto = require("crypto");
const { spawn } = require("child_process");
const path = require("path");

const PORT = 18787;
const KEY = "VSOP-TESTKEY1234";
const BASE = `http://127.0.0.1:${PORT}`;

async function waitHealth() {
  for (let i = 0; i < 30; i++) {
    try {
      const r = await fetch(`${BASE}/api/health`);
      if (r.ok) return;
    } catch (_) {}
    await new Promise((r) => setTimeout(r, 150));
  }
  throw new Error("Server failed to start");
}

async function run() {
  const proc = spawn(process.execPath, [path.join(__dirname, "server.js")], {
    env: { ...process.env, PORT: String(PORT), OPERATOR_KEY: KEY },
    stdio: ["ignore", "pipe", "pipe"]
  });

  try {
    await waitHealth();

    // 1. Unauthorized operator access rejected
    const unauth = await fetch(`${BASE}/api/operator/sessions`);
    assert.strictEqual(unauth.status, 403, "Expected 403 without key");

    // 2. Client registers Infinix session
    const regRes = await fetch(`${BASE}/api/client/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        connectionMode: "ADB",
        deviceInfo: {
          brand: "Infinix",
          manufacturer: "INFINIX MOBILITY LIMITED",
          model: "Infinix X689B",
          device: "Infinix-X689B",
          buildId: "X689B-H696JKM-R-GL-230606V329",
          androidVersion: "11",
          hardware: "mt6768",
          bootloaderLocked: "1",
          slotSuffix: "_b",
          hasInitBoot: false
        }
      })
    });
    assert.strictEqual(regRes.status, 200);
    const sess = await regRes.json();
    assert.match(sess.sessionId, /^\d{6}$/);
    assert.strictEqual(sess.verification.verdict, "MOBILE_OTG_READY");

    // 3. Operator reads session & uploads synthetic boot payload
    const opList = await fetch(`${BASE}/api/operator/sessions`, {
      headers: { "x-operator-key": KEY }
    }).then((r) => r.json());
    assert.strictEqual(opList.sessions.length, 1);
    assert.strictEqual(opList.sessions[0].verification.targetPartition, "boot_b");

    const samplePayload = crypto.randomBytes(65536);
    const expectedHash = crypto.createHash("sha256").update(samplePayload).digest("hex");

    const up = await fetch(`${BASE}/api/operator/upload?session=${sess.sessionId}&kind=boot&filename=magisk_patched.img`, {
      method: "POST",
      headers: { "x-operator-key": KEY, "Content-Type": "application/octet-stream" },
      body: samplePayload
    }).then((r) => r.json());
    assert.strictEqual(up.sha256, expectedHash);

    // 4. Operator queues flash command while client polls
    const pollPromise = fetch(`${BASE}/api/client/poll?session=${sess.sessionId}&secret=${sess.secret}`).then((r) => r.json());
    await new Promise((r) => setTimeout(r, 100));

    const q = await fetch(`${BASE}/api/operator/command`, {
      method: "POST",
      headers: { "x-operator-key": KEY, "Content-Type": "application/json" },
      body: JSON.stringify({
        sessionId: sess.sessionId,
        action: "fastboot_flash_boot",
        params: { payloadId: up.payloadId, partition: "boot_b", sha256: up.sha256 }
      })
    }).then((r) => r.json());
    assert.strictEqual(q.ok, true);

    const pollData = await pollPromise;
    assert.strictEqual(pollData.hasCommand, true);
    assert.strictEqual(pollData.command.action, "fastboot_flash_boot");

    // 5. Client streams payload & checks SHA-256
    const dlBuf = Buffer.from(
      await fetch(`${BASE}/api/client/payload?session=${sess.sessionId}&secret=${sess.secret}&payloadId=${up.payloadId}`).then((r) => r.arrayBuffer())
    );
    const dlHash = crypto.createHash("sha256").update(dlBuf).digest("hex");
    assert.strictEqual(dlHash, expectedHash);

    // 6. Client posts completion event
    const ev = await fetch(`${BASE}/api/client/event`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        sessionId: sess.sessionId,
        secret: sess.secret,
        type: "JOB_RESULT",
        jobId: pollData.command.jobId,
        ok: true,
        progress: 100,
        statusText: "Root Flash Complete",
        message: "Flashed boot_b successfully"
      })
    }).then((r) => r.json());
    assert.strictEqual(ev.ok, true);

    // 7. Samsung NEEDS_PC classification check
    const sam = await fetch(`${BASE}/api/client/session`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        connectionMode: "ADB",
        deviceInfo: { brand: "Samsung", model: "SM-A525F", bootloaderLocked: "1" }
      })
    }).then((r) => r.json());
    assert.strictEqual(sam.verification.verdict, "NEEDS_PC");

    console.log("ALL RELAY & VERIFIER TESTS PASSED");
  } finally {
    proc.kill();
  }
}

run().catch((e) => {
  console.error(e);
  process.exit(1);
});
