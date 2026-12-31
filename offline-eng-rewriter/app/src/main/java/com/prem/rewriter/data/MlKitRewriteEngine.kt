package com.prem.rewriter.data

import android.content.Context
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.StreamingCallback
import com.google.mlkit.genai.rewriting.Rewriter
import com.google.mlkit.genai.rewriting.RewriterOptions
import com.google.mlkit.genai.rewriting.Rewriting
import com.google.mlkit.genai.rewriting.RewritingRequest
import com.google.mlkit.genai.rewriting.RewritingResult
import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteCandidate
import com.prem.rewriter.model.RewriteStyle
import com.prem.rewriter.util.DebugLogCollector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.guava.await

class MlKitRewriteEngine(
    context: Context,
) : RewriteEngine {

    private val appContext = context.applicationContext
    private val lock = Any()
    private var activeStyle: RewriteStyle? = null
    private var activeRewriter: Rewriter? = null

    override suspend fun checkFeatureStatus(style: RewriteStyle): FeatureAvailability {
        return try {
            val status = getOrCreateRewriter(style).checkFeatureStatus().await()
            when (status) {
                FeatureStatus.AVAILABLE -> FeatureAvailability.Available
                FeatureStatus.DOWNLOADABLE -> FeatureAvailability.Downloadable
                FeatureStatus.DOWNLOADING -> FeatureAvailability.Downloading()
                FeatureStatus.UNAVAILABLE -> FeatureAvailability.Unavailable(UNAVAILABLE_MESSAGE)
                else -> FeatureAvailability.Unavailable(UNAVAILABLE_MESSAGE)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            DebugLogCollector.shared.record("MlKit", "checkFeatureStatus GenAiException code=${e.errorCode}", e)
            FeatureAvailability.Unavailable(mapGenAiException(e))
        } catch (e: Exception) {
            DebugLogCollector.shared.record("MlKit", "checkFeatureStatus error", e)
            FeatureAvailability.Unavailable(
                "Unable to check on-device model status: ${e.localizedMessage ?: "unexpected error"}."
            )
        }
    }

    override fun downloadFeature(style: RewriteStyle): Flow<FeatureAvailability> = callbackFlow {
        val rewriter = try {
            getOrCreateRewriter(style)
        } catch (e: Exception) {
            trySend(
                FeatureAvailability.Unavailable(
                    "Unable to initialize rewriter for download: ${e.localizedMessage ?: "unexpected error"}."
                )
            )
            close()
            return@callbackFlow
        }

        var expectedTotalBytes: Long? = null
        trySend(FeatureAvailability.Downloading())

        val callback = object : DownloadCallback {
            override fun onDownloadStarted(bytesToDownload: Long) {
                expectedTotalBytes = bytesToDownload.takeIf { it > 0L }
                trySend(
                    FeatureAvailability.Downloading(
                        bytesDownloaded = 0L,
                        totalBytes = expectedTotalBytes,
                    )
                )
            }

            override fun onDownloadProgress(totalBytesDownloaded: Long) {
                trySend(
                    FeatureAvailability.Downloading(
                        bytesDownloaded = totalBytesDownloaded.coerceAtLeast(0L),
                        totalBytes = expectedTotalBytes,
                    )
                )
            }

            override fun onDownloadCompleted() {
                trySend(FeatureAvailability.Available)
                close()
            }

            override fun onDownloadFailed(e: GenAiException) {
                close(RewriteEngineException(mapGenAiException(e), e))
            }
        }

        val future = try {
            rewriter.downloadFeature(callback)
        } catch (e: GenAiException) {
            close(RewriteEngineException(mapGenAiException(e), e))
            return@callbackFlow
        } catch (e: Exception) {
            close(
                RewriteEngineException(
                    "Failed to start on-device model download: ${e.localizedMessage ?: "unexpected error"}.",
                    e,
                )
            )
            return@callbackFlow
        }

        awaitClose {
            if (!future.isDone) {
                future.cancel(true)
            }
        }
    }

    override suspend fun rewrite(
        text: String,
        style: RewriteStyle,
        onStreamChunk: (String) -> Unit,
        onRetryStatus: (String) -> Unit,
    ): List<RewriteCandidate> {
        val rewriter = getOrCreateRewriter(style)
        val request = RewritingRequest.builder(text).build()

        var attempt = 0
        var backoffMs = INITIAL_BACKOFF_MS

        while (true) {
            try {
                val result = runInferenceWithFallback(rewriter, request, onStreamChunk)
                val candidates = result.results
                    .mapNotNull { suggestion ->
                        suggestion.text.trim().takeIf { it.isNotEmpty() }
                    }
                    .distinct()
                    .map { RewriteCandidate(text = it) }

                if (candidates.isEmpty()) {
                    throw RewriteEngineException(
                        "The on-device model returned an empty rewrite. Try rephrasing your draft slightly."
                    )
                }
                return candidates
            } catch (e: CancellationException) {
                throw e
            } catch (e: GenAiException) {
                if (e.errorCode == GenAiException.ErrorCode.BUSY && attempt < MAX_BUSY_RETRIES) {
                    attempt++
                    onRetryStatus(
                        "On-device model is busy. Retrying ($attempt/$MAX_BUSY_RETRIES)..."
                    )
                    delay(backoffMs)
                    backoffMs *= 2
                    continue
                }
                throw RewriteEngineException(mapGenAiException(e), e)
            } catch (e: RewriteEngineException) {
                throw e
            } catch (e: Exception) {
                throw RewriteEngineException(
                    "Rewrite failed: ${e.localizedMessage ?: "unexpected error"}.",
                    e,
                )
            }
        }
    }

    private suspend fun runInferenceWithFallback(
        rewriter: Rewriter,
        request: RewritingRequest,
        onStreamChunk: (String) -> Unit,
    ): RewritingResult {
        val accumulated = StringBuilder()
        return try {
            val callback = StreamingCallback { newText ->
                if (newText.isNotEmpty()) {
                    accumulated.append(newText)
                    onStreamChunk(accumulated.toString())
                }
            }
            rewriter.runInference(request, callback).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            if (shouldFallbackToNonStreaming(e)) {
                rewriter.runInference(request).await()
            } else {
                throw e
            }
        } catch (_: UnsupportedOperationException) {
            rewriter.runInference(request).await()
        }
    }

    private fun shouldFallbackToNonStreaming(e: GenAiException): Boolean {
        return when (e.errorCode) {
            GenAiException.ErrorCode.BUSY,
            GenAiException.ErrorCode.CANCELLED,
            GenAiException.ErrorCode.NOT_AVAILABLE,
            GenAiException.ErrorCode.REQUEST_TOO_LARGE,
            GenAiException.ErrorCode.REQUEST_TOO_SMALL,
            GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE,
            GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE,
            GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
            -> false
            else -> true
        }
    }

    private fun getOrCreateRewriter(style: RewriteStyle): Rewriter {
        synchronized(lock) {
            val existing = activeRewriter
            if (existing != null && activeStyle == style) {
                return existing
            }
            closeLocked()
            val options = RewriterOptions.builder(appContext)
                .setLanguage(RewriterOptions.Language.ENGLISH)
                .setOutputType(style.toOutputType())
                .build()
            val created = Rewriting.getClient(options)
            activeRewriter = created
            activeStyle = style
            return created
        }
    }

    override fun close() {
        synchronized(lock) {
            closeLocked()
        }
    }

    private fun closeLocked() {
        try {
            activeRewriter?.close()
        } catch (_: Exception) {
            // Best-effort cleanup to avoid crashing on teardown
        } finally {
            activeRewriter = null
            activeStyle = null
        }
    }

    private fun RewriteStyle.toOutputType(): Int = when (this) {
        RewriteStyle.CLEAR_AND_SIMPLE -> RewriterOptions.OutputType.REPHRASE
        RewriteStyle.FRIENDLY -> RewriterOptions.OutputType.FRIENDLY
        RewriteStyle.PROFESSIONAL -> RewriterOptions.OutputType.PROFESSIONAL
        RewriteStyle.SHORTER -> RewriterOptions.OutputType.SHORTEN
    }

    private fun mapGenAiException(e: GenAiException): String {
        val rawMessage = e.message.orEmpty().lowercase()
        return when {
            "background" in rawMessage ->
                "On-device rewriting only runs while the app is open in the foreground. Return to the app and try again."
            "quota" in rawMessage || "rate" in rawMessage ->
                "On-device AI quota reached temporarily. Wait a moment and try again."
            "bootloader" in rawMessage || "unlocked" in rawMessage ->
                "On-device Gemini Nano is blocked on this device configuration (for example, an unlocked bootloader)."
            else -> when (e.errorCode) {
                GenAiException.ErrorCode.BUSY ->
                    "On-device model is still busy after retrying. Wait a few seconds and try again."
                GenAiException.ErrorCode.NOT_AVAILABLE,
                AICORE_FEATURE_NOT_FOUND_CODE,
                -> UNAVAILABLE_MESSAGE
                GenAiException.ErrorCode.REQUEST_TOO_LARGE ->
                    "Your draft exceeds the on-device token limit (~256 tokens). Shorten it below 150 words and try again."
                GenAiException.ErrorCode.REQUEST_TOO_SMALL ->
                    "Your draft is too short to rewrite. Add a bit more text and try again."
                GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE ->
                    "Not enough free storage to download or run the on-device model."
                GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE ->
                    "A system or Android AICore update is required before on-device rewriting can run."
                GenAiException.ErrorCode.AICORE_INCOMPATIBLE ->
                    "This device's Android AICore version is incompatible with ML Kit GenAI Rewriting."
                GenAiException.ErrorCode.CANCELLED ->
                    "Rewrite was cancelled."
                else ->
                    "On-device rewrite failed (code ${e.errorCode}): ${e.localizedMessage ?: "please try again"}."
            }
        }
    }

    companion object {
        private const val MAX_BUSY_RETRIES = 3
        private const val INITIAL_BACKOFF_MS = 400L
        private const val AICORE_FEATURE_NOT_FOUND_CODE = 606

        const val UNAVAILABLE_MESSAGE =
            "On-device Gemini Nano Rewriting is unavailable for this app. Third-party app eligibility via AICore can differ from system apps like Google Messages."
    }
}
