package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.DshContainer
import com.example.engine.AttemptStatus
import com.example.engine.ProviderAttemptRecord
import com.example.engine.ProviderCallOutcome
import com.example.engine.ProviderTier
import com.example.engine.ProviderTransport
import com.example.engine.RepositoryProviderTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val TAG = "AiRoutingViewModel"

sealed interface RoutingExecutionState {
    data object Idle : RoutingExecutionState

    data class Attempting(
        val activeProvider: String,
        val activeTier: ProviderTier,
        val activeModelId: String,
        val attemptNumber: Int,
        val totalCandidates: Int
    ) : RoutingExecutionState

    data class Streaming(
        val activeProvider: String,
        val activeTier: ProviderTier,
        val activeModelId: String,
        val content: String,
        val reasoning: String,
        val startedAtMs: Long
    ) : RoutingExecutionState

    data class Success(
        val providerName: String,
        val tier: ProviderTier,
        val modelId: String,
        val content: String,
        val reasoning: String,
        val ttftMs: Long,
        val tokensPerSec: Double,
        val fallbackCount: Int
    ) : RoutingExecutionState

    data class Error(
        val message: String,
        val failedAttempts: Int
    ) : RoutingExecutionState
}

data class AiRoutingUiState(
    val executionState: RoutingExecutionState = RoutingExecutionState.Idle,
    val tierOrder: List<ProviderTier> = listOf(
        ProviderTier.LOCAL_SERVER,
        ProviderTier.LAN_LOCAL,
        ProviderTier.FREE_UPSTREAM,
        ProviderTier.SECONDARY_API
    ),
    val enabledTiers: Set<ProviderTier> = ProviderTier.entries.toSet(),
    val attemptTimeoutMs: Long = 45_000L,
    val lastAttempts: List<ProviderAttemptRecord> = emptyList(),
    val lastWinningTier: ProviderTier? = null,
    val lastWinningProvider: String = ""
) {
    val preferLocalServerFirst: Boolean
        get() = enabledTiers.contains(ProviderTier.LOCAL_SERVER) &&
            tierOrder.firstOrNull() == ProviderTier.LOCAL_SERVER

    val isRoutingActive: Boolean
        get() = executionState is RoutingExecutionState.Attempting ||
            executionState is RoutingExecutionState.Streaming

    fun toStreamingDraft(): StreamingDraft = when (val st = executionState) {
        is RoutingExecutionState.Attempting -> StreamingDraft(
            isStreaming = true,
            content = "",
            reasoning = "",
            activeModel = "${st.activeModelId} (attempt ${st.attemptNumber}/${st.totalCandidates})",
            activeChannel = st.activeProvider,
            startedAtMs = System.currentTimeMillis()
        )
        is RoutingExecutionState.Streaming -> StreamingDraft(
            isStreaming = true,
            content = st.content,
            reasoning = st.reasoning,
            activeModel = st.activeModelId,
            activeChannel = st.activeProvider,
            startedAtMs = st.startedAtMs
        )
        else -> StreamingDraft()
    }
}

/**
 * Dedicated ViewModel responsible for AI provider routing and automatic multi-tier fallback:
 * attempts requests via local forward server first, then LAN providers, then free-lane upstreams,
 * then secondary configured APIs whenever an earlier provider fails before emitting content.
 */
