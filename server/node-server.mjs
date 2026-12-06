#!/usr/bin/env node
/**
 * Zero-dependency standalone Node.js 22+ server for TQD-TV & TQD KidGuard.
 * Reuses `cloudflare-worker/worker.js` verbatim backed by built-in `node:sqlite`,
 * allowing full self-hosting on any VPS, Mini PC, NAS, Raspberry Pi, Docker, or PaaS
 * without requiring a Cloudflare account.
 */
import http from "node:http";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.dirname(__dirname);

const LOCAL_APK_ROUTES = {
  "/phone.apk": "tqd-kids-phone.apk",
  "/tqd-kids-phone.apk": "tqd-kids-phone.apk",
  "/download/phone-kids.apk": "tqd-kids-phone.apk",
  "/tablet.apk": "tqd-tablet-guard.apk",
  "/apk": "tqd-tablet-guard.apk",
  "/tqd-tablet-guard.apk": "tqd-tablet-guard.apk",
  "/download/guard.apk": "tqd-tablet-guard.apk",
  "/tv.apk": "tqd-tv-launcher-android6.apk",
  "/tqd-tv-launcher.apk": "tqd-tv-launcher-android6.apk",
  "/download/tv-launcher.apk": "tqd-tv-launcher-android6.apk"
};

function normalizeBindParam(v) {
  if (v === undefined) return null;
  if (typeof v === "boolean") return v ? 1 : 0;
  return v;
}

export function createSqliteD1Adapter(dbPath) {
  if (dbPath !== ":memory:") {
    fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  }
  const sqlite = new DatabaseSync(dbPath);
  sqlite.exec("PRAGMA journal_mode = WAL;");
  sqlite.exec("PRAGMA busy_timeout = 5000;");

  function makeStatement(sql, boundParams = []) {
    return {
      bind(...args) {
        return makeStatement(sql, args.map(normalizeBindParam));
      },
      async first(colName) {
        const stmt = sqlite.prepare(sql);
        const row = stmt.get(...boundParams);
        if (!row) return null;
        if (colName) return row[colName] ?? null;
        return { ...row };
      },
      async all() {
        const stmt = sqlite.prepare(sql);
        const rows = stmt.all(...boundParams).map((r) => ({ ...r }));
        return { results: rows, success: true, meta: {} };
      },
      async run() {
        const stmt = sqlite.prepare(sql);
        const res = stmt.run(...boundParams);
        return {
          success: true,
          meta: {
            changes: Number(res.changes || 0),
            last_row_id: Number(res.lastInsertRowid || 0)
          }
        };
      }
    };
  }

  return {
    sqlite,
    prepare(sql) {
      return makeStatement(sql, []);
    },
    async batch(statements) {
      if (!Array.isArray(statements) || statements.length === 0) return [];
      const results = [];
      sqlite.exec("BEGIN");
      try {
        for (const st of statements) {
          const res = await st.run();
          results.push({ results: [], ...res });
        }
        sqlite.exec("COMMIT");
        return results;
      } catch (err) {
        try { sqlite.exec("ROLLBACK"); } catch (_) {}
        throw err;
      }
    },
    close() {
      sqlite.close();
    }
  };
}

function readRequestBody(req) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => resolve(Buffer.concat(chunks)));
    req.on("error", reject);
  });
}

function derivePublicBaseUrl(req, configuredBaseUrl) {
  if (configuredBaseUrl) return String(configuredBaseUrl).replace(/\/+$/, "");
  const protoHeader = String(req.headers["x-forwarded-proto"] || "http").split(",")[0].trim();
  const proto = /^https?$/i.test(protoHeader) ? protoHeader.toLowerCase() : "http";
  const host = String(req.headers["x-forwarded-host"] || req.headers.host || "localhost:8787").split(",")[0].trim();
  return `${proto}://${host}`;
}

