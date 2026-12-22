import assert from "node:assert/strict";
import { afterEach, test } from "node:test";
import { createApiServer } from "../src/api-server.js";
import {
  createLiveConfig,
  LIVE_MODEL,
  SUPPORTED_VOICES,
  SYSTEM_INSTRUCTION,
} from "../src/live-config.js";

const servers = new Set();

async function startServer(options) {
  const server = createApiServer(options);
  servers.add(server);
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const address = server.address();
  return `http://127.0.0.1:${address.port}`;
}

afterEach(async () => {
  await Promise.all(
    [...servers].map(
      (server) =>
        new Promise((resolve, reject) => {
          server.close((error) => (error ? reject(error) : resolve()));
        }),
    ),
  );
  servers.clear();
});

test("token endpoint returns a single-session token for an allowed voice", async () => {
  const calls = [];
  const baseUrl = await startServer({
    issueToken: async (voice) => {
      calls.push(voice);
      return "ephemeral-test-token";
    },
  });

  const response = await fetch(`${baseUrl}/api/live-token`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ voiceName: "Leda" }),
  });

  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), {
    token: "ephemeral-test-token",
    voiceName: "Leda",
  });
  assert.deepEqual(calls, ["Leda"]);
  assert.equal(response.headers.get("cache-control"), "no-store");
});

test("token endpoint rejects unsupported voices without requesting a token", async () => {
  let called = false;
  const baseUrl = await startServer({
    issueToken: async () => {
      called = true;
      return "unused";
    },
  });

  const response = await fetch(`${baseUrl}/api/live-token`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ voiceName: "unknown" }),
  });

  assert.equal(response.status, 400);
  assert.equal(called, false);
});

test("token endpoint rate-limits each client until the request window resets", async () => {
  let timestamp = 100;
  const baseUrl = await startServer({
    issueToken: async () => "ephemeral-test-token",
    now: () => timestamp,
    maxRequests: 1,
  });
  const requestToken = () =>
    fetch(`${baseUrl}/api/live-token`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-forwarded-for": "198.51.100.12",
      },
      body: JSON.stringify({ voiceName: "Leda" }),
    });

  assert.equal((await requestToken()).status, 200);
  assert.equal((await requestToken()).status, 429);
  timestamp += 60_001;
  assert.equal((await requestToken()).status, 200);
});

test("Live token config locks model, audio output, selected voice, and Turkish instruction", () => {
  const config = createLiveConfig("Leda");

  assert.equal(LIVE_MODEL, "gemini-4-live");
  assert.deepEqual(config.responseModalities, ["AUDIO"]);
  assert.equal(config.speechConfig.languageCode, "tr-TR");
  assert.equal(
    config.speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName,
    "Leda",
  );
  assert.equal(config.systemInstruction.parts[0].text, SYSTEM_INSTRUCTION);
  assert.ok(SUPPORTED_VOICES.includes("Leda"));
});
