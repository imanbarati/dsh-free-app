package com.example.engine

import android.util.Log
import com.example.data.local.FallbackChainEntity
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "LocalForwardServer"

data class GatewayServerState(
    val isRunning: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 18789,
    val startedAtMs: Long = 0L,
    val requestsServed: Int = 0,
    val lastRequestSummary: String = "Idle",
    val lastError: String? = null
) {
    val baseUrl: String get() = "http://${if (host == "0.0.0.0") "127.0.0.1" else host}:$port/v1"
}

interface LocalGatewayHandler {
    suspend fun getExposedModels(): Pair<List<ModelEntity>, List<FallbackChainEntity>>
    suspend fun executeProxiedInference(
        source: String,
        requestedModel: String,
        turns: List<ChatTurn>,
        maxTokens: Int?,
        reasoningEffort: String?,
        temperature: Double?,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): ExecutionResult
}

/**
 * Pure-Kotlin on-device HTTP/1.1 forward gateway implementing OpenAI (/v1/models,
 * /v1/chat/completions, /v1/responses) and Anthropic (/v1/messages) routes over loopback/LAN.
 */
class LocalForwardServer(
    private val handler: LocalGatewayHandler
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var acceptJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private val requestCounter = AtomicInteger(0)

    private val _state = MutableStateFlow(GatewayServerState())
    val state: StateFlow<GatewayServerState> = _state.asStateFlow()

    @Synchronized
    fun start(port: Int, bindLan: Boolean) {
        stop()
        val bindHost = if (bindLan) "0.0.0.0" else "127.0.0.1"
        try {
            val socket = ServerSocket(port, 50, InetAddress.getByName(bindHost))
            serverSocket = socket
            _state.value = GatewayServerState(
                isRunning = true,
                host = bindHost,
                port = port,
                startedAtMs = System.currentTimeMillis(),
                requestsServed = requestCounter.get(),
                lastRequestSummary = "Listening on $bindHost:$port",
                lastError = null
            )
            acceptJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        launch { handleConnection(client) }
                    } catch (e: Exception) {
                        if (!socket.isClosed) {
                            Log.w(TAG, "Accept error: ${e.message}")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to bind local gateway on $bindHost:$port", e)
            _state.value = _state.value.copy(
                isRunning = false,
                host = bindHost,
                port = port,
                lastError = e.localizedMessage ?: "Failed to bind port $port"
            )
        }
    }

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(
            isRunning = false,
            lastRequestSummary = "Stopped"
        )
    }

    private suspend fun handleConnection(socket: Socket) {
        socket.use { conn ->
            conn.soTimeout = 30_000
            val input = BufferedInputStream(conn.getInputStream())
            val output = conn.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 4_000_000) ?: 0
            val bodyBytes = ByteArray(contentLength)
            var readTotal = 0
            while (readTotal < contentLength) {
                val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
                if (n <= 0) break
                readTotal += n
            }
            val bodyString = String(bodyBytes, 0, readTotal, Charsets.UTF_8)

            val count = requestCounter.incrementAndGet()
            _state.value = _state.value.copy(
                requestsServed = count,
                lastRequestSummary = "$method $rawPath"
            )

            if (method == "OPTIONS") {
                writeJsonResponse(output, 204, "")
                return
            }

            try {
                when {
                    method == "GET" && (rawPath == "/health" || rawPath == "/v1/health") -> {
                        val (models, chains) = handler.getExposedModels()
                        val activeCount = models.count { it.resolvedHealth() != ModelHealth.WITHDRAWN }
                        val payload = JSONObject().apply {
                            put("status", "ok")
                            put("service", "dsh-our-free-model-android")
                            put("active_models", activeCount)
                            put("fallback_chains", chains.size)
                            put("requests_served", count)
                        }
                        writeJsonResponse(output, 200, payload.toString())
                    }

                    method == "GET" && (rawPath == "/v1/models" || rawPath == "/models") -> {
                        val (models, chains) = handler.getExposedModels()
                        val data = JSONArray()
                        val nowSec = System.currentTimeMillis() / 1000L

                        chains.filter { it.enabled }.forEach { chain ->
                            data.put(
                                JSONObject().apply {
                                    put("id", "chain/${chain.name}")
                                    put("object", "model")
                                    put("created", nowSec)
                                    put("owned_by", "dsh-fallback-chain")
                                }
                            )
                        }
                        models.filter { it.resolvedHealth() != ModelHealth.WITHDRAWN }.forEach { model ->
                            data.put(
                                JSONObject().apply {
                                    put("id", model.modelId)
                                    put("object", "model")
                                    put("created", nowSec)
                                    put("owned_by", model.channelName)
                                }
                            )
                        }
                        val resp = JSONObject().apply {
                            put("object", "list")
                            put("data", data)
                        }
                        writeJsonResponse(output, 200, resp.toString())
                    }

                    method == "POST" && (rawPath == "/v1/chat/completions" || rawPath == "/chat/completions") -> {
                        handleOpenAiChatCompletions(bodyString, output)
                    }

                    method == "POST" && (rawPath == "/v1/responses" || rawPath == "/responses") -> {
                        handleOpenAiResponses(bodyString, output)
                    }

                    method == "POST" && (rawPath == "/v1/messages" || rawPath == "/messages") -> {
                        handleAnthropicMessages(bodyString, output)
                    }

                    else -> {
                        val err = JSONObject().put(
                            "error",
                            JSONObject().put("message", "Unknown route: $method $rawPath").put("type", "invalid_request_error")
                        )
                        writeJsonResponse(output, 404, err.toString())
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling $method $rawPath", e)
                val safeMsg = (e.localizedMessage ?: "Internal gateway error").replace("\"", "'")
                runCatching {
                    writeJsonResponse(output, 500, """{"error":{"message":"$safeMsg"}}""")
                }
            }
        }
    }

    private suspend fun handleOpenAiChatCompletions(bodyString: String, output: OutputStream) {
        val json = runCatching { JSONObject(bodyString) }.getOrNull()
        if (json == null) {
            writeJsonResponse(output, 400, """{"error":{"message":"Invalid JSON payload"}}""")
            return
        }
        val requestedModel = json.optString("model").ifBlank { "chain/free-auto" }
        val stream = json.optBoolean("stream", false)
        val maxTokens = json.optInt("max_tokens", 0).takeIf { it > 0 }
            ?: json.optInt("max_completion_tokens", 0).takeIf { it > 0 }
        val reasoningEffort = json.optString("reasoning_effort").takeIf { it.isNotBlank() }
        val temp = if (json.has("temperature")) json.optDouble("temperature") else null

        val turns = parseOpenAiMessages(json.optJSONArray("messages"))
        val completionId = "chatcmpl-${UUID.randomUUID().toString().take(12)}"
        val created = System.currentTimeMillis() / 1000L

        if (stream) {
            writeSseHeaders(output)
            val result = handler.executeProxiedInference(
                source = "PROXY_OPENAI",
                requestedModel = requestedModel,
                turns = turns,
                maxTokens = maxTokens,
                reasoningEffort = reasoningEffort,
                temperature = temp,
                onDelta = { cDelta, rDelta ->
                    val deltaObj = JSONObject().apply {
                        if (cDelta.isNotEmpty()) put("content", cDelta)
                        if (rDelta.isNotEmpty()) put("reasoning_content", rDelta)
                    }
                    val chunk = JSONObject().apply {
                        put("id", completionId)
                        put("object", "chat.completion.chunk")
                        put("created", created)
                        put("model", requestedModel)
                        put(
                            "choices",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("index", 0)
                                    put("delta", deltaObj)
                                    put("finish_reason", JSONObject.NULL)
                                }
                            )
                        )
                    }
                    writeSseEvent(output, chunk.toString())
                }
            )
            if (result.success) {
                val finalChunk = JSONObject().apply {
                    put("id", completionId)
                    put("object", "chat.completion.chunk")
                    put("created", created)
                    put("model", result.resolvedModelId)
                    put(
                        "choices",
                        JSONArray().put(
                            JSONObject().apply {
                                put("index", 0)
                                put("delta", JSONObject())
                                put("finish_reason", "stop")
                            }
                        )
                    )
                }
                writeSseEvent(output, finalChunk.toString())
            } else {
                val errChunk = JSONObject().put(
                    "error",
                    JSONObject().put("message", result.errorMessage)
                )
                writeSseEvent(output, errChunk.toString())
            }
            writeSseEvent(output, "[DONE]")
        } else {
            val result = handler.executeProxiedInference(
                source = "PROXY_OPENAI",
                requestedModel = requestedModel,
                turns = turns,
                maxTokens = maxTokens,
                reasoningEffort = reasoningEffort,
                temperature = temp,
                onDelta = { _, _ -> }
            )
            if (!result.success) {
                val err = JSONObject().put(
                    "error",
                    JSONObject().put("message", result.errorMessage).put("type", "upstream_error")
                )
                writeJsonResponse(output, result.httpStatus.takeIf { it in 400..599 } ?: 502, err.toString())
                return
            }
            val msgObj = JSONObject().apply {
                put("role", "assistant")
                put("content", result.content)
                if (result.reasoningContent.isNotBlank()) {
                    put("reasoning_content", result.reasoningContent)
                }
            }
            val resp = JSONObject().apply {
                put("id", completionId)
                put("object", "chat.completion")
                put("created", created)
                put("model", result.resolvedModelId)
                put(
                    "choices",
                    JSONArray().put(
                        JSONObject().apply {
                            put("index", 0)
                            put("message", msgObj)
                            put("finish_reason", "stop")
                        }
                    )
                )
                put(
                    "usage",
                    JSONObject().apply {
                        put("prompt_tokens", result.promptTokens)
                        put("completion_tokens", result.completionTokens)
                        put("total_tokens", result.promptTokens + result.completionTokens)
                    }
                )
            }
            writeJsonResponse(output, 200, resp.toString())
        }
    }

    private suspend fun handleOpenAiResponses(bodyString: String, output: OutputStream) {
        val json = runCatching { JSONObject(bodyString) }.getOrNull()
        if (json == null) {
            writeJsonResponse(output, 400, """{"error":{"message":"Invalid JSON payload"}}""")
            return
        }
        val requestedModel = json.optString("model").ifBlank { "chain/free-auto" }
        val maxTokens = json.optInt("max_output_tokens", 0).takeIf { it > 0 }
        val instructions = json.optString("instructions")
        val turns = mutableListOf<ChatTurn>()
        if (instructions.isNotBlank()) {
            turns += ChatTurn("system", instructions)
        }
        val inputVal = json.opt("input")
        when (inputVal) {
            is String -> turns += ChatTurn("user", inputVal)
            is JSONArray -> turns += parseOpenAiMessages(inputVal)
            else -> Unit
        }
        val result = handler.executeProxiedInference(
            source = "PROXY_RESPONSES",
            requestedModel = requestedModel,
            turns = turns,
            maxTokens = maxTokens,
            reasoningEffort = json.optJSONObject("reasoning")?.optString("effort"),
            temperature = null,
            onDelta = { _, _ -> }
        )
        if (!result.success) {
            val err = JSONObject().put("error", JSONObject().put("message", result.errorMessage))
            writeJsonResponse(output, result.httpStatus.takeIf { it in 400..599 } ?: 502, err.toString())
            return
        }
        val resp = JSONObject().apply {
            put("id", "resp_${UUID.randomUUID().toString().take(12)}")
            put("object", "response")
            put("status", "completed")
            put("model", result.resolvedModelId)
            put("output_text", result.content)
            put(
                "output",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "message")
                        put("role", "assistant")
                        put(
                            "content",
                            JSONArray().put(
                                JSONObject().put("type", "output_text").put("text", result.content)
                            )
                        )
                    }
                )
            )
            put(
                "usage",
                JSONObject().apply {
                    put("input_tokens", result.promptTokens)
                    put("output_tokens", result.completionTokens)
                    put("total_tokens", result.promptTokens + result.completionTokens)
                }
            )
        }
        writeJsonResponse(output, 200, resp.toString())
    }

    private suspend fun handleAnthropicMessages(bodyString: String, output: OutputStream) {
        val json = runCatching { JSONObject(bodyString) }.getOrNull()
        if (json == null) {
            writeJsonResponse(output, 400, """{"type":"error","error":{"type":"invalid_request_error","message":"Invalid JSON"}}""")
            return
        }
        val requestedModel = json.optString("model").ifBlank { "chain/free-auto" }
        val maxTokens = json.optInt("max_tokens", 0).takeIf { it > 0 }
        val stream = json.optBoolean("stream", false)
        val turns = mutableListOf<ChatTurn>()
        val systemText = json.optString("system")
        if (systemText.isNotBlank()) {
            turns += ChatTurn("system", systemText)
        }
        turns += parseOpenAiMessages(json.optJSONArray("messages"))

        val msgId = "msg_${UUID.randomUUID().toString().take(12)}"
        if (stream) {
            writeSseHeaders(output)
            val startEvt = JSONObject().apply {
                put("type", "message_start")
                put(
                    "message",
                    JSONObject().apply {
                        put("id", msgId)
                        put("type", "message")
                        put("role", "assistant")
                        put("model", requestedModel)
                        put("content", JSONArray())
                    }
                )
            }
            writeNamedSseEvent(output, "message_start", startEvt.toString())
            writeNamedSseEvent(
                output,
                "content_block_start",
                """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}"""
            )
            val result = handler.executeProxiedInference(
                source = "PROXY_ANTHROPIC",
                requestedModel = requestedModel,
                turns = turns,
                maxTokens = maxTokens,
                reasoningEffort = null,
                temperature = null,
                onDelta = { cDelta, _ ->
                    if (cDelta.isNotEmpty()) {
                        val deltaEvt = JSONObject().apply {
                            put("type", "content_block_delta")
                            put("index", 0)
                            put("delta", JSONObject().put("type", "text_delta").put("text", cDelta))
                        }
                        writeNamedSseEvent(output, "content_block_delta", deltaEvt.toString())
                    }
                }
            )
            writeNamedSseEvent(output, "content_block_stop", """{"type":"content_block_stop","index":0}""")
            val stopEvt = JSONObject().apply {
                put("type", "message_delta")
                put("delta", JSONObject().put("stop_reason", if (result.success) "end_turn" else "error"))
                put("usage", JSONObject().put("output_tokens", result.completionTokens))
            }
            writeNamedSseEvent(output, "message_delta", stopEvt.toString())
            writeNamedSseEvent(output, "message_stop", """{"type":"message_stop"}""")
        } else {
            val result = handler.executeProxiedInference(
                source = "PROXY_ANTHROPIC",
                requestedModel = requestedModel,
                turns = turns,
                maxTokens = maxTokens,
                reasoningEffort = null,
                temperature = null,
                onDelta = { _, _ -> }
            )
            if (!result.success) {
                val err = JSONObject().apply {
                    put("type", "error")
                    put("error", JSONObject().put("type", "api_error").put("message", result.errorMessage))
                }
                writeJsonResponse(output, result.httpStatus.takeIf { it in 400..599 } ?: 502, err.toString())
                return
            }
            val blocks = JSONArray()
            if (result.reasoningContent.isNotBlank()) {
                blocks.put(JSONObject().put("type", "thinking").put("thinking", result.reasoningContent))
            }
            blocks.put(JSONObject().put("type", "text").put("text", result.content))
            val resp = JSONObject().apply {
                put("id", msgId)
                put("type", "message")
                put("role", "assistant")
                put("model", result.resolvedModelId)
                put("content", blocks)
                put("stop_reason", "end_turn")
                put(
                    "usage",
                    JSONObject().apply {
                        put("input_tokens", result.promptTokens)
                        put("output_tokens", result.completionTokens)
                    }
                )
            }
            writeJsonResponse(output, 200, resp.toString())
        }
    }

    private fun parseOpenAiMessages(arr: JSONArray?): List<ChatTurn> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ChatTurn>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val role = obj.optString("role", "user")
            val contentAny = obj.opt("content")
            val contentText = when (contentAny) {
                is String -> contentAny
                is JSONArray -> {
                    val sb = StringBuilder()
                    for (j in 0 until contentAny.length()) {
                        val part = contentAny.optJSONObject(j)
                        if (part != null) {
                            val t = part.optString("text").ifBlank { part.optString("content") }
                            if (t.isNotBlank()) {
                                if (sb.isNotEmpty()) sb.append("\n")
                                sb.append(t)
                            }
                        }
                    }
                    sb.toString()
                }
                else -> ""
            }
            if (contentText.isNotBlank()) {
                out += ChatTurn(role, contentText)
            }
        }
        return out
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun writeJsonResponse(output: OutputStream, status: Int, body: String) {
        val reason = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (bodyBytes.isNotEmpty()) {
            output.write(bodyBytes)
        }
        output.flush()
    }

    private fun writeSseHeaders(output: OutputStream) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/event-stream; charset=utf-8\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun writeSseEvent(output: OutputStream, data: String) {
        runCatching {
            output.write("data: $data\n\n".toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }

    private fun writeNamedSseEvent(output: OutputStream, event: String, data: String) {
        runCatching {
            output.write("event: $event\ndata: $data\n\n".toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }
}
