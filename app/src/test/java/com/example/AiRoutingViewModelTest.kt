package com.example

import com.example.data.local.DshSettings
import com.example.engine.AttemptStatus
import com.example.engine.ChatTurn
import com.example.engine.ProviderAttemptRecord
import com.example.engine.ProviderCallOutcome
import com.example.engine.ProviderCandidate
import com.example.engine.ProviderTier
import com.example.engine.ProviderTransport
import com.example.ui.AiRoutingViewModel
import com.example.ui.RoutingExecutionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiRoutingViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeProviderTransport(
        private val outcomesByCandidateId: Map<String, ProviderCallOutcome>
    ) : ProviderTransport {
        val invokedCandidateIds = mutableListOf<String>()
        var lastFinishedOutcome: ProviderCallOutcome? = null

        private val catalog = listOf(
            ProviderCandidate(
                id = "local_18789",
                providerName = "Local Server :18789",
                tier = ProviderTier.LOCAL_SERVER,
                modelId = "chain/free-auto",
                endpointUrl = "http://127.0.0.1:18789/v1/chat/completions"
            ),
            ProviderCandidate(
                id = "opencode_zen",
                providerName = "OpenCode Zen (Free Lane)",
                tier = ProviderTier.FREE_UPSTREAM,
                modelId = "deepseek-v4-flash-free",
                endpointUrl = "https://opencode.ai/zen/v1"
            ),
            ProviderCandidate(
                id = "secondary_deepseek",
                providerName = "DeepSeek Direct",
                tier = ProviderTier.SECONDARY_API,
                modelId = "deepseek-chat",
                endpointUrl = "https://api.deepseek.com/v1"
            )
        )

        override suspend fun buildCandidates(
            targetId: String,
            tierOrder: List<ProviderTier>,
            enabledTiers: Set<ProviderTier>
        ): List<ProviderCandidate> {
            return tierOrder
                .filter { enabledTiers.contains(it) }
                .flatMap { tier -> catalog.filter { it.tier == tier } }
        }

        override suspend fun invokeCandidate(
            candidate: ProviderCandidate,
            turns: List<ChatTurn>,
            settings: DshSettings,
            onDelta: (String, String) -> Unit
        ): ProviderCallOutcome {
            invokedCandidateIds += candidate.id
            val outcome = outcomesByCandidateId[candidate.id]
                ?: ProviderCallOutcome(success = false, httpStatus = 502, errorMessage = "Unconfigured")
            if (outcome.success && outcome.content.isNotEmpty()) {
                onDelta(outcome.content, outcome.reasoningContent)
            }
            return outcome
        }

        override suspend fun onUserPromptSubmitted(prompt: String): List<ChatTurn> =
            listOf(ChatTurn("user", prompt))

        override suspend fun onRoutingFinished(
            targetId: String,
            outcome: ProviderCallOutcome,
            attempts: List<ProviderAttemptRecord>,
            reasoningTier: String
        ) {
            lastFinishedOutcome = outcome
        }

        override suspend fun getCurrentSettings(): DshSettings = DshSettings()
    }

    @Test
    fun attemptsLocalServerFirstAndSkipsSecondariesOnSuccess() = runTest(testDispatcher) {
        val transport = FakeProviderTransport(
            mapOf(
                "local_18789" to ProviderCallOutcome(
                    success = true,
                    content = "Hello from local server",
                    resolvedModelId = "deepseek-v4-flash-free",
                    resolvedProviderName = "Local Server :18789",
                    httpStatus = 200,
                    ttftMs = 22
                )
            )
        )
        val vm = AiRoutingViewModel(transport)

        vm.routePrompt("ping")
        advanceUntilIdle()

        assertEquals(listOf("local_18789"), transport.invokedCandidateIds)
        val state = vm.uiState.value
        val success = state.executionState as RoutingExecutionState.Success
        assertEquals(ProviderTier.LOCAL_SERVER, success.tier)
        assertEquals(0, success.fallbackCount)
        assertEquals(AttemptStatus.SUCCEEDED, state.lastAttempts[0].status)
        assertEquals(AttemptStatus.SKIPPED, state.lastAttempts[1].status)
        assertEquals(AttemptStatus.SKIPPED, state.lastAttempts[2].status)
    }

    @Test
    fun fallsBackFromLocalServerToFreeUpstreamThenSecondaryApi() = runTest(testDispatcher) {
        val transport = FakeProviderTransport(
            mapOf(
                "local_18789" to ProviderCallOutcome(
                    success = false,
                    httpStatus = 503,
                    errorMessage = "Connection refused on 127.0.0.1:18789"
                ),
                "opencode_zen" to ProviderCallOutcome(
                    success = false,
                    httpStatus = 429,
                    errorMessage = "Rate limit exceeded"
                ),
                "secondary_deepseek" to ProviderCallOutcome(
                    success = true,
                    content = "Rescued by secondary DeepSeek API",
                    resolvedModelId = "deepseek-chat",
                    resolvedProviderName = "DeepSeek Direct",
                    httpStatus = 200,
                    ttftMs = 140
                )
            )
        )
        val vm = AiRoutingViewModel(transport)

        vm.routePrompt("Explain fallback routing")
        advanceUntilIdle()

        assertEquals(
            listOf("local_18789", "opencode_zen", "secondary_deepseek"),
            transport.invokedCandidateIds
        )
        val state = vm.uiState.value
        val success = state.executionState as RoutingExecutionState.Success
        assertEquals(ProviderTier.SECONDARY_API, success.tier)
        assertEquals(2, success.fallbackCount)
        assertEquals("Rescued by secondary DeepSeek API", success.content)
        assertEquals(AttemptStatus.FAILED, state.lastAttempts[0].status)
        assertEquals(AttemptStatus.FAILED, state.lastAttempts[1].status)
        assertEquals(AttemptStatus.SUCCEEDED, state.lastAttempts[2].status)
    }

    @Test
    fun surfacesAggregatedErrorWhenEveryProviderFails() = runTest(testDispatcher) {
        val transport = FakeProviderTransport(
            mapOf(
                "local_18789" to ProviderCallOutcome(success = false, httpStatus = 503, errorMessage = "Local down"),
                "opencode_zen" to ProviderCallOutcome(success = false, httpStatus = 500, errorMessage = "Zen 500"),
                "secondary_deepseek" to ProviderCallOutcome(success = false, httpStatus = 401, errorMessage = "Missing key")
            )
        )
        val vm = AiRoutingViewModel(transport)

        vm.routePrompt("test failure")
        advanceUntilIdle()

        val err = vm.uiState.value.executionState as RoutingExecutionState.Error
        assertEquals(3, err.failedAttempts)
        assertTrue(err.message.contains("Local down"))
        assertTrue(err.message.contains("Zen 500"))
        assertTrue(err.message.contains("Missing key"))
    }

    @Test
    fun disablingLocalFirstStartsDirectlyAtFreeUpstream() = runTest(testDispatcher) {
        val transport = FakeProviderTransport(
            mapOf(
                "opencode_zen" to ProviderCallOutcome(
                    success = true,
                    content = "Direct cloud response",
                    resolvedModelId = "deepseek-v4-flash-free",
                    resolvedProviderName = "OpenCode Zen (Free Lane)",
                    httpStatus = 200
                )
            )
        )
        val vm = AiRoutingViewModel(transport)
        vm.setPreferLocalServerFirst(false)

        vm.routePrompt("cloud direct")
        advanceUntilIdle()

        assertEquals(listOf("opencode_zen"), transport.invokedCandidateIds)
        val success = vm.uiState.value.executionState as RoutingExecutionState.Success
        assertEquals(ProviderTier.FREE_UPSTREAM, success.tier)
    }
}
