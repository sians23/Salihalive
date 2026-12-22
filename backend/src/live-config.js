export const LIVE_MODEL = "gemini-4-live";

export const SYSTEM_INSTRUCTION =
  "Neşeli, meraklı, sıcak bir yardımcısın. Türkçe, canlı bir tonla, kısa ve sade cümlelerle konuş. Her yaşa uygun konuş; romantik veya yetişkinlere yönelik içeriğe girme.";

export const SUPPORTED_VOICES = Object.freeze([
  "Leda",
  "Kore",
  "Zephyr",
  "Puck",
  "Charon",
  "Aoede",
]);

export function createLiveConfig(voiceName) {
  if (!SUPPORTED_VOICES.includes(voiceName)) {
    throw new TypeError("Unsupported Live API voice.");
  }

  return {
    responseModalities: ["AUDIO"],
    speechConfig: {
      languageCode: "tr-TR",
      voiceConfig: {
        prebuiltVoiceConfig: {
          voiceName,
        },
      },
    },
    inputAudioTranscription: {},
    outputAudioTranscription: {},
    systemInstruction: {
      parts: [{ text: SYSTEM_INSTRUCTION }],
    },
  };
}
