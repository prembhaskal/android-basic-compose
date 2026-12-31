package com.prem.rewriter.data

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteCandidate
import com.prem.rewriter.model.RewriteStyle
import com.prem.rewriter.util.DebugLogCollector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import java.io.File

class LiteRtRewriteEngine(
    context: Context,
    private val modelStore: LocalModelStore,
) : RewriteEngine {

    private val cacheDirPath = context.applicationContext.cacheDir.absolutePath
    private val lock = Any()
    private var activeEngine: Engine? = null
    private var activeModelPath: String? = null
    @Volatile
    private var activeBackendName: String? = null
    private var gpuUnsupported: Boolean = false

    val loadedModelName: String?
        get() = modelStore.findModelFile()?.name

    val currentBackendLabel: String?
        get() = activeBackendName

    override suspend fun checkFeatureStatus(style: RewriteStyle): FeatureAvailability {
        val modelFile = modelStore.findModelFile()
        return if (modelFile != null) {
            FeatureAvailability.Available
        } else {
            FeatureAvailability.NeedsLocalModel(
                message = "On-device AICore Rewriting is unavailable on this device. Import a local .litertlm model (e.g., gemma3-1b-it-int4.litertlm) to rewrite 100% offline.",
                adbPushDir = modelStore.externalModelsDirHint(),
            )
        }
    }

    override fun downloadFeature(style: RewriteStyle): Flow<FeatureAvailability> = emptyFlow()

    override suspend fun rewrite(
        text: String,
        style: RewriteStyle,
        onStreamChunk: (String) -> Unit,
        onRetryStatus: (String) -> Unit,
    ): List<RewriteCandidate> = withContext(Dispatchers.IO) {
        val modelFile = modelStore.findModelFile()
            ?: throw RewriteEngineException(
                "No local .litertlm model found. Import a model file first."
            )

        val engine = getOrInitializeEngine(modelFile, onRetryStatus)
        val rawOutput = try {
            runConversation(engine, text, style, onStreamChunk)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (activeBackendName == "GPU") {
                Log.w(TAG, "GPU rewrite failed; falling back to CPU", e)
                DebugLogCollector.shared.record(TAG, "GPU rewrite failed; falling back to CPU", e)
                synchronized(lock) {
                    gpuUnsupported = true
                    closeLocked()
                }
                onRetryStatus("GPU backend unavailable on this device. Switching to CPU...")
                val cpuEngine = getOrInitializeEngine(modelFile, onRetryStatus)
                try {
                    runConversation(cpuEngine, text, style, onStreamChunk)
                } catch (cpuEx: CancellationException) {
                    throw cpuEx
                } catch (cpuEx: Exception) {
                    throw RewriteEngineException(
                        "LiteRT-LM rewrite failed (CPU): ${cpuEx.localizedMessage ?: "unexpected error"}.",
                        cpuEx,
                    )
                }
            } else {
                throw RewriteEngineException(
                    "LiteRT-LM rewrite failed (${activeBackendName ?: "unknown"}): ${e.localizedMessage ?: "unexpected error"}.",
                    e,
                )
            }
        }

        val cleaned = cleanModelOutput(rawOutput)
        if (cleaned.isEmpty()) {
            throw RewriteEngineException(
                "The local model returned an empty rewrite. Try adjusting your draft and run again."
            )
        }
        listOf(RewriteCandidate(text = cleaned))
    }

    private suspend fun runConversation(
        engine: Engine,
        text: String,
        style: RewriteStyle,
        onStreamChunk: (String) -> Unit,
    ): String {
        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(systemPromptFor(style)),
            samplerConfig = SamplerConfig(
                topK = 40,
                topP = 0.9,
                temperature = 0.3,
            ),
        )
        val accumulated = StringBuilder()
        engine.createConversation(conversationConfig).use { conversation ->
            conversation.sendMessageAsync(userPromptFor(text)).collect { message ->
                val chunk = message.contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString(separator = "") { it.text }
                if (chunk.isNotEmpty()) {
                    accumulated.append(chunk)
                    onStreamChunk(accumulated.toString().trimStart())
                }
            }
        }
        return accumulated.toString()
    }

    private fun getOrInitializeEngine(
        modelFile: File,
        onRetryStatus: (String) -> Unit,
    ): Engine {
        synchronized(lock) {
            val existing = activeEngine
            if (existing != null && activeModelPath == modelFile.absolutePath && existing.isInitialized()) {
                return existing
            }
            closeLocked()
            onRetryStatus("Loading ${modelFile.name} on-device...")

            val (engine, backendLabel) = if (!gpuUnsupported) {
                val gpuAttempt = runCatching {
                    createAndInitEngine(modelFile, Backend.GPU())
                }
                if (gpuAttempt.isSuccess) {
                    DebugLogCollector.shared.record(TAG, "Initialized ${modelFile.name} on GPU")
                    gpuAttempt.getOrThrow() to "GPU"
                } else {
                    Log.w(TAG, "GPU engine initialization failed; falling back to CPU", gpuAttempt.exceptionOrNull())
                    DebugLogCollector.shared.record(
                        TAG,
                        "GPU engine init failed; falling back to CPU",
                        gpuAttempt.exceptionOrNull(),
                    )
                    gpuUnsupported = true
                    onRetryStatus("GPU backend unavailable, loading ${modelFile.name} on CPU...")
                    loadCpuEngine(modelFile).also {
                        DebugLogCollector.shared.record(TAG, "Initialized ${modelFile.name} on CPU")
                    } to "CPU"
                }
            } else {
                loadCpuEngine(modelFile).also {
                    DebugLogCollector.shared.record(TAG, "Initialized ${modelFile.name} on CPU")
                } to "CPU"
            }

            activeEngine = engine
            activeModelPath = modelFile.absolutePath
            activeBackendName = backendLabel
            return engine
        }
    }

    private fun loadCpuEngine(modelFile: File): Engine {
        return try {
            createAndInitEngine(modelFile, Backend.CPU())
        } catch (e: Exception) {
            throw RewriteEngineException(
                "Failed to load ${modelFile.name}: ${e.localizedMessage ?: "incompatible model or insufficient RAM"}.",
                e,
            )
        }
    }

    private fun createAndInitEngine(modelFile: File, backend: Backend): Engine {
        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = backend,
            maxNumTokens = MAX_NUM_TOKENS,
            cacheDir = cacheDirPath,
        )
        val engine = Engine(config)
        try {
            engine.initialize()
            return engine
        } catch (e: Exception) {
            runCatching { engine.close() }
            throw e
        }
    }

    override fun close() {
        synchronized(lock) {
            closeLocked()
        }
    }

    private fun closeLocked() {
        try {
            activeEngine?.close()
        } catch (_: Exception) {
            // Best-effort cleanup
        } finally {
            activeEngine = null
            activeModelPath = null
        }
    }

    private fun systemPromptFor(style: RewriteStyle): String {
        val styleGuidance = when (style) {
            RewriteStyle.CLEAR_AND_SIMPLE ->
                "Rewrite the draft into clear, simple, natural everyday English while preserving the original meaning."
            RewriteStyle.FRIENDLY ->
                "Rewrite the draft into warm, friendly, natural English while preserving the original meaning."
            RewriteStyle.PROFESSIONAL ->
                "Rewrite the draft into polite, clear, professional workplace English while preserving the original meaning."
            RewriteStyle.SHORTER ->
                "Rewrite the draft into concise, clear, natural English using fewer words while keeping the key meaning."
        }
        return "$styleGuidance Output ONLY the rewritten text with no explanations, quotes, or preamble."
    }

    private fun userPromptFor(draft: String): String =
        "Rewrite the following English draft:\n\n$draft"

    private fun cleanModelOutput(raw: String): String {
        return raw.trim()
            .removeSurrounding("\"")
            .trim()
    }

    companion object {
        private const val TAG = "LiteRtRewriteEngine"
        private const val MAX_NUM_TOKENS = 1024
    }
}
