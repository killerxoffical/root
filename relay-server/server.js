const http = require("http");
const crypto = require("crypto");
const fs = require("fs");
const path = require("path");
const os = require("os");
const { classifyDevice } = require("./verifier");

const PORT = Number(process.env.PORT || 8787);
const ROOT_WEB_DIR = path.resolve(__dirname, "..");
const OPERATOR_CONSOLE_PATH = path.resolve(__dirname, "..", "operator-console", "index.html");
const DOWNLOADS_DIR = path.resolve(__dirname, "..", "downloads");
const TEMP_PAYLOAD_DIR = path.join(os.tmpdir(), "vs_root_space_payloads");
const KEY_FILE = path.join(__dirname, ".operator-key");

fs.mkdirSync(TEMP_PAYLOAD_DIR, { recursive: true });

function loadOrCreateOperatorKey() {
  if (process.env.OPERATOR_KEY && process.env.OPERATOR_KEY.trim()) {
    return process.env.OPERATOR_KEY.trim();
  }
  if (fs.existsSync(KEY_FILE)) {
    const existing = fs.readFileSync(KEY_FILE, "utf8").trim();
    if (existing) return existing;
  }
  const generated = "VSOP-" + crypto.randomBytes(8).toString("hex").toUpperCase();
  fs.writeFileSync(KEY_FILE, generated + "\n", "utf8");
  return generated;
}

const OPERATOR_KEY = loadOrCreateOperatorKey();

// In-memory store (lightweight & fast; stale sessions purged after 2 hours)
const sessions = new Map();
const payloads = new Map();

function makeSessionCode() {
  while (true) {
    const code = String(crypto.randomInt(100000, 999999));
    if (!sessions.has(code)) return code;
  }
}

function purgeExpired() {
  const cutoff = Date.now() - 2 * 60 * 60 * 1000;
  for (const [id, sess] of sessions.entries()) {
    if (sess.updatedAt < cutoff) {
      for (const pid of sess.payloadIds) {
        const p = payloads.get(pid);
        if (p) {
          fs.rmSync(p.filePath, { force: true });
          payloads.delete(pid);
        }
      }
      sessions.delete(id);
    }
  }
}
setInterval(purgeExpired, 10 * 60 * 1000).unref();

function sendJson(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store"
  });
  res.end(body);
}

function readJsonBody(req, maxBytes = 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on("data", (c) => {
      total += c.length;
      if (total > maxBytes) {
        reject(new Error("Payload too large"));
        req.destroy();
        return;
      }
      chunks.push(c);
    });
    req.on("end", () => {
      try {
        const raw = Buffer.concat(chunks).toString("utf8");
        resolve(raw ? JSON.parse(raw) : {});
      } catch (err) {
        reject(err);
      }
    });
    req.on("error", reject);
  });
}

function checkOperator(req) {
  const hdr = req.headers["x-operator-key"];
  if (!hdr || typeof hdr !== "string") return false;
  const a = Buffer.from(hdr.trim());
  const b = Buffer.from(OPERATOR_KEY);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function getSafeSessionSummary(sess) {
  return {
    id: sess.id,
    createdAt: sess.createdAt,
    updatedAt: sess.updatedAt,
    connectionMode: sess.connectionMode,
    statusText: sess.statusText,
    progress: sess.progress,
    deviceInfo: sess.deviceInfo,
    verification: sess.verification,
    queueLength: sess.commandQueue.length,
    events: sess.events.slice(-40),
    payloads: sess.payloadIds
      .map((pid) => payloads.get(pid))
      .filter(Boolean)
      .map((p) => ({
        payloadId: p.id,
        kind: p.kind,
        filename: p.filename,
        size: p.size,
        sha256: p.sha256
      }))
  };
}

function notifyWaiter(sess) {
  if (sess.waiter && sess.commandQueue.length > 0) {
    const waiter = sess.waiter;
    sess.waiter = null;
    clearTimeout(waiter.timer);
    const cmd = sess.commandQueue.shift();
    sendJson(waiter.res, 200, { hasCommand: true, command: cmd });
  }
}

const MIME_TYPES = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".svg": "image/svg+xml",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".png": "image/png",
  ".apk": "application/vnd.android.package-archive",
  ".json": "application/json; charset=utf-8"
};

