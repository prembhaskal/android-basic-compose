package com.prem.rewriter.model

import com.prem.rewriter.util.WordCounter

enum class RewriteStyle(val label: String) {
    CLEAR_AND_SIMPLE("Clear & Simple"),
    FRIENDLY("Friendly"),
    PROFESSIONAL("Professional"),
    SHORTER("Shorter"),
}

sealed interface FeatureAvailability {
    data object Checking : FeatureAvailability
    data object Available : FeatureAvailability
    data object Downloadable : FeatureAvailability
    data class Downloading(
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long? = null,
    ) : FeatureAvailability {
        val progressFraction: Float?
            get() = totalBytes?.takeIf { it > 0L }?.let { total ->
                (bytesDownloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
    }

    data class NeedsLocalModel(
        val message: String,
        val adbPushDir: String,
    ) : FeatureAvailability

    data class Unavailable(val message: String) : FeatureAvailability
}

data class RewriteCandidate(
    val text: String,
)

data class RewriteUiState(
    val draft: String = "",
    val wordCount: Int = 0,
    val selectedStyle: RewriteStyle = RewriteStyle.CLEAR_AND_SIMPLE,
    val featureAvailability: FeatureAvailability = FeatureAvailability.Checking,
    val activeEngineLabel: String = "On-device AI",
    val isRewriting: Boolean = false,
    val streamingText: String = "",
    val candidates: List<RewriteCandidate> = emptyList(),
    val errorMessage: String? = null,
    val retryStatusMessage: String? = null,
) {
    val isSoftWarning: Boolean
        get() = wordCount in WordCounter.SOFT_WARNING_WORDS..WordCounter.MAX_WORDS

    val isOverLimit: Boolean
        get() = wordCount > WordCounter.MAX_WORDS

    val canRewrite: Boolean
        get() = wordCount in 1..WordCounter.MAX_WORDS &&
            !isRewriting &&
            featureAvailability is FeatureAvailability.Available
}
