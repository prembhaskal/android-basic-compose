package com.prem.rewriter.data

import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteCandidate
import com.prem.rewriter.model.RewriteStyle
import kotlinx.coroutines.flow.Flow

class CompositeRewriteEngine(
    private val primaryMlKit: RewriteEngine,
    private val fallbackLiteRt: LiteRtRewriteEngine,
) : RewriteEngine {

    enum class ActiveBackend {
        ML_KIT,
        LITE_RT,
    }

    @Volatile
    var activeBackend: ActiveBackend = ActiveBackend.ML_KIT
        private set

    val activeEngineDescription: String
        get() = when (activeBackend) {
            ActiveBackend.ML_KIT -> "Gemini Nano (AICore)"
            ActiveBackend.LITE_RT -> {
                val modelName = fallbackLiteRt.loadedModelName
                val backend = fallbackLiteRt.currentBackendLabel
                when {
                    modelName != null && backend != null -> "LiteRT-LM ($modelName · $backend)"
                    modelName != null -> "LiteRT-LM ($modelName)"
                    else -> "LiteRT-LM (local)"
                }
            }
        }

    override suspend fun checkFeatureStatus(style: RewriteStyle): FeatureAvailability {
        val mlKitStatus = primaryMlKit.checkFeatureStatus(style)
        return when (mlKitStatus) {
            FeatureAvailability.Available,
            FeatureAvailability.Downloadable,
            is FeatureAvailability.Downloading,
            -> {
                activeBackend = ActiveBackend.ML_KIT
                mlKitStatus
            }
            FeatureAvailability.Checking,
            is FeatureAvailability.Unavailable,
            is FeatureAvailability.NeedsLocalModel,
            -> {
                activeBackend = ActiveBackend.LITE_RT
                fallbackLiteRt.checkFeatureStatus(style)
            }
        }
    }

    override fun downloadFeature(style: RewriteStyle): Flow<FeatureAvailability> {
        return when (activeBackend) {
            ActiveBackend.ML_KIT -> primaryMlKit.downloadFeature(style)
            ActiveBackend.LITE_RT -> fallbackLiteRt.downloadFeature(style)
        }
    }

    override suspend fun rewrite(
        text: String,
        style: RewriteStyle,
        onStreamChunk: (String) -> Unit,
        onRetryStatus: (String) -> Unit,
    ): List<RewriteCandidate> {
        return when (activeBackend) {
            ActiveBackend.ML_KIT -> primaryMlKit.rewrite(text, style, onStreamChunk, onRetryStatus)
            ActiveBackend.LITE_RT -> fallbackLiteRt.rewrite(text, style, onStreamChunk, onRetryStatus)
        }
    }

    override fun close() {
        primaryMlKit.close()
        fallbackLiteRt.close()
    }
}
