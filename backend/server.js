import { GoogleGenAI } from "@google/genai";
import { createApiServer } from "./src/api-server.js";
import { createLiveConfig, LIVE_MODEL } from "./src/live-config.js";

const apiKey = process.env.GEMINI_API_KEY?.trim();
if (!apiKey) {
  throw new Error("GEMINI_API_KEY environment variable is required.");
}

const client = new GoogleGenAI({
  apiKey,
  httpOptions: { apiVersion: "v1beta" },
});

const server = createApiServer({
  issueToken: async (voiceName) => {
    const token = await client.authTokens.create({
      config: {
        uses: 1,
        liveConnectConstraints: {
          model: LIVE_MODEL,
          config: createLiveConfig(voiceName),
        },
      },
    });
    return token.name;
  },
});

const port = Number.parseInt(process.env.PORT ?? "8787", 10);
if (!Number.isInteger(port) || port < 1 || port > 65_535) {
  throw new Error("PORT must be a valid TCP port.");
}

server.listen(port, "0.0.0.0", () => {
  console.log(`Saliha Live token service listening on port ${port}.`);
});