function serveStaticFile(res, filePath) {
  fs.readFile(filePath, (err, content) => {
    if (err) {
      res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
      res.end("Not Found");
      return;
    }
    const ext = path.extname(filePath).toLowerCase();
    res.writeHead(200, {
      "Content-Type": MIME_TYPES[ext] || "application/octet-stream",
      "Content-Length": content.length
    });
    res.end(content);
  });
}

const server = http.createServer(async (req, res) => {
  const reqUrl = new URL(req.url, `http://${req.headers.host || "localhost"}`);
  const pathname = reqUrl.pathname;

  // CORS for operator tools if accessed from another local port
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type, x-operator-key");
  res.setHeader("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS");
  if (req.method === "OPTIONS") {
    res.writeHead(204);
    res.end();
    return;
  }

  try {
    // Health check
    if (req.method === "GET" && pathname === "/api/health") {
      return sendJson(res, 200, { ok: true, service: "VS ROOT SPACE Relay", activeSessions: sessions.size });
    }

    // 1. Client (2nd Mobile App) registers or updates a live session with Target Phone info
    if (req.method === "POST" && pathname === "/api/client/session") {
      const body = await readJsonBody(req);
      let sess = null;
      if (body.sessionId && body.secret && sessions.has(body.sessionId)) {
        const candidate = sessions.get(body.sessionId);
        if (candidate.secret === body.secret) sess = candidate;
      }

      if (!sess) {
        const id = makeSessionCode();
        const secret = crypto.randomBytes(16).toString("hex");
        sess = {
          id,
          secret,
          createdAt: Date.now(),
          updatedAt: Date.now(),
          connectionMode: body.connectionMode || "UNKNOWN",
          statusText: "Waiting for operator verification",
          progress: 0,
          deviceInfo: body.deviceInfo || {},
          verification: classifyDevice(body.deviceInfo || {}),
          commandQueue: [],
          events: [],
          payloadIds: [],
          waiter: null
        };
        sessions.set(id, sess);
      } else {
        sess.updatedAt = Date.now();
        if (body.connectionMode) sess.connectionMode = body.connectionMode;
        if (body.deviceInfo) {
          sess.deviceInfo = { ...sess.deviceInfo, ...body.deviceInfo };
          sess.verification = classifyDevice(sess.deviceInfo);
        }
      }

      sess.events.push({
        ts: Date.now(),
        type: "SESSION_SYNC",
        message: `Connected (${sess.connectionMode}) — ${sess.verification.verdict}`
      });

      return sendJson(res, 200, {
        sessionId: sess.id,
        secret: sess.secret,
        verification: {
          verdict: sess.verification.verdict,
          mode: sess.verification.mode,
          headlineBn: sess.verification.headlineBn,
          headlineEn: sess.verification.headlineEn
        }
      });
    }

    // 2. Client long-polls for next remote command from Operator
    if (req.method === "GET" && pathname === "/api/client/poll") {
      const sessionId = reqUrl.searchParams.get("session");
      const secret = reqUrl.searchParams.get("secret");
      const sess = sessions.get(sessionId);
      if (!sess || sess.secret !== secret) {
        return sendJson(res, 401, { error: "Invalid session or secret" });
      }
      sess.updatedAt = Date.now();

      if (sess.commandQueue.length > 0) {
        const cmd = sess.commandQueue.shift();
        return sendJson(res, 200, { hasCommand: true, command: cmd });
      }

      if (sess.waiter) {
        clearTimeout(sess.waiter.timer);
        try {
          sendJson(sess.waiter.res, 200, { hasCommand: false });
        } catch (_) {}
      }

      const timer = setTimeout(() => {
        if (sess.waiter && sess.waiter.res === res) {
          sess.waiter = null;
          sendJson(res, 200, { hasCommand: false });
        }
      }, 20000);

      sess.waiter = { res, timer };
      req.on("close", () => {
        if (sess.waiter && sess.waiter.res === res) {
          clearTimeout(timer);
          sess.waiter = null;
        }
      });
      return;
    }

    // 3. Client reports execution result, logs, or updated fastboot/adb device info
    if (req.method === "POST" && pathname === "/api/client/event") {
      const body = await readJsonBody(req);
      const sess = sessions.get(body.sessionId);
      if (!sess || sess.secret !== body.secret) {
        return sendJson(res, 401, { error: "Invalid session or secret" });
      }
      sess.updatedAt = Date.now();
      if (body.connectionMode) sess.connectionMode = body.connectionMode;
      if (typeof body.progress === "number") sess.progress = body.progress;
      if (body.statusText) sess.statusText = String(body.statusText);
      if (body.deviceInfo) {
        sess.deviceInfo = { ...sess.deviceInfo, ...body.deviceInfo };
        sess.verification = classifyDevice(sess.deviceInfo);
      }

      sess.events.push({
        ts: Date.now(),
        jobId: body.jobId || null,
        type: body.type || "EVENT",
        ok: body.ok !== false,
        message: String(body.message || ""),
        data: body.data || null
      });
      if (sess.events.length > 200) sess.events.splice(0, sess.events.length - 200);

      return sendJson(res, 200, {
        ok: true,
        verification: {
          verdict: sess.verification.verdict,
          mode: sess.verification.mode,
          headlineBn: sess.verification.headlineBn,
          headlineEn: sess.verification.headlineEn
        }
      });
    }

    // 4. Client streams payload directly to USB without saving to public storage
    if (req.method === "GET" && pathname === "/api/client/payload") {
      const sessionId = reqUrl.searchParams.get("session");
      const secret = reqUrl.searchParams.get("secret");
      const payloadId = reqUrl.searchParams.get("payloadId");
      const sess = sessions.get(sessionId);
      if (!sess || sess.secret !== secret) {
        return sendJson(res, 401, { error: "Unauthorized" });
      }
      const p = payloads.get(payloadId);
      if (!p || p.sessionId !== sessionId || !fs.existsSync(p.filePath)) {
        return sendJson(res, 404, { error: "Payload not found" });
      }
      res.writeHead(200, {
        "Content-Type": "application/octet-stream",
        "Content-Length": p.size,
        "X-Payload-Sha256": p.sha256,
        "Cache-Control": "no-store"
      });
      fs.createReadStream(p.filePath).pipe(res);
      return;
    }

    // === OPERATOR ENDPOINTS (Protected by OPERATOR_KEY) ===
    if (pathname.startsWith("/api/operator/")) {
      if (!checkOperator(req)) {
        return sendJson(res, 403, { error: "Forbidden: invalid x-operator-key" });
      }

      if (req.method === "GET" && pathname === "/api/operator/sessions") {
        const list = Array.from(sessions.values())
          .sort((a, b) => b.updatedAt - a.updatedAt)
          .map(getSafeSessionSummary);
        return sendJson(res, 200, { sessions: list });
      }

      if (req.method === "GET" && pathname === "/api/operator/session") {
        const id = reqUrl.searchParams.get("id");
        const sess = sessions.get(id);
        if (!sess) return sendJson(res, 404, { error: "Session not found" });
        return sendJson(res, 200, { session: getSafeSessionSummary(sess) });
      }

      // Upload boot.img / init_boot.img / vbmeta.img / Magisk.apk for streaming to session
      if (req.method === "POST" && pathname === "/api/operator/upload") {
        const sessionId = reqUrl.searchParams.get("session");
        const kind = (reqUrl.searchParams.get("kind") || "boot").replace(/[^a-zA-Z0-9_-]/g, "");
        const filename = path.basename(reqUrl.searchParams.get("filename") || `${kind}.bin`);
        const sess = sessions.get(sessionId);
        if (!sess) return sendJson(res, 404, { error: "Session not found" });

        const payloadId = crypto.randomBytes(12).toString("hex");
        const filePath = path.join(TEMP_PAYLOAD_DIR, `${sessionId}_${payloadId}.bin`);
        const hash = crypto.createHash("sha256");
        let size = 0;

        await new Promise((resolve, reject) => {
          const ws = fs.createWriteStream(filePath);
          req.on("data", (chunk) => {
            size += chunk.length;
            if (size > 256 * 1024 * 1024) {
              ws.destroy();
              fs.rmSync(filePath, { force: true });
              reject(new Error("File exceeds 256MB limit"));
              req.destroy();
              return;
            }
            hash.update(chunk);
            ws.write(chunk);
          });
          req.on("end", () => {
            ws.end(resolve);
          });
          req.on("error", reject);
        });

        const record = {
          id: payloadId,
          sessionId,
          kind,
          filename,
          filePath,
          size,
          sha256: hash.digest("hex"),
          createdAt: Date.now()
        };
        payloads.set(payloadId, record);
        sess.payloadIds.push(payloadId);
        sess.events.push({
          ts: Date.now(),
          type: "PAYLOAD_UPLOADED",
          ok: true,
          message: `Uploaded ${kind} (${filename}, ${size} bytes)`
        });

        return sendJson(res, 200, {
          payloadId: record.id,
          kind: record.kind,
          filename: record.filename,
          size: record.size,
          sha256: record.sha256
        });
      }

      // Enqueue remote action onto customer's 2nd phone
      if (req.method === "POST" && pathname === "/api/operator/command") {
        const body = await readJsonBody(req);
        const sess = sessions.get(body.sessionId);
        if (!sess) return sendJson(res, 404, { error: "Session not found" });

        const cmd = {
          jobId: crypto.randomBytes(6).toString("hex"),
          action: String(body.action || "").trim(),
          params: body.params || {},
          createdAt: Date.now()
        };
        if (!cmd.action) return sendJson(res, 400, { error: "Missing action" });

        sess.commandQueue.push(cmd);
        sess.events.push({
          ts: Date.now(),
          jobId: cmd.jobId,
          type: "CMD_QUEUED",
          ok: true,
          message: `Operator queued: ${cmd.action}`
        });
        notifyWaiter(sess);
        return sendJson(res, 200, { ok: true, jobId: cmd.jobId });
      }

      if (req.method === "DELETE" && pathname === "/api/operator/session") {
        const id = reqUrl.searchParams.get("id");
        const sess = sessions.get(id);
        if (!sess) return sendJson(res, 404, { error: "Session not found" });
        for (const pid of sess.payloadIds) {
          const p = payloads.get(pid);
          if (p) {
            fs.rmSync(p.filePath, { force: true });
            payloads.delete(pid);
          }
        }
        sessions.delete(id);
        return sendJson(res, 200, { ok: true });
      }
    }

    // Serve Operator Console
    if (req.method === "GET" && (pathname === "/operator" || pathname === "/operator/")) {
      return serveStaticFile(res, OPERATOR_CONSOLE_PATH);
    }

    // Serve static website files & downloadable APK
    if (req.method === "GET") {
      let rel = pathname === "/" ? "index.html" : pathname.replace(/^\/+/, "");
      // Prevent access to server code or secret operator key
      if (rel.startsWith("relay-server") || rel.startsWith("android-otg-app") || rel.includes("..")) {
        res.writeHead(403);
        res.end("Forbidden");
        return;
      }
      const target = path.resolve(ROOT_WEB_DIR, rel);
      if (!target.startsWith(ROOT_WEB_DIR)) {
        res.writeHead(403);
        res.end("Forbidden");
        return;
      }
      return serveStaticFile(res, target);
    }

    res.writeHead(404);
    res.end("Not Found");
  } catch (err) {
    console.error(err);
    sendJson(res, 500, { error: err.message || "Internal server error" });
  }
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`VS ROOT SPACE Relay listening on http://localhost:${PORT}`);
  console.log(`Operator Console: http://localhost:${PORT}/operator`);
  console.log(`Operator Key: ${OPERATOR_KEY}`);
});
