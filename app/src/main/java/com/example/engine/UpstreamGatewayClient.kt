package com.example.engine

import android.util.Log
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelProtocol
import com.example.data.local.DshSettings
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

private const val TAG = "UpstreamGatewayClient"
private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

data class ModelDiscoveryResult(
    val models: List<ModelEntity>,
    val httpStatus: Int,
    val error: String? = null
)

data class ProbeResult(
    val compositeId: String,
    val health: ModelHealth,
    val latencyMs: Long,
    val httpStatus: Int,
    val refusalReason: String = ""
)

data class RouteHop(
    val channel: ChannelEntity,
    val model: ModelEntity
)

data class ExecutionResult(
    val success: Boolean,
    val content: String,
    val reasoningContent: String,
    val resolvedModelId: String,
    val resolvedChannelName: String,
    val httpStatus: Int,
    val ttftMs: Long,
    val totalDurationMs: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val savedTokens: Int,
    val tokensPerSec: Double,
    val failoverCount: Int,
    val failoverTrace: String,
    val errorMessage: String = ""
)

class UpstreamGatewayClient {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetchModels(channel: ChannelEntity): ModelDiscoveryResult = withContext(Dispatchers.IO) {
        val baseUrl = channel.baseUrl.trimEnd('/')
        val url = if (baseUrl.endsWith("/models")) baseUrl else "$baseUrl/models"

        val requestBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", "dsh-our-free-model-android/1.0")

        applyAuthHeaders(requestBuilder, channel)

        try {
            probeClient.newCall(requestBuilder.build()).execute().use { response ->
                val rawBody = response.body?.string().orEmpty().trim()
                if (!response.isSuccessful) {
                    val detail = extractErrorMessage(rawBody).ifBlank { "HTTP ${response.code}" }
                    return@withContext ModelDiscoveryResult(
                        models = emptyList(),
                        httpStatus = response.code,
                        error = detail
                    )
                }

                // Body-shape parsing: tolerates quirky Content-Type headers and object/array shapes
                val parsedModels = parseModelsBodyShape(rawBody, channel)
                ModelDiscoveryResult(
                    models = parsedModels,
                    httpStatus = response.code,
                    error = if (parsedModels.isEmpty()) "Upstream returned 0 models" else null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "fetchModels failed for ${channel.name}", e)
            ModelDiscoveryResult(
                models = emptyList(),
                httpStatus = 0,
                error = e.localizedMessage ?: "Network error contacting ${channel.name}"
            )
        }
    }

