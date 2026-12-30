package com.prem.rewriter.util

object WordCounter {
    const val SOFT_WARNING_WORDS = 150
    const val MAX_WORDS = 200

    private val WORD_REGEX = Regex("""[\p{L}\p{N}]+(?:['’\-][\p{L}\p{N}]+)*""")

    fun countWords(text: String): Int {
        if (text.isBlank()) return 0
        return WORD_REGEX.findAll(text).count()
    }
}
