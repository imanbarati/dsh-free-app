package com.example

import com.example.data.local.DshSettings
import com.example.data.local.FallbackChainEntity
import com.example.data.local.ModelEntity
import com.example.data.local.ModelHealth
import com.example.data.local.ReasoningEffort
import com.example.engine.ChatTurn
import com.example.engine.ExecutionResult
import com.example.engine.LocalForwardServer
import com.example.engine.LocalGatewayHandler
import com.example.engine.PayloadRewriter
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DshEngineUnitTest {

    @Test
    fun payloadRewriterCompactsToolDiffAndEnforcesHardReasoningBudget() {
        val hugeDiff = buildString {
            appendLine("<tool_result>")
            appendLine("diff --git a/a.kt b/a.kt")
            repeat(120) { i ->
                appendLine("   // repeated verbose diff context line number $i with extra padding text")
            }
            appendLine("</tool_result>")
        }
        val settings = DshSettings(
            reasoningEffort = ReasoningEffort.LOW,
            enforceHardBudget = true,
            customMaxOutputTokens = 4096,
            compactToolOutputs = true,
            toolOutputMaxChars = 600,
            compactWhitespace = true,
            slidingHistoryTurns = 4
        )
        val turns = listOf(
            ChatTurn("system", "System prompt\n\n\n\nwith blank lines   "),
            ChatTurn("user", "old turn 1"),
            ChatTurn("assistant", "old reply 1"),
            ChatTurn("user", "old turn 2"),
            ChatTurn("assistant", "old reply 2"),
            ChatTurn("tool", hugeDiff),
            ChatTurn("user", "summarize")
        )

        val rewritten = PayloadRewriter.rewrite(
            turns = turns,
            settings = settings,
            requestedMaxTokens = 8192
        )

        assertTrue("Expected saved tokens > 100", rewritten.savedTokensEstimate > 100)
        assertEquals(1024, rewritten.enforcedMaxTokens)
        assertEquals("low", rewritten.reasoningEffortApi)
        assertTrue(rewritten.messages.any { it.content.contains("[dsh-compact:") })
        assertEquals(5, rewritten.messages.size) // 1 system + 4 newest turns
    }

    @Test
    fun localForwardServerHandlesOpenAiAndAnthropicRoutes() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val server = LocalForwardServer(
            object : LocalGatewayHandler {
                override suspend fun getExposedModels(): Pair<List<ModelEntity>, List<FallbackChainEntity>> {
                    return listOf(
                        ModelEntity(
                            compositeId = "zen::deepseek-free",
                            modelId = "deepseek-free",
                            channelId = "zen",
                            channelName = "OpenCode Zen",
                            displayName = "DeepSeek Free",
                            healthStatus = ModelHealth.AVAILABLE.name
                        ),
                        ModelEntity(
                            compositeId = "zen::refused-model",
                            modelId = "refused-model",
                            channelId = "zen",
                            channelName = "OpenCode Zen",
                            displayName = "Refused",
                            healthStatus = ModelHealth.WITHDRAWN.name
                        )
                    ) to listOf(
                        FallbackChainEntity(
                            id = "free-auto",
                            name = "free-auto",
                            description = "default",
                            modelCompositeIdsCsv = "zen::deepseek-free"
                        )
                    )
                }

                override suspend fun executeProxiedInference(
                    source: String,
                    requestedModel: String,
                    turns: List<ChatTurn>,
                    maxTokens: Int?,
                    reasoningEffort: String?,
                    temperature: Double?,
                    onDelta: (String, String) -> Unit
                ): ExecutionResult {
                    onDelta("hello from $source", "")
                    return ExecutionResult(
                        success = true,
                        content = "hello from $source",
                        reasoningContent = "",
                        resolvedModelId = "deepseek-free",
                        resolvedChannelName = "OpenCode Zen",
                        httpStatus = 200,
                        ttftMs = 45,
                        totalDurationMs = 90,
                        promptTokens = 10,
                        completionTokens = 5,
                        savedTokens = 0,
                        tokensPerSec = 55.0,
                        failoverCount = 0,
                        failoverTrace = "direct"
                    )
                }
            }
        )

        server.start(port, bindLan = false)
        try {
            val client = OkHttpClient()
            val jsonMedia = "application/json".toMediaType()

            // 1. /v1/models excludes WITHDRAWN models and exposes chain/free-auto
            client.newCall(Request.Builder().url("http://127.0.0.1:$port/v1/models").get().build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                assertEquals(200, resp.code)
                val dataArr = org.json.JSONObject(body).getJSONArray("data")
                val ids = (0 until dataArr.length()).map { dataArr.getJSONObject(it).getString("id") }
                assertTrue(ids.contains("deepseek-free"))
                assertTrue(ids.contains("chain/free-auto"))
                assertTrue(!ids.contains("refused-model"))
            }

            // 2. /v1/chat/completions
            val chatReq = Request.Builder()
                .url("http://127.0.0.1:$port/v1/chat/completions")
                .post("""{"model":"chain/free-auto","messages":[{"role":"user","content":"ping"}]}""".toRequestBody(jsonMedia))
                .build()
            client.newCall(chatReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                assertEquals(200, resp.code)
                assertTrue(body.contains("hello from PROXY_OPENAI"))
            }

            // 3. /v1/messages (Anthropic)
            val anthropicReq = Request.Builder()
                .url("http://127.0.0.1:$port/v1/messages")
                .post("""{"model":"chain/free-auto","max_tokens":64,"messages":[{"role":"user","content":"ping"}]}""".toRequestBody(jsonMedia))
                .build()
            client.newCall(anthropicReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                assertEquals(200, resp.code)
                assertTrue(body.contains("hello from PROXY_ANTHROPIC"))
            }
        } finally {
            server.stop()
        }
    }
}