class AiRoutingViewModel(
    private val transport: ProviderTransport
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiRoutingUiState())
    val uiState: StateFlow<AiRoutingUiState> = _uiState.asStateFlow()

    private var activeRoutingJob: Job? = null

    fun setPreferLocalServerFirst(preferLocal: Boolean) {
        _uiState.update { state ->
            if (preferLocal) {
                val reordered = listOf(ProviderTier.LOCAL_SERVER) +
                    state.tierOrder.filterNot { it == ProviderTier.LOCAL_SERVER }
                state.copy(
                    tierOrder = reordered,
                    enabledTiers = state.enabledTiers + ProviderTier.LOCAL_SERVER
                )
            } else {
                state.copy(
                    enabledTiers = state.enabledTiers - ProviderTier.LOCAL_SERVER
                )
            }
        }
    }

    fun toggleTierEnabled(tier: ProviderTier, enabled: Boolean) {
        _uiState.update { state ->
            val updated = if (enabled) state.enabledTiers + tier else state.enabledTiers - tier
            // Ensure at least one tier stays enabled so routing never becomes a dead-end
            if (updated.isEmpty()) state else state.copy(enabledTiers = updated)
        }
    }

    fun moveTierPriority(fromIndex: Int, toIndex: Int) {
        _uiState.update { state ->
            val list = state.tierOrder.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices) return@update state
            val moved = list.removeAt(fromIndex)
            list.add(toIndex, moved)
            state.copy(tierOrder = list)
        }
    }

    fun updateAttemptTimeoutMs(timeoutMs: Long) {
        _uiState.update { it.copy(attemptTimeoutMs = timeoutMs.coerceIn(5_000L, 120_000L)) }
    }

    fun resetExecutionState() {
        _uiState.update { it.copy(executionState = RoutingExecutionState.Idle) }
    }

    fun cancelRouting() {
        activeRoutingJob?.cancel()
        activeRoutingJob = null
        _uiState.update { it.copy(executionState = RoutingExecutionState.Idle) }
    }

    fun routePrompt(prompt: String, explicitTargetId: String? = null) {
        val cleaned = prompt.trim()
        if (cleaned.isEmpty() || _uiState.value.isRoutingActive) return

        activeRoutingJob?.cancel()
        activeRoutingJob = viewModelScope.launch {
            val settings = transport.getCurrentSettings()
            val targetId = explicitTargetId ?: settings.selectedTargetId
            val turns = transport.onUserPromptSubmitted(cleaned)

            val policy = _uiState.value
            val candidates = transport.buildCandidates(
                targetId = targetId,
                tierOrder = policy.tierOrder,
                enabledTiers = policy.enabledTiers
            )

            if (candidates.isEmpty()) {
                val errOutcome = ProviderCallOutcome(
                    success = false,
                    resolvedModelId = targetId,
                    resolvedProviderName = "none",
                    httpStatus = 503,
                    errorMessage = "No active providers available. Sync the live roster or enable a provider channel."
                )
                _uiState.update {
                    it.copy(
                        executionState = RoutingExecutionState.Error(errOutcome.errorMessage, 0),
                        lastAttempts = emptyList()
                    )
                }
                transport.onRoutingFinished(targetId, errOutcome, emptyList(), settings.reasoningEffort.name)
                return@launch
            }

            val attemptRecords = candidates.map { c ->
                ProviderAttemptRecord(
                    candidateId = c.id,
                    providerName = c.providerName,
                    tier = c.tier,
                    modelId = c.modelId,
                    endpointUrl = c.endpointUrl,
                    status = AttemptStatus.PENDING
                )
            }.toMutableList()

            _uiState.update { it.copy(lastAttempts = attemptRecords.toList()) }

            var finalOutcome: ProviderCallOutcome? = null
            var winningCandidateIndex = -1

            for ((idx, candidate) in candidates.withIndex()) {
                val attemptStart = System.currentTimeMillis()
                attemptRecords[idx] = attemptRecords[idx].copy(status = AttemptStatus.ATTEMPTING)
                _uiState.update {
                    it.copy(
                        executionState = RoutingExecutionState.Attempting(
                            activeProvider = candidate.providerName,
                            activeTier = candidate.tier,
                            activeModelId = candidate.modelId,
                            attemptNumber = idx + 1,
                            totalCandidates = candidates.size
                        ),
                        lastAttempts = attemptRecords.toList()
                    )
                }

                val contentBuilder = StringBuilder()
                val reasoningBuilder = StringBuilder()
                var emittedAnyToken = false

                val outcome = try {
                    withTimeout(policy.attemptTimeoutMs) {
                        transport.invokeCandidate(
                            candidate = candidate,
                            turns = turns,
                            settings = settings,
                            onDelta = { cDelta, rDelta ->
                                if (cDelta.isNotEmpty() || rDelta.isNotEmpty()) {
                                    emittedAnyToken = true
                                    contentBuilder.append(cDelta)
                                    reasoningBuilder.append(rDelta)
                                    _uiState.update { state ->
                                        state.copy(
                                            executionState = RoutingExecutionState.Streaming(
                                                activeProvider = candidate.providerName,
                                                activeTier = candidate.tier,
                                                activeModelId = candidate.modelId,
                                                content = contentBuilder.toString(),
                                                reasoning = reasoningBuilder.toString(),
                                                startedAtMs = attemptStart
                                            )
                                        )
                                    }
                                }
                            }
                        )
                    }
                } catch (e: TimeoutCancellationException) {
                    Log.w(TAG, "Provider ${candidate.providerName} timed out after ${policy.attemptTimeoutMs}ms")
                    ProviderCallOutcome(
                        success = false,
                        resolvedModelId = candidate.modelId,
                        resolvedProviderName = candidate.providerName,
                        httpStatus = 408,
                        durationMs = System.currentTimeMillis() - attemptStart,
                        errorMessage = "Timed out after ${policy.attemptTimeoutMs / 1000}s"
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Provider ${candidate.providerName} threw exception", e)
                    ProviderCallOutcome(
                        success = false,
                        resolvedModelId = candidate.modelId,
                        resolvedProviderName = candidate.providerName,
                        httpStatus = 0,
                        durationMs = System.currentTimeMillis() - attemptStart,
                        errorMessage = e.localizedMessage ?: "Unexpected provider error"
                    )
                }

                val elapsed = (System.currentTimeMillis() - attemptStart).coerceAtLeast(1L)

                if (outcome.success) {
                    attemptRecords[idx] = attemptRecords[idx].copy(
                        status = AttemptStatus.SUCCEEDED,
                        httpStatus = outcome.httpStatus.takeIf { it > 0 } ?: 200,
                        latencyMs = outcome.ttftMs.takeIf { it > 0 } ?: elapsed
                    )
                    for (remaining in (idx + 1) until attemptRecords.size) {
                        attemptRecords[remaining] = attemptRecords[remaining].copy(status = AttemptStatus.SKIPPED)
                    }
                    finalOutcome = outcome
                    winningCandidateIndex = idx
                    break
                } else {
                    attemptRecords[idx] = attemptRecords[idx].copy(
                        status = AttemptStatus.FAILED,
                        httpStatus = outcome.httpStatus,
                        latencyMs = elapsed,
                        errorReason = outcome.errorMessage.ifBlank { "Request failed" }
                    )
                    _uiState.update { it.copy(lastAttempts = attemptRecords.toList()) }

                    // If partial tokens were already streamed to the user, stop failover to avoid mixing outputs
                    if (emittedAnyToken) {
                        finalOutcome = outcome.copy(
                            content = contentBuilder.toString(),
                            reasoningContent = reasoningBuilder.toString()
                        )
                        break
                    }
                }
            }

            if (finalOutcome != null && finalOutcome.success && winningCandidateIndex >= 0) {
                val winner = candidates[winningCandidateIndex]
                val fallbacksUsed = attemptRecords.count { it.status == AttemptStatus.FAILED }
                _uiState.update {
                    it.copy(
                        executionState = RoutingExecutionState.Success(
                            providerName = winner.providerName,
                            tier = winner.tier,
                            modelId = finalOutcome.resolvedModelId.ifBlank { winner.modelId },
                            content = finalOutcome.content,
                            reasoning = finalOutcome.reasoningContent,
                            ttftMs = finalOutcome.ttftMs,
                            tokensPerSec = finalOutcome.tokensPerSec,
                            fallbackCount = fallbacksUsed
                        ),
                        lastAttempts = attemptRecords.toList(),
                        lastWinningTier = winner.tier,
                        lastWinningProvider = winner.providerName
                    )
                }
                transport.onRoutingFinished(
                    targetId = targetId,
                    outcome = finalOutcome,
                    attempts = attemptRecords.toList(),
                    reasoningTier = settings.reasoningEffort.name
                )
            } else {
                val failedCount = attemptRecords.count { it.status == AttemptStatus.FAILED }
                val summaryError = finalOutcome?.errorMessage?.takeIf { it.isNotBlank() }
                    ?: attemptRecords.lastOrNull { it.status == AttemptStatus.FAILED }?.errorReason
                    ?: "All $failedCount providers failed."
                val combinedTrace = attemptRecords
                    .filter { it.status == AttemptStatus.FAILED }
                    .joinToString(" | ") { "${it.providerName}: ${it.errorReason.take(60)}" }
                val errorOutcome = (finalOutcome ?: ProviderCallOutcome(success = false)).copy(
                    success = false,
                    httpStatus = finalOutcome?.httpStatus ?: 502,
                    errorMessage = if (combinedTrace.isNotBlank()) combinedTrace else summaryError
                )
                _uiState.update {
                    it.copy(
                        executionState = RoutingExecutionState.Error(
                            message = errorOutcome.errorMessage,
                            failedAttempts = failedCount
                        ),
                        lastAttempts = attemptRecords.toList()
                    )
                }
                transport.onRoutingFinished(
                    targetId = targetId,
                    outcome = errorOutcome,
                    attempts = attemptRecords.toList(),
                    reasoningTier = settings.reasoningEffort.name
                )
            }
        }
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = DshContainer.getRepository(context)
            return AiRoutingViewModel(RepositoryProviderTransport(repo)) as T
        }
    }
}
