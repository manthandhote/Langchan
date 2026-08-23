package com.rt.livetranslate.core

/**
 * Curated BCP-47 target languages for the live-translate picker.
 *
 * This list was assembled from public references to the live-translate
 * preview model's language coverage, not scraped from the live doc page
 * (network access to ai.google.dev was blocked while this app was built —
 * see the top-level README). Cross-check against
 * https://ai.google.dev/gemini-api/docs/live-api/live-translate before
 * shipping, and drop any code the API rejects at setup time.
 */
data class Language(val code: String, val displayName: String)

object Languages {
    val SUPPORTED: List<Language> = listOf(
        Language("en", "English"),
        Language("es", "Spanish"),
        Language("fr", "French"),
        Language("de", "German"),
        Language("it", "Italian"),
        Language("pt", "Portuguese"),
        Language("pt-BR", "Portuguese (Brazil)"),
        Language("nl", "Dutch"),
        Language("ru", "Russian"),
        Language("pl", "Polish"),
        Language("uk", "Ukrainian"),
        Language("cs", "Czech"),
        Language("sv", "Swedish"),
        Language("no", "Norwegian"),
        Language("da", "Danish"),
        Language("fi", "Finnish"),
        Language("el", "Greek"),
        Language("ro", "Romanian"),
        Language("hu", "Hungarian"),
        Language("bg", "Bulgarian"),
        Language("sk", "Slovak"),
        Language("hr", "Croatian"),
        Language("sr", "Serbian"),
        Language("tr", "Turkish"),
        Language("he", "Hebrew"),
        Language("ar", "Arabic"),
        Language("fa", "Persian"),
        Language("hi", "Hindi"),
        Language("mr", "Marathi"),
        Language("ta", "Tamil"),
        Language("te", "Telugu"),
        Language("bn", "Bengali"),
        Language("gu", "Gujarati"),
        Language("pa", "Punjabi"),
        Language("kn", "Kannada"),
        Language("ml", "Malayalam"),
        Language("ur", "Urdu"),
        Language("ne", "Nepali"),
        Language("si", "Sinhala"),
        Language("th", "Thai"),
        Language("vi", "Vietnamese"),
        Language("id", "Indonesian"),
        Language("ms", "Malay"),
        Language("tl", "Filipino"),
        Language("zh", "Chinese (Mandarin)"),
        Language("zh-TW", "Chinese (Traditional)"),
        Language("ja", "Japanese"),
        Language("ko", "Korean"),
        Language("sw", "Swahili"),
        Language("am", "Amharic"),
        Language("af", "Afrikaans"),
        Language("zu", "Zulu"),
    ).sortedBy { it.displayName }

    fun search(query: String): List<Language> {
        if (query.isBlank()) return SUPPORTED
        val q = query.trim().lowercase()
        return SUPPORTED.filter {
            it.displayName.lowercase().contains(q) || it.code.lowercase().contains(q)
        }
    }

    fun byCode(code: String): Language =
        SUPPORTED.find { it.code == code } ?: SUPPORTED.first { it.code == "en" }
}
