import { createServer } from "node:http";
import { SUPPORTED_VOICES } from "./live-config.js";

const MAX_BODY_BYTES = 4_096;
const RATE_LIMIT_WINDOW_MS = 60_000;

function writeJson(response, statusCode, payload) {
  response.writeHead(statusCode, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "x-content-type-options": "nosniff",
  });
  response.end(JSON.stringify(payload));
}

function getClientAddress(request) {
  const forwardedFor = request.headers["x-forwarded-for"];
  if (typeof forwardedFor === "string") {
    const forwardedAddress = forwardedFor.split(",")[0]?.trim();
    if (forwardedAddress) return forwardedAddress;
  }
  return request.socket.remoteAddress ?? "unknown";
}

async function readJsonBody(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) {
      const error = new Error("Request body is too large.");
      error.statusCode = 413;
      throw error;
    }
    chunks.push(chunk);
  }

  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    const error = new Error("Request body must be valid JSON.");
    error.statusCode = 400;
    throw error;
  }
}

export function createApiServer({
  issueToken,
  logger = console,
  now = Date.now,
  maxRequests = 10,
} = {}) {
  if (typeof issueToken !== "function") {
    throw new TypeError("issueToken must be a function.");
  }

  const rateLimits = new Map();
  let lastRateLimitCleanup = 0;

  return createServer(async (request, response) => {
    const path = new URL(request.url ?? "/", "http://localhost").pathname;
    if (request.method === "GET" && path === "/health") {
      writeJson(response, 200, { status: "ok" });
      return;
    }
    if (path !== "/api/live-token") {
      writeJson(response, 404, { error: "Not found." });
      return;
    }
    if (request.method !== "POST") {
      response.setHeader("allow", "POST");
      writeJson(response, 405, { error: "Method not allowed." });
      return;
    }

    const timestamp = now();
    if (timestamp - lastRateLimitCleanup >= RATE_LIMIT_WINDOW_MS) {
      for (const [address, entry] of rateLimits) {
        if (timestamp - entry.startedAt >= RATE_LIMIT_WINDOW_MS) {
          rateLimits.delete(address);
        }
      }
      lastRateLimitCleanup = timestamp;
    }
    const client = getClientAddress(request);
    let bucket = rateLimits.get(client);
    if (!bucket || timestamp - bucket.startedAt >= RATE_LIMIT_WINDOW_MS) {
      bucket = { startedAt: timestamp, count: 0 };
      rateLimits.set(client, bucket);
    }
    bucket.count += 1;
    if (bucket.count > maxRequests) {
      writeJson(response, 429, { error: "Çok sık istek gönderildi. Biraz sonra tekrar deneyin." });
      return;
    }

    try {
      const body = await readJsonBody(request);
      if (typeof body.voiceName !== "string" || !SUPPORTED_VOICES.includes(body.voiceName)) {
        writeJson(response, 400, {
          error: "Seçilen ses desteklenmiyor. Ayarlardan kullanılabilir bir ses seçin.",
        });
        return;
      }

      const token = await issueToken(body.voiceName);
      if (typeof token !== "string" || token.length === 0) {
        throw new Error("Token provider returned an empty token.");
      }
      writeJson(response, 200, { token, voiceName: body.voiceName });
    } catch (error) {
      if (error?.statusCode === 400 || error?.statusCode === 413) {
        writeJson(response, error.statusCode, { error: error.message });
        return;
      }
      logger.error("Gemini Live token request failed:", error);
      writeJson(response, 502, {
        error: "Gemini Live bağlantı anahtarı oluşturulamadı. Sunucu yapılandırmasını kontrol edin.",
      });
    }
  });
}
