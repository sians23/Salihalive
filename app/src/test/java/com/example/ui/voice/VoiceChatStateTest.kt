package com.example.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceChatStateTest {

    @Test
    fun `sentence extraction preserves unfinished streaming tail`() {
        val response = "İlk cümle. İkinci cümle."
        val (firstSentences, cursor) = extractReadySpeechSentences(
            rawText = response,
            alreadyConsumed = 0,
            flushRemainder = false,
            codePlaceholder = "Kod bloğu."
        )
        val (remainingSentences, finalCursor) = extractReadySpeechSentences(
            rawText = response,
            alreadyConsumed = cursor,
            flushRemainder = true,
            codePlaceholder = "Kod bloğu."
        )

        assertEquals(listOf("İlk cümle."), firstSentences)
        assertEquals(listOf("İkinci cümle."), remainingSentences)
        assertEquals(response.length, finalCursor)
    }

    @Test
    fun `speech text replaces code and removes markdown links`() {
        val speech = stripMarkdownForSpeech(
            markdown = "**Yanıt.**\n\n```kotlin\nprintln(1)\n```\n[Kaynak](https://example.org)",
            codePlaceholder = "Kod bloğu."
        )

        assertEquals("Yanıt. Kod bloğu. Kaynak", speech)
    }
}
