package com.example.ui.voice

/**
 * Animasyonlu sürekli dinlemeli Saliha Live sesli sohbetinin anlık fazları.
 */
enum class VoicePhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED,
    PERMISSION_DENIED,
    UNAVAILABLE,
    AUDIO_ERROR
}

/**
 * Kısa bekleme anlarında doğal insan konuşması hissi veren Türkçe geçiş ifadeleri.
 */
val naturalThinkingFillers: List<String> = listOf(
    "Hmm, bakıyorum…",
    "Hemen söyleyeyim…",
    "Bir saniye…",
    "Tamam, şöyle…"
)

/**
 * Streaming sırasında gelen metinden sesli okunmaya hazır tamamlanmış cümleleri ayırır.
 */
fun extractReadySpeechSentences(
    rawText: String,
    alreadyConsumed: Int,
    flushRemainder: Boolean,
    codePlaceholder: String
): Pair<List<String>, Int> {
    if (alreadyConsumed >= rawText.length) return emptyList<String>() to alreadyConsumed

    val pending = rawText.substring(alreadyConsumed)
    val sentences = mutableListOf<String>()
    var consumedOffset = 0

    val boundaryRegex = Regex("(?<=[.!?…])\\s+|\\n{2,}")
    val matches = boundaryRegex.findAll(pending)

    for (match in matches) {
        val segmentEnd = match.range.last + 1
        val rawSegment = pending.substring(consumedOffset, segmentEnd)
        if (rawSegment.trim().length >= 6 || rawSegment.contains("\n\n")) {
            val cleaned = stripMarkdownForSpeech(rawSegment, codePlaceholder)
            if (cleaned.isNotBlank()) {
                sentences.add(cleaned)
            }
            consumedOffset = segmentEnd
        }
    }

    if (flushRemainder && consumedOffset < pending.length) {
        val tail = pending.substring(consumedOffset)
        val cleanedTail = stripMarkdownForSpeech(tail, codePlaceholder)
        if (cleanedTail.isNotBlank()) {
            sentences.add(cleanedTail)
        }
        consumedOffset = pending.length
    }

    return sentences to (alreadyConsumed + consumedOffset)
}

/**
 * Markdown işaretlerini ve kod bloklarını sesli okumaya uygun doğal günlük metne dönüştürür.
 */
fun stripMarkdownForSpeech(markdown: String, codePlaceholder: String): String {
    var result = markdown
    result = Regex("```[\\s\\S]*?```").replace(result, " $codePlaceholder ")
    if (result.contains("```")) {
        result = result.substringBefore("```") + " $codePlaceholder "
    }
    result = Regex("\\[([^]]+)]\\([^)]+\\)").replace(result, "$1")
    result = Regex("https?://\\S+").replace(result, "bağlantı")
    result = Regex("\\|?\\s*---[\\s\\-|]*").replace(result, " ")
    result = result.replace("|", ", ")
    result = result.replace(Regex("[—–]"), ", ")
    result = result.replace(Regex("(?m)^\\s*[-*•]\\s+"), "")
    result = result.replace(Regex("[#*`>]"), "")
    result = result.replace(Regex(",\\s*,"), ",")
    result = result.replace(Regex("\\s+"), " ").trim()
    return result
}