export async function startServer(options = {}) {
  const host = options.host ?? process.env.HOST ?? "0.0.0.0";
  const port = Number(options.port ?? process.env.PORT ?? 8787);
  const dbPath = path.resolve(options.dbPath ?? process.env.DB_PATH ?? path.join(repoRoot, "data", "tqd-parental.db"));
  const apkDir = path.resolve(options.apkDir ?? process.env.APK_DIR ?? path.join(repoRoot, "releases"));
  const serveLocalApks = (options.serveLocalApks ?? (process.env.SERVE_LOCAL_APKS !== "false"));
  const configuredPublicBase = (options.publicBaseUrl ?? process.env.PUBLIC_BASE_URL ?? "").trim();
  const githubRawBase = (options.githubRawBase ?? process.env.GITHUB_RAW_BASE ?? "").trim();

  const { default: worker } = await import(new URL("../cloudflare-worker/worker.js", import.meta.url).href);
  const dbAdapter = createSqliteD1Adapter(dbPath);

  const server = http.createServer(async (req, res) => {
    try {
      const reqUrl = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
      const localApkName = serveLocalApks ? LOCAL_APK_ROUTES[reqUrl.pathname] : null;
      if (localApkName && (req.method === "GET" || req.method === "HEAD")) {
        const filePath = path.join(apkDir, localApkName);
        if (fs.existsSync(filePath)) {
          const stat = fs.statSync(filePath);
          res.writeHead(200, {
            "Content-Type": "application/vnd.android.package-archive",
            "Content-Length": String(stat.size),
            "Content-Disposition": `attachment; filename="${localApkName}"`,
            "Cache-Control": "no-store"
          });
          if (req.method === "HEAD") {
            res.end();
            return;
          }
          fs.createReadStream(filePath).pipe(res);
          return;
        }
      }

      const publicBaseUrl = derivePublicBaseUrl(req, configuredPublicBase);
      const headers = new Headers();
      for (const [k, v] of Object.entries(req.headers)) {
        if (v === undefined) continue;
        if (Array.isArray(v)) {
          for (const item of v) headers.append(k, item);
        } else {
          headers.set(k, v);
        }
      }

      const hasBody = req.method !== "GET" && req.method !== "HEAD";
      const bodyBuf = hasBody ? await readRequestBody(req) : null;
      const webReq = new Request(reqUrl.toString(), {
        method: req.method,
        headers,
        body: hasBody && bodyBuf.length > 0 ? bodyBuf : undefined
      });

      const env = {
        tqd_parental_db: dbAdapter,
        PUBLIC_BASE_URL: publicBaseUrl,
        ...(githubRawBase ? { GITHUB_RAW_BASE: githubRawBase } : {})
      };

      const webRes = await worker.fetch(webReq, env);
      res.statusCode = webRes.status;
      webRes.headers.forEach((value, key) => {
        res.setHeader(key, value);
      });
      const resBuf = Buffer.from(await webRes.arrayBuffer());
      res.end(resBuf);
    } catch (err) {
      res.statusCode = 500;
      res.setHeader("Content-Type", "application/json; charset=utf-8");
      res.end(JSON.stringify({ ok: false, error: err && err.message ? err.message : "internal_error" }));
    }
  });

  await new Promise((resolve) => server.listen(port, host, resolve));
  const addr = server.address();
  const actualPort = typeof addr === "object" && addr ? addr.port : port;

  return {
    server,
    dbAdapter,
    dbPath,
    port: actualPort,
    baseUrl: `http://${host === "0.0.0.0" ? "127.0.0.1" : host}:${actualPort}`,
    async close() {
      await new Promise((resolve) => server.close(resolve));
      dbAdapter.close();
    }
  };
}

const isMain = path.resolve(process.argv[1] || "") === fileURLToPath(import.meta.url);
if (isMain) {
  startServer().then((inst) => {
    console.log(`[TQD KidGuard Node Server] Listening on ${inst.baseUrl} (SQLite DB: ${inst.dbPath})`);
    const shutdown = async () => {
      await inst.close();
      process.exit(0);
    };
    process.on("SIGINT", shutdown);
    process.on("SIGTERM", shutdown);
  }).catch((err) => {
    console.error("Failed to start TQD KidGuard server:", err);
    process.exit(1);
  });
}
