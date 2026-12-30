package com.prem.rewriter.ui

import com.prem.rewriter.data.RewriteEngine
import com.prem.rewriter.data.RewriteEngineException
import com.prem.rewriter.model.FeatureAvailability
import com.prem.rewriter.model.RewriteCandidate
import com.prem.rewriter.model.RewriteStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RewriteViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state checks feature status and enables rewrite only for valid word count`() = runTest {
        val engine = FakeRewriteEngine(status = FeatureAvailability.Available)
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        assertEquals(FeatureAvailability.Available, viewModel.uiState.value.featureAvailability)
        assertEquals(RewriteStyle.CLEAR_AND_SIMPLE, viewModel.uiState.value.selectedStyle)
        assertFalse(viewModel.uiState.value.canRewrite)

        viewModel.onDraftChanged("Please check this draft for clarity.")
        assertEquals(6, viewModel.uiState.value.wordCount)
        assertFalse(viewModel.uiState.value.isSoftWarning)
        assertFalse(viewModel.uiState.value.isOverLimit)
        assertTrue(viewModel.uiState.value.canRewrite)
    }

    @Test
    fun `enforces 150-word soft warning and 200-word hard cap`() = runTest {
        val engine = FakeRewriteEngine(status = FeatureAvailability.Available)
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        viewModel.onDraftChanged(words(149))
        assertFalse(viewModel.uiState.value.isSoftWarning)
        assertFalse(viewModel.uiState.value.isOverLimit)
        assertTrue(viewModel.uiState.value.canRewrite)

        viewModel.onDraftChanged(words(150))
        assertTrue(viewModel.uiState.value.isSoftWarning)
        assertFalse(viewModel.uiState.value.isOverLimit)
        assertTrue(viewModel.uiState.value.canRewrite)

        viewModel.onDraftChanged(words(200))
        assertTrue(viewModel.uiState.value.isSoftWarning)
        assertFalse(viewModel.uiState.value.isOverLimit)
        assertTrue(viewModel.uiState.value.canRewrite)

        viewModel.onDraftChanged(words(201))
        assertFalse(viewModel.uiState.value.isSoftWarning)
        assertTrue(viewModel.uiState.value.isOverLimit)
        assertFalse(viewModel.uiState.value.canRewrite)
    }

    @Test
    fun `blocks rewrite when feature is not available`() = runTest {
        val engine = FakeRewriteEngine(status = FeatureAvailability.Downloadable)
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        viewModel.onDraftChanged("Hello team, please review this update.")
        assertFalse(viewModel.uiState.value.canRewrite)

        viewModel.rewrite()
        advanceUntilIdle()
        assertEquals(0, engine.rewriteCallCount)
    }

    @Test
    fun `downloadFeature transitions from Downloadable to Available`() = runTest {
        val engine = FakeRewriteEngine(
            status = FeatureAvailability.Downloadable,
            downloadEmissions = listOf(
                FeatureAvailability.Downloading(bytesDownloaded = 50L, totalBytes = 100L),
                FeatureAvailability.Available,
            ),
        )
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        assertEquals(FeatureAvailability.Downloadable, viewModel.uiState.value.featureAvailability)

        viewModel.downloadFeature()
        advanceUntilIdle()

        assertEquals(FeatureAvailability.Available, viewModel.uiState.value.featureAvailability)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `rewrite updates candidates and passes selected style`() = runTest {
        val expected = listOf(
            RewriteCandidate("Could you please review this draft?"),
            RewriteCandidate("Please take a look at this draft."),
        )
        val engine = FakeRewriteEngine(
            status = FeatureAvailability.Available,
            streamChunks = listOf("Could you ", "Could you please review this draft?"),
            rewriteResult = expected,
        )
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        viewModel.onStyleSelected(RewriteStyle.PROFESSIONAL)
        viewModel.onDraftChanged("can u check this draft")
        viewModel.rewrite()
        advanceUntilIdle()

        assertEquals(RewriteStyle.PROFESSIONAL, engine.lastRewriteStyle)
        assertFalse(viewModel.uiState.value.isRewriting)
        assertEquals("", viewModel.uiState.value.streamingText)
        assertEquals(expected, viewModel.uiState.value.candidates)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `rewrite surfaces RewriteEngineException message and allows dismissal`() = runTest {
        val engine = FakeRewriteEngine(
            status = FeatureAvailability.Available,
            rewriteError = RewriteEngineException("On-device model is still busy."),
        )
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        viewModel.onDraftChanged("Please rewrite this sentence.")
        viewModel.rewrite()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isRewriting)
        assertEquals("On-device model is still busy.", viewModel.uiState.value.errorMessage)

        viewModel.dismissError()
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `clearDraft resets draft, word count, candidates, and errors`() = runTest {
        val engine = FakeRewriteEngine(
            status = FeatureAvailability.Available,
            rewriteResult = listOf(RewriteCandidate("Cleaner text.")),
        )
        val viewModel = RewriteViewModel(engine)
        advanceUntilIdle()

        viewModel.onDraftChanged("Some draft text here.")
        viewModel.rewrite()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.candidates.size)

        viewModel.onClearDraft()
        assertEquals("", viewModel.uiState.value.draft)
        assertEquals(0, viewModel.uiState.value.wordCount)
        assertTrue(viewModel.uiState.value.candidates.isEmpty())
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `onCleared closes the underlying RewriteEngine`() = runTest {
        val engine = FakeRewriteEngine(status = FeatureAvailability.Available)
        val store = androidx.lifecycle.ViewModelStore()
        val provider = androidx.lifecycle.ViewModelProvider(
            store,
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    return RewriteViewModel(engine) as T
                }
            },
        )
        provider[RewriteViewModel::class.java]
        advanceUntilIdle()

        assertFalse(engine.closed)
        store.clear()
        assertTrue(engine.closed)
    }

    private fun words(count: Int): String = List(count) { "word$it" }.joinToString(" ")

    private class FakeRewriteEngine(
        private val status: FeatureAvailability,
        private val downloadEmissions: List<FeatureAvailability> = emptyList(),
        private val streamChunks: List<String> = emptyList(),
        private val rewriteResult: List<RewriteCandidate> = emptyList(),
        private val rewriteError: Throwable? = null,
    ) : RewriteEngine {
        var rewriteCallCount = 0
        var lastRewriteStyle: RewriteStyle? = null
        var closed = false

        override suspend fun checkFeatureStatus(style: RewriteStyle): FeatureAvailability = status

        override fun downloadFeature(style: RewriteStyle): Flow<FeatureAvailability> = flow {
            downloadEmissions.forEach { emit(it) }
        }

        override suspend fun rewrite(
            text: String,
            style: RewriteStyle,
            onStreamChunk: (String) -> Unit,
            onRetryStatus: (String) -> Unit,
        ): List<RewriteCandidate> {
            rewriteCallCount++
            lastRewriteStyle = style
            streamChunks.forEach(onStreamChunk)
            rewriteError?.let { throw it }
            return rewriteResult
        }

        override fun close() {
            closed = true
        }
    }
}
