package `in`.visheshraghuvanshi.voffice.core

/**
 * Writing system used for text recognition (play flavour; the foss flavour has no OCR).
 * Stored by [name] in preferences and shown in Settings in this order, so do not reorder or rename entries.
 */
enum class OcrScript { LATIN, DEVANAGARI, CHINESE, JAPANESE, KOREAN;
    companion object {
        /** The script a device language is written in, used until the user picks one (Hindi, Marathi, Nepali… read Devanagari). */
        fun forLanguage(lang: String): OcrScript = when (lang.lowercase().substringBefore('-').substringBefore('_')) {
            "hi", "mr", "ne", "sa", "kok", "mai", "bho", "doi", "brx" -> DEVANAGARI
            "zh" -> CHINESE
            "ja" -> JAPANESE
            "ko" -> KOREAN
            else -> LATIN
        }
    }
}
