package com.prem.rewriter.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.prem.rewriter.data.AndroidLocalModelStore
import com.prem.rewriter.data.CompositeRewriteEngine
import com.prem.rewriter.data.LiteRtRewriteEngine
import com.prem.rewriter.data.LocalModelStore
import com.prem.rewriter.data.MlKitRewriteEngine
import com.prem.rewriter.data.RewriteEngine
import com.prem.rewriter.data.RewriteEngineException
import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteStyle
import com.prem.rewriter.model.RewriteUiState
import com.prem.rewriter.util.WordCounter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RewriteViewModel(
    private val engine: RewriteEngine,
    private val modelStore: LocalModelStore? = null,
    private val engineLabelProvider: () -> String = { "On-device AI" },
) : ViewModel() {

    private val _uiState = MutableStateFlow(RewriteUiState())
    val uiState: StateFlow<RewriteUiState> = _uiState.asStateFlow()

    private var rewriteJob: Job? = null
    private var downloadJob: Job? = null

    init {
        checkFeatureStatus()
    }

    fun onDraftChanged(newDraft: String) {
        val count = WordCounter.countWords(newDraft)
        _uiState.update { state ->
            state.copy(
                draft = newDraft,
                wordCount = count,
                errorMessage = null,
            )
        }
    }

    fun onClearDraft() {
        rewriteJob?.cancel()
        _uiState.update { state ->
            state.copy(
                draft = "",
                wordCount = 0,
                isRewriting = false,
                streamingText = "",
                candidates = emptyList(),
                errorMessage = null,
                retryStatusMessage = null,
            )
        }
    }

    fun onPasteDraft(pastedText: String) {
        onDraftChanged(pastedText)
    }

    fun onStyleSelected(style: RewriteStyle) {
        _uiState.update { state ->
            state.copy(
                selectedStyle = style,
                errorMessage = null,
            )
        }
    }

    fun checkFeatureStatus() {
        if (downloadJob?.isActive == true) return
        val style = _uiState.value.selectedStyle
        viewModelScope.launch {
            val status = engine.checkFeatureStatus(style)
            _uiState.update { state ->
                state.copy(
                    featureAvailability = status,
                    activeEngineLabel = engineLabelProvider(),
                )
            }
        }
    }

    fun downloadFeature() {
        if (downloadJob?.isActive == true) return
        val style = _uiState.value.selectedStyle
        downloadJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    featureAvailability = FeatureAvailability.Downloading(),
                    errorMessage = null,
                )
            }
            engine.downloadFeature(style)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    val message = when (throwable) {
                        is RewriteEngineException -> throwable.userMessage
                        else -> "Download failed: ${throwable.localizedMessage ?: "unexpected error"}."
                    }
                    _uiState.update { state ->
                        state.copy(
                            featureAvailability = FeatureAvailability.Downloadable,
                            errorMessage = message,
                        )
                    }
                }
                .collect { availability ->
                    _uiState.update { state ->
                        state.copy(
                            featureAvailability = availability,
                            activeEngineLabel = engineLabelProvider(),
                        )
                    }
                }
        }
    }

    fun importLocalModel(uri: Uri) {
        val store = modelStore ?: return
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    featureAvailability = FeatureAvailability.Downloading(),
                    errorMessage = null,
                )
            }
            try {
                store.importModel(uri) { bytesCopied, totalBytes ->
                    _uiState.update { state ->
                        state.copy(
                            featureAvailability = FeatureAvailability.Downloading(
                                bytesDownloaded = bytesCopied,
                                totalBytes = totalBytes,
                            )
                        )
                    }
                }
                val status = engine.checkFeatureStatus(_uiState.value.selectedStyle)
                _uiState.update { state ->
                    state.copy(
                        featureAvailability = status,
                        activeEngineLabel = engineLabelProvider(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RewriteEngineException) {
                val status = engine.checkFeatureStatus(_uiState.value.selectedStyle)
                _uiState.update { state ->
                    state.copy(
                        featureAvailability = status,
                        errorMessage = e.userMessage,
                    )
                }
            } catch (e: Exception) {
                val status = engine.checkFeatureStatus(_uiState.value.selectedStyle)
                _uiState.update { state ->
                    state.copy(
                        featureAvailability = status,
                        errorMessage = "Model import failed: ${e.localizedMessage ?: "unexpected error"}.",
                    )
                }
            }
        }
    }

    fun rewrite() {
        val snapshot = _uiState.value
        if (!snapshot.canRewrite) return

        rewriteJob?.cancel()
        rewriteJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isRewriting = true,
                    streamingText = "",
                    candidates = emptyList(),
                    errorMessage = null,
                    retryStatusMessage = null,
                )
            }
            try {
                val results = engine.rewrite(
                    text = snapshot.draft.trim(),
                    style = snapshot.selectedStyle,
                    onStreamChunk = { partial ->
                        _uiState.update { state ->
                            state.copy(
                                streamingText = partial,
                                retryStatusMessage = null,
                                activeEngineLabel = engineLabelProvider(),
                            )
                        }
                    },
                    onRetryStatus = { retryMsg ->
                        _uiState.update { state ->
                            state.copy(retryStatusMessage = retryMsg)
                        }
                    },
                )
                _uiState.update { state ->
                    state.copy(
                        isRewriting = false,
                        streamingText = "",
                        candidates = results,
                        retryStatusMessage = null,
                        activeEngineLabel = engineLabelProvider(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RewriteEngineException) {
                _uiState.update { state ->
                    state.copy(
                        isRewriting = false,
                        streamingText = "",
                        errorMessage = e.userMessage,
                        retryStatusMessage = null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        isRewriting = false,
                        streamingText = "",
                        errorMessage = "Rewrite failed: ${e.localizedMessage ?: "unexpected error"}.",
                        retryStatusMessage = null,
                    )
                }
            }
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        engine.close()
        super.onCleared()
    }

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val modelStore = AndroidLocalModelStore(appContext)
                    val mlKit = MlKitRewriteEngine(appContext)
                    val liteRt = LiteRtRewriteEngine(appContext, modelStore)
                    val composite = CompositeRewriteEngine(mlKit, liteRt)
                    return RewriteViewModel(
                        engine = composite,
                        modelStore = modelStore,
                        engineLabelProvider = { composite.activeEngineDescription },
                    ) as T
                }
            }
        }
    }
}