    suspend fun probeModel(channel: ChannelEntity, model: ModelEntity): ProbeResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val isAnthropic = channel.resolvedProtocol() == ChannelProtocol.ANTHROPIC_COMPAT
        val endpoint = buildInferenceUrl(channel.baseUrl, isAnthropic)
        val minimalPayload = if (isAnthropic) {
            JSONObject().apply {
                put("model", model.modelId)
                put("max_tokens", 8)
                put("stream", false)
                put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
            }
        } else {
            JSONObject().apply {
                put("model", model.modelId)
                put("max_tokens", 8)
                put("stream", false)
                put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "hi")))
            }
        }

        val req = Request.Builder()
            .url(endpoint)
            .post(minimalPayload.toString().toRequestBody(JSON_MEDIA))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", "dsh-our-free-model-android/1.0")
            .also { applyAuthHeaders(it, channel) }
            .build()

        try {
            probeClient.newCall(req).execute().use { resp ->
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                val health = classifyHttpHealth(resp.code, body)
                val refusal = if (health == ModelHealth.AVAILABLE) "" else {
                    extractErrorMessage(body).ifBlank { "HTTP ${resp.code} ${resp.message}" }
                }
                ProbeResult(
                    compositeId = model.compositeId,
                    health = health,
                    latencyMs = latency,
                    httpStatus = resp.code,
                    refusalReason = refusal
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            ProbeResult(
                compositeId = model.compositeId,
                health = ModelHealth.DEGRADED,
                latencyMs = latency,
                httpStatus = 0,
                refusalReason = e.localizedMessage ?: "Probe connection failed"
            )
        }
    }

    suspend fun executeWithFailover(
        hops: List<RouteHop>,
        turns: List<ChatTurn>,
        settings: DshSettings,
        requestedMaxTokens: Int? = null,
        requestedReasoningEffort: String? = null,
        temperature: Double? = null,
        onHealthObserved: suspend (compositeId: String, health: ModelHealth, latencyMs: Long, httpStatus: Int, refusal: String) -> Unit,
        onDelta: (contentDelta: String, reasoningDelta: String, activeModel: String, activeChannel: String) -> Unit
    ): ExecutionResult = withContext(Dispatchers.IO) {
        if (hops.isEmpty()) {
            return@withContext ExecutionResult(
                success = false,
                content = "",
                reasoningContent = "",
                resolvedModelId = "none",
                resolvedChannelName = "none",
                httpStatus = 503,
                ttftMs = 0L,
                totalDurationMs = 0L,
                promptTokens = 0,
                completionTokens = 0,
                savedTokens = 0,
                tokensPerSec = 0.0,
                failoverCount = 0,
                failoverTrace = "No enabled models available in roster or chain.",
                errorMessage = "No available upstream models. Refresh roster or add an enabled channel."
            )
        }

        val rewritten = PayloadRewriter.rewrite(
            turns = turns,
            settings = settings,
            requestedMaxTokens = requestedMaxTokens,
            requestedReasoningEffort = requestedReasoningEffort
        )
        val estimatedPromptTokens = PayloadRewriter.estimateTokens(
            rewritten.messages.joinToString("\n") { it.content }
        )

        val overallStart = System.currentTimeMillis()
        val traceEntries = mutableListOf<String>()
        var lastError = "All upstream hops failed."
        var lastHttpStatus = 502

        for ((index, hop) in hops.withIndex()) {
            val hopStart = System.currentTimeMillis()
            val isAnthropic = hop.channel.resolvedProtocol() == ChannelProtocol.ANTHROPIC_COMPAT
            val url = buildInferenceUrl(hop.channel.baseUrl, isAnthropic)
            val requestBody = if (isAnthropic) {
                PayloadRewriter.buildAnthropicRequestBody(hop.model.modelId, rewritten, stream = true)
            } else {
                PayloadRewriter.buildOpenAiRequestBody(
                    modelId = hop.model.modelId,
                    rewritten = rewritten,
                    stream = true,
                    temperature = temperature
                )
            }

            val req = Request.Builder()
                .url(url)
                .post(requestBody.toString().toRequestBody(JSON_MEDIA))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream, application/json")
                .header("User-Agent", "dsh-our-free-model-android/1.0")
                .also { applyAuthHeaders(it, hop.channel) }
                .build()

            var emittedAnyToken = false
            var firstTokenMs = 0L
            val contentAccum = StringBuilder()
            val reasoningAccum = StringBuilder()
            var reportedPromptTokens = 0
            var reportedCompletionTokens = 0

            try {
                httpClient.newCall(req).execute().use { response ->
                    lastHttpStatus = response.code
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string().orEmpty()
                        val errMsg = extractErrorMessage(errBody).ifBlank { "HTTP ${response.code}" }
                        val health = classifyHttpHealth(response.code, errBody)
                        val hopLatency = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                        onHealthObserved(hop.model.compositeId, health, hopLatency, response.code, errMsg)
                        traceEntries += "${hop.model.modelId} (${response.code}: ${errMsg.take(64)})"
                        lastError = "${hop.model.modelId}: $errMsg"
                        return@use
                    }

                    val bodyStream = response.body?.byteStream()
                    if (bodyStream == null) {
                        traceEntries += "${hop.model.modelId} (empty body)"
                        lastError = "${hop.model.modelId}: Empty upstream response body"
                        return@use
                    }

                    val reader = BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8))
                    val rawFallbackLines = StringBuilder()
                    var sawSse = false
                    var inThinkTag = false

                    while (true) {
                        val line = reader.readLine() ?: break
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) continue

                        if (trimmed.startsWith("data:")) {
                            sawSse = true
                            val dataPayload = trimmed.removePrefix("data:").trim()
                            if (dataPayload == "[DONE]") break
                            val parsed = parseSsePayload(dataPayload, isAnthropic)
                            if (parsed.error != null && !emittedAnyToken) {
                                val hopLatency = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                                onHealthObserved(hop.model.compositeId, ModelHealth.DEGRADED, hopLatency, 500, parsed.error)
                                traceEntries += "${hop.model.modelId} (stream err: ${parsed.error.take(60)})"
                                lastError = parsed.error
                                break
                            }
                            if (parsed.promptTokens > 0) reportedPromptTokens = parsed.promptTokens
                            if (parsed.completionTokens > 0) reportedCompletionTokens = parsed.completionTokens

                            var cDelta = parsed.contentDelta
                            var rDelta = parsed.reasoningDelta

                            // Handle inline <think>...</think> models gracefully
                            if (cDelta.isNotEmpty() && rDelta.isEmpty()) {
                                val split = splitInlineThinkChunk(cDelta, inThinkTag)
                                cDelta = split.content
                                rDelta = split.reasoning
                                inThinkTag = split.stillInThink
                            }

                            if (cDelta.isNotEmpty() || rDelta.isNotEmpty()) {
                                if (!emittedAnyToken) {
                                    emittedAnyToken = true
                                    firstTokenMs = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                                }
                                contentAccum.append(cDelta)
                                reasoningAccum.append(rDelta)
                                onDelta(cDelta, rDelta, hop.model.modelId, hop.channel.name)
                            }
                        } else if (!trimmed.startsWith("event:") && !trimmed.startsWith(":")) {
                            rawFallbackLines.append(trimmed)
                        }
                    }

                    // Structural fallback: upstream ignored stream=true and returned a single JSON object
                    if (!sawSse && rawFallbackLines.isNotBlank()) {
                        val rawJsonStr = rawFallbackLines.toString()
                        val singleParsed = parseUnaryJsonResponse(rawJsonStr, isAnthropic)
                        if (singleParsed.error != null) {
                            val hopLatency = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                            val health = classifyHttpHealth(response.code, rawJsonStr)
                            onHealthObserved(hop.model.compositeId, health, hopLatency, response.code, singleParsed.error)
                            traceEntries += "${hop.model.modelId} (${singleParsed.error.take(60)})"
                            lastError = singleParsed.error
                            return@use
                        }
                        if (singleParsed.promptTokens > 0) reportedPromptTokens = singleParsed.promptTokens
                        if (singleParsed.completionTokens > 0) reportedCompletionTokens = singleParsed.completionTokens
                        if (singleParsed.contentDelta.isNotEmpty() || singleParsed.reasoningDelta.isNotEmpty()) {
                            emittedAnyToken = true
                            firstTokenMs = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                            contentAccum.append(singleParsed.contentDelta)
                            reasoningAccum.append(singleParsed.reasoningDelta)
                            onDelta(singleParsed.contentDelta, singleParsed.reasoningDelta, hop.model.modelId, hop.channel.name)
                        }
                    }
                }

                if (emittedAnyToken) {
                    val totalDuration = (System.currentTimeMillis() - overallStart).coerceAtLeast(1L)
                    val hopLatency = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                    onHealthObserved(hop.model.compositeId, ModelHealth.AVAILABLE, firstTokenMs.coerceAtLeast(1L), 200, "")

                    val finalPromptToks = if (reportedPromptTokens > 0) reportedPromptTokens else estimatedPromptTokens
                    val finalCompToks = if (reportedCompletionTokens > 0) {
                        reportedCompletionTokens
                    } else {
                        PayloadRewriter.estimateTokens(contentAccum.toString() + reasoningAccum.toString())
                    }
                    val genSeconds = (hopLatency / 1000.0).coerceAtLeast(0.05)
                    val tokPerSec = finalCompToks / genSeconds

                    val traceSummary = if (traceEntries.isEmpty()) {
                        "direct -> ${hop.model.modelId}"
                    } else {
                        traceEntries.joinToString(" -> ") + " -> rescued by ${hop.model.modelId}"
                    }

                    return@withContext ExecutionResult(
                        success = true,
                        content = contentAccum.toString(),
                        reasoningContent = reasoningAccum.toString(),
                        resolvedModelId = hop.model.modelId,
                        resolvedChannelName = hop.channel.name,
                        httpStatus = 200,
                        ttftMs = firstTokenMs,
                        totalDurationMs = totalDuration,
                        promptTokens = finalPromptToks,
                        completionTokens = finalCompToks,
                        savedTokens = rewritten.savedTokensEstimate,
                        tokensPerSec = tokPerSec,
                        failoverCount = index,
                        failoverTrace = traceSummary
                    )
                } else if (traceEntries.size <= index) {
                    traceEntries += "${hop.model.modelId} (no tokens emitted)"
                    lastError = "${hop.model.modelId}: Upstream closed stream without output"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Hop ${hop.model.modelId} failed: ${e.message}")
                val hopLatency = (System.currentTimeMillis() - hopStart).coerceAtLeast(1L)
                if (emittedAnyToken) {
                    // Partial stream already emitted to client — return what we got with error note
                    val totalDuration = (System.currentTimeMillis() - overallStart).coerceAtLeast(1L)
                    val compToks = PayloadRewriter.estimateTokens(contentAccum.toString() + reasoningAccum.toString())
                    return@withContext ExecutionResult(
                        success = false,
                        content = contentAccum.toString(),
                        reasoningContent = reasoningAccum.toString(),
                        resolvedModelId = hop.model.modelId,
                        resolvedChannelName = hop.channel.name,
                        httpStatus = 502,
                        ttftMs = firstTokenMs,
                        totalDurationMs = totalDuration,
                        promptTokens = estimatedPromptTokens,
                        completionTokens = compToks,
                        savedTokens = rewritten.savedTokensEstimate,
                        tokensPerSec = compToks / (hopLatency / 1000.0).coerceAtLeast(0.05),
                        failoverCount = index,
                        failoverTrace = traceEntries.joinToString(" -> "),
                        errorMessage = "Stream interrupted: ${e.localizedMessage}"
                    )
                }
                onHealthObserved(
                    hop.model.compositeId,
                    ModelHealth.DEGRADED,
                    hopLatency,
                    0,
                    e.localizedMessage ?: "Network exception"
                )
                traceEntries += "${hop.model.modelId} (${e.localizedMessage?.take(50) ?: "network error"})"
                lastError = "${hop.model.modelId}: ${e.localizedMessage ?: "Network error"}"
            }
        }

        val totalDuration = (System.currentTimeMillis() - overallStart).coerceAtLeast(1L)
        ExecutionResult(
            success = false,
            content = "",
            reasoningContent = "",
            resolvedModelId = hops.last().model.modelId,
            resolvedChannelName = hops.last().channel.name,
            httpStatus = lastHttpStatus,
            ttftMs = 0L,
            totalDurationMs = totalDuration,
            promptTokens = estimatedPromptTokens,
            completionTokens = 0,
            savedTokens = rewritten.savedTokensEstimate,
            tokensPerSec = 0.0,
            failoverCount = (hops.size - 1).coerceAtLeast(0),
            failoverTrace = traceEntries.joinToString(" -> "),
            errorMessage = lastError
        )
    }

    private fun applyAuthHeaders(builder: Request.Builder, channel: ChannelEntity) {
        val token = channel.apiKey.trim().ifBlank { if (channel.isFreeLane) "public" else "" }
        if (channel.resolvedProtocol() == ChannelProtocol.ANTHROPIC_COMPAT) {
            if (token.isNotEmpty()) {
                builder.header("x-api-key", token)
            }
            builder.header("anthropic-version", "2023-06-01")
        } else {
            if (token.isNotEmpty()) {
                builder.header("Authorization", "Bearer $token")
            }
        }
        if (channel.customHeaders.isNotBlank()) {
            channel.customHeaders.lines().forEach { line ->
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim()
                    val value = line.substring(idx + 1).trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        builder.header(key, value)
                    }
                }
            }
        }
    }

    private fun buildInferenceUrl(rawBaseUrl: String, isAnthropic: Boolean): String {
        val base = rawBaseUrl.trimEnd('/')
        return if (isAnthropic) {
            if (base.endsWith("/messages")) base else "$base/messages"
        } else {
            if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        }
    }

    private fun parseModelsBodyShape(rawBody: String, channel: ChannelEntity): List<ModelEntity> {
        val results = mutableListOf<ModelEntity>()
        val array: JSONArray = when {
            rawBody.startsWith("[") -> JSONArray(rawBody)
            rawBody.startsWith("{") -> {
                val obj = JSONObject(rawBody)
                obj.optJSONArray("data")
                    ?: obj.optJSONArray("models")
                    ?: JSONArray()
            }
            else -> return emptyList()
        }

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optString("id").ifBlank { item.optString("name") }.trim()
            if (id.isEmpty()) continue
            val ownedBy = item.optString("owned_by").ifBlank { item.optString("provider") }
            val lower = id.lowercase()
            val isFree = channel.isFreeLane || lower.contains("free") || lower.endsWith(":free")
            val supportsReasoning = lower.contains("r1") ||
                lower.contains("reason") ||
                lower.contains("think") ||
                lower.contains("kimi") ||
                lower.contains("deepseek") ||
                lower.contains("o3") ||
                lower.contains("o4") ||
                lower.contains("claude") ||
                lower.contains("nemotron") ||
                lower.contains("qwen")
            results += ModelEntity(
                compositeId = "${channel.id}::$id",
                modelId = id,
                channelId = channel.id,
                channelName = channel.name,
                displayName = formatModelDisplayName(id),
                ownedBy = ownedBy,
                isFree = isFree,
                supportsReasoning = supportsReasoning,
                healthStatus = ModelHealth.UNKNOWN.name
            )
        }
        return results
    }

    private fun formatModelDisplayName(id: String): String {
        return id.substringAfterLast('/')
            .replace(":free", " (Free)")
            .replace("-free", " Free")
    }

    private fun classifyHttpHealth(code: Int, body: String): ModelHealth {
        val lower = body.lowercase()
        return when {
            code in 200..299 && !lower.contains("\"error\"") -> ModelHealth.AVAILABLE
            code == 401 || code == 403 || code == 404 || code == 410 ||
                lower.contains("not allowed") ||
                lower.contains("deprecated") ||
                lower.contains("model_not_found") ||
                lower.contains("unsupported model") ||
                lower.contains("access denied") ||
                lower.contains("requires api key") ||
                lower.contains("payment required") ||
                code == 402 -> ModelHealth.WITHDRAWN
            else -> ModelHealth.DEGRADED
        }
    }

    private fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return ""
        return try {
            val obj = JSONObject(body)
            val err = obj.opt("error")
            when (err) {
                is JSONObject -> err.optString("message").ifBlank { err.optString("code") }
                is String -> err
                else -> obj.optString("message").ifBlank { body.take(140) }
            }
        } catch (_: Exception) {
            body.take(140)
        }
    }

    private data class ParsedDelta(
        val contentDelta: String = "",
        val reasoningDelta: String = "",
        val promptTokens: Int = 0,
        val completionTokens: Int = 0,
        val error: String? = null
    )

    private fun parseSsePayload(dataPayload: String, isAnthropic: Boolean): ParsedDelta {
        return try {
            val obj = JSONObject(dataPayload)
            if (obj.has("error") && !obj.isNull("error")) {
                return ParsedDelta(error = extractErrorMessage(dataPayload))
            }
            if (isAnthropic) {
                val type = obj.optString("type")
                when (type) {
                    "content_block_delta" -> {
                        val delta = obj.optJSONObject("delta")
                        val deltaType = delta?.optString("type").orEmpty()
                        if (deltaType == "thinking_delta") {
                            ParsedDelta(reasoningDelta = delta?.optString("thinking").orEmpty())
                        } else {
                            ParsedDelta(contentDelta = delta?.optString("text").orEmpty())
                        }
                    }
                    "message_delta" -> {
                        val usage = obj.optJSONObject("usage")
                        ParsedDelta(completionTokens = usage?.optInt("output_tokens", 0) ?: 0)
                    }
                    "message_start" -> {
                        val usage = obj.optJSONObject("message")?.optJSONObject("usage")
                        ParsedDelta(promptTokens = usage?.optInt("input_tokens", 0) ?: 0)
                    }
                    else -> ParsedDelta()
                }
            } else {
                val usage = obj.optJSONObject("usage")
                val pTok = usage?.optInt("prompt_tokens", 0) ?: 0
                val cTok = usage?.optInt("completion_tokens", 0) ?: 0
                val choices = obj.optJSONArray("choices")
                val first = choices?.optJSONObject(0)
                val delta = first?.optJSONObject("delta") ?: first?.optJSONObject("message")
                val content = delta?.optString("content").orEmpty()
                val reasoning = delta?.optString("reasoning_content").orEmpty()
                    .ifEmpty { delta?.optString("reasoning").orEmpty() }
                ParsedDelta(
                    contentDelta = content,
                    reasoningDelta = reasoning,
                    promptTokens = pTok,
                    completionTokens = cTok
                )
            }
        } catch (_: Exception) {
            ParsedDelta()
        }
    }

    private fun parseUnaryJsonResponse(rawJson: String, isAnthropic: Boolean): ParsedDelta {
        return try {
            val obj = JSONObject(rawJson)
            if (obj.has("error") && !obj.isNull("error")) {
                return ParsedDelta(error = extractErrorMessage(rawJson))
            }
            if (isAnthropic) {
                val contentArr = obj.optJSONArray("content")
                val text = StringBuilder()
                val think = StringBuilder()
                if (contentArr != null) {
                    for (i in 0 until contentArr.length()) {
                        val block = contentArr.optJSONObject(i) ?: continue
                        when (block.optString("type")) {
                            "thinking" -> think.append(block.optString("thinking"))
                            else -> text.append(block.optString("text"))
                        }
                    }
                }
                val usage = obj.optJSONObject("usage")
                ParsedDelta(
                    contentDelta = text.toString(),
                    reasoningDelta = think.toString(),
                    promptTokens = usage?.optInt("input_tokens", 0) ?: 0,
                    completionTokens = usage?.optInt("output_tokens", 0) ?: 0
                )
            } else {
                val usage = obj.optJSONObject("usage")
                val choices = obj.optJSONArray("choices")
                val msg = choices?.optJSONObject(0)?.optJSONObject("message")
                val rawContent = msg?.optString("content").orEmpty()
                val reasoning = msg?.optString("reasoning_content").orEmpty()
                    .ifEmpty { msg?.optString("reasoning").orEmpty() }
                ParsedDelta(
                    contentDelta = rawContent,
                    reasoningDelta = reasoning,
                    promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0,
                    completionTokens = usage?.optInt("completion_tokens", 0) ?: 0
                )
            }
        } catch (e: Exception) {
            ParsedDelta(error = "Malformed upstream response: ${e.localizedMessage}")
        }
    }

    private data class ThinkSplit(val content: String, val reasoning: String, val stillInThink: Boolean)

    private fun splitInlineThinkChunk(chunk: String, currentlyInThink: Boolean): ThinkSplit {
        var inThink = currentlyInThink
        var remaining = chunk
        val contentOut = StringBuilder()
        val reasonOut = StringBuilder()

        while (remaining.isNotEmpty()) {
            if (!inThink) {
                val openIdx = remaining.indexOf("<think>")
                if (openIdx == -1) {
                    contentOut.append(remaining)
                    break
                } else {
                    contentOut.append(remaining.substring(0, openIdx))
                    remaining = remaining.substring(openIdx + 7)
                    inThink = true
                }
            } else {
                val closeIdx = remaining.indexOf("</think>")
                if (closeIdx == -1) {
                    reasonOut.append(remaining)
                    break
                } else {
                    reasonOut.append(remaining.substring(0, closeIdx))
                    remaining = remaining.substring(closeIdx + 8)
                    inThink = false
                }
            }
        }
        return ThinkSplit(contentOut.toString(), reasonOut.toString(), inThink)
    }

    /**
     * Real loopback HTTP test against the on-device LocalForwardServer.
     */
    suspend fun testLocalGatewayEndpoint(url: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val req = Request.Builder().url(url).get().build()
            probeClient.newCall(req).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val modelCount = runCatching {
                        JSONObject(body).optJSONArray("data")?.length()
                    }.getOrNull()
                    val summary = if (modelCount != null) {
                        "HTTP ${resp.code} OK in ${elapsed}ms · $modelCount models exposed"
                    } else {
                        "HTTP ${resp.code} OK in ${elapsed}ms · ${body.take(80)}"
                    }
                    true to summary
                } else {
                    false to "HTTP ${resp.code} in ${elapsed}ms: ${body.take(100)}"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Connection refused")
        }
    }
}
