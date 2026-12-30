package com.prem.rewriter.data

import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteCandidate
import com.prem.rewriter.model.RewriteStyle
import kotlinx.coroutines.flow.Flow

interface RewriteEngine : AutoCloseable {
    suspend fun checkFeatureStatus(style: RewriteStyle): FeatureAvailability

    fun downloadFeature(style: RewriteStyle): Flow<FeatureAvailability>

    suspend fun rewrite(
        text: String,
        style: RewriteStyle,
        onStreamChunk: (String) -> Unit = {},
        onRetryStatus: (String) -> Unit = {},
    ): List<RewriteCandidate>

    override fun close()
}

class RewriteEngineException(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause)
