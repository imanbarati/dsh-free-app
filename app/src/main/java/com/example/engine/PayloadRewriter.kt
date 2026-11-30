package com.example.engine

import com.example.data.local.DshSettings
import com.example.data.local.ReasoningEffort
import org.json.JSONArray
import org.json.JSONObject

data class ChatTurn(
    val role: String,
    val content: String
)

data class RewrittenPayload(
    val messages: List<ChatTurn>,
    val originalChars: Int,
    val finalChars: Int,
    val savedTokensEstimate: Int,
    val operationsApplied: List<String>,
    val enforcedMaxTokens: Int,
    val reasoningEffortApi: String?
)

object PayloadRewriter {

    private val multipleBlankLines = Regex("\n{3,}")
    private val trailingSpaces = Regex("[ \t]+\n")
    private val diffNoiseLine = Regex("^(index [0-9a-f]+\\.\\.[0-9a-f]+.*|--- /dev/null|\\+\\+\\+ b/.*)$")

    /**
     * Applies dsh-our-free-model's token savers (tool/diff compaction, whitespace collapsing,
     * sliding history window) and enforces binding reasoning output-token budgets.
     */
    fun rewrite(
        turns: List<ChatTurn>,
        settings: DshSettings,
        requestedMaxTokens: Int? = null,
        requestedReasoningEffort: String? = null
    ): RewrittenPayload {
        val originalChars = turns.sumOf { it.content.length }
        val ops = mutableListOf<String>()

        var working = turns.map { it.copy() }

        // 1. Sliding history window (always preserve system/developer messages + newest N turns)
        if (settings.slidingHistoryTurns > 0) {
            val systemTurns = working.filter { it.role == "system" || it.role == "developer" }
            val nonSystem = working.filterNot { it.role == "system" || it.role == "developer" }
            if (nonSystem.size > settings.slidingHistoryTurns) {
                val dropped = nonSystem.size - settings.slidingHistoryTurns
                working = systemTurns + nonSystem.takeLast(settings.slidingHistoryTurns)
                ops += "window(-$dropped turns)"
            }
        }

        // 2. Tool output & large payload compaction (replicates in-place tool_result/diff shedding)
        if (settings.compactToolOutputs) {
            val limit = settings.toolOutputMaxChars.coerceAtLeast(400)
            var compactedCount = 0
            working = working.map { turn ->
                val isToolLike = turn.role == "tool" ||
                    turn.content.contains("diff --git") ||
                    turn.content.contains("<tool_result>") ||
                    turn.content.contains("\"tool_result\"") ||
                    turn.content.length > limit * 2
                if (isToolLike && turn.content.length > limit) {
                    compactedCount++
                    turn.copy(content = compactVerboseText(turn.content, limit))
                } else {
                    turn
                }
            }
            if (compactedCount > 0) {
                ops += "tool-compact($compactedCount)"
            }
        }

        // 3. Whitespace & blank-line deduplication
        if (settings.compactWhitespace) {
            var trimmedAny = false
            working = working.map { turn ->
                val cleaned = turn.content
                    .replace("\r\n", "\n")
                    .replace(trailingSpaces, "\n")
                    .replace(multipleBlankLines, "\n\n")
                    .trim()
                if (cleaned.length < turn.content.length) {
                    trimmedAny = true
                }
                turn.copy(content = cleaned)
            }
            if (trimmedAny) {
                ops += "whitespace"
            }
        }

        val finalChars = working.sumOf { it.content.length }
        val savedChars = (originalChars - finalChars).coerceAtLeast(0)
        val savedTokens = (savedChars + 3) / 4

        // 4. Enforced Reasoning Budget: convert abstract reasoning_effort into binding max_tokens ceiling
        val activeEffort = if (!requestedReasoningEffort.isNullOrBlank()) {
            ReasoningEffort.fromString(requestedReasoningEffort)
        } else {
            settings.reasoningEffort
        }

        val hardCeiling = if (settings.enforceHardBudget) {
            minOf(activeEffort.defaultBudgetTokens, settings.customMaxOutputTokens.coerceAtLeast(256))
        } else {
            settings.customMaxOutputTokens.coerceAtLeast(256)
        }

        val enforcedMaxTokens = if (requestedMaxTokens != null && requestedMaxTokens > 0) {
            if (settings.enforceHardBudget) minOf(requestedMaxTokens, hardCeiling) else requestedMaxTokens
        } else {
            hardCeiling
        }

        val apiEffort = if (activeEffort == ReasoningEffort.OFF) null else activeEffort.apiValue

        return RewrittenPayload(
            messages = working,
            originalChars = originalChars,
            finalChars = finalChars,
            savedTokensEstimate = savedTokens,
            operationsApplied = ops,
            enforcedMaxTokens = enforcedMaxTokens,
            reasoningEffortApi = apiEffort
        )
    }

    private fun compactVerboseText(text: String, maxChars: Int): String {
        val lines = text.lines().filterNot { diffNoiseLine.matches(it.trim()) }
        val filtered = lines.joinToString("\n")
        if (filtered.length <= maxChars) return filtered

        val headLen = (maxChars * 0.62).toInt().coerceAtLeast(160)
        val tailLen = (maxChars * 0.28).toInt().coerceAtLeast(100)
        val omittedChars = (filtered.length - headLen - tailLen).coerceAtLeast(0)
        val omittedTokens = (omittedChars + 3) / 4
        return buildString {
            append(filtered.take(headLen).trimEnd())
            append("\n\n[dsh-compact: omitted ")
            append(omittedChars)
            append(" chars (~")
            append(omittedTokens)
            append(" tokens)]\n\n")
            append(filtered.takeLast(tailLen).trimStart())
        }
    }

    fun buildOpenAiRequestBody(
        modelId: String,
        rewritten: RewrittenPayload,
        stream: Boolean,
        temperature: Double? = null
    ): JSONObject {
        val messagesJson = JSONArray()
        rewritten.messages.forEach { turn ->
            messagesJson.put(
                JSONObject().apply {
                    put("role", turn.role)
                    put("content", turn.content)
                }
            )
        }
        return JSONObject().apply {
            put("model", modelId)
            put("messages", messagesJson)
            put("stream", stream)
            put("max_tokens", rewritten.enforcedMaxTokens)
            if (rewritten.reasoningEffortApi != null) {
                put("reasoning_effort", rewritten.reasoningEffortApi)
            }
            if (temperature != null) {
                put("temperature", temperature)
            }
        }
    }

    fun buildAnthropicRequestBody(
        modelId: String,
        rewritten: RewrittenPayload,
        stream: Boolean
    ): JSONObject {
        val systemParts = rewritten.messages
            .filter { it.role == "system" || it.role == "developer" }
            .joinToString("\n\n") { it.content }
        val convoTurns = rewritten.messages.filterNot { it.role == "system" || it.role == "developer" }
        val messagesJson = JSONArray()
        convoTurns.forEach { turn ->
            val mappedRole = if (turn.role == "assistant") "assistant" else "user"
            messagesJson.put(
                JSONObject().apply {
                    put("role", mappedRole)
                    put("content", turn.content)
                }
            )
        }
        return JSONObject().apply {
            put("model", modelId)
            if (systemParts.isNotBlank()) {
                put("system", systemParts)
            }
            put("messages", messagesJson)
            put("max_tokens", rewritten.enforcedMaxTokens)
            put("stream", stream)
        }
    }

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        return ((text.length + 3) / 4).coerceAtLeast(1)
    }
}
