package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dshSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dsh_free_settings"
)

data class DshSettings(
    val gatewayPort: Int = 18789,
    val bindLan: Boolean = false,
    val autoStartGateway: Boolean = true,
    val reasoningEffort: ReasoningEffort = ReasoningEffort.MEDIUM,
    val enforceHardBudget: Boolean = true,
    val customMaxOutputTokens: Int = 4096,
    val compactToolOutputs: Boolean = true,
    val toolOutputMaxChars: Int = 2400,
    val compactWhitespace: Boolean = true,
    val slidingHistoryTurns: Int = 24,
    val darkTheme: Boolean = true,
    val selectedTargetId: String = "chain:free-auto",
    val systemPrompt: String = "You are a concise, high-signal technical assistant running inside DeepSeek Harness (dsh-our-free-model)."
) {
    fun effectiveTokenCeiling(): Int {
        return if (enforceHardBudget) {
            minOf(reasoningEffort.defaultBudgetTokens, customMaxOutputTokens.coerceAtLeast(256))
        } else {
            customMaxOutputTokens.coerceAtLeast(256)
        }
    }
}

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val GATEWAY_PORT = intPreferencesKey("gateway_port")
        val BIND_LAN = booleanPreferencesKey("bind_lan")
        val AUTO_START_GATEWAY = booleanPreferencesKey("auto_start_gateway")
        val REASONING_EFFORT = stringPreferencesKey("reasoning_effort")
        val ENFORCE_HARD_BUDGET = booleanPreferencesKey("enforce_hard_budget")
        val CUSTOM_MAX_TOKENS = intPreferencesKey("custom_max_tokens")
        val COMPACT_TOOL_OUTPUTS = booleanPreferencesKey("compact_tool_outputs")
        val TOOL_OUTPUT_MAX_CHARS = intPreferencesKey("tool_output_max_chars")
        val COMPACT_WHITESPACE = booleanPreferencesKey("compact_whitespace")
        val SLIDING_HISTORY_TURNS = intPreferencesKey("sliding_history_turns")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val SELECTED_TARGET_ID = stringPreferencesKey("selected_target_id")
        val SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
    }

    val settingsFlow: Flow<DshSettings> = context.dshSettingsDataStore.data.map { prefs ->
        val effort = ReasoningEffort.fromString(prefs[Keys.REASONING_EFFORT])
        DshSettings(
            gatewayPort = prefs[Keys.GATEWAY_PORT] ?: 18789,
            bindLan = prefs[Keys.BIND_LAN] ?: false,
            autoStartGateway = prefs[Keys.AUTO_START_GATEWAY] ?: true,
            reasoningEffort = effort,
            enforceHardBudget = prefs[Keys.ENFORCE_HARD_BUDGET] ?: true,
            customMaxOutputTokens = prefs[Keys.CUSTOM_MAX_TOKENS] ?: effort.defaultBudgetTokens,
            compactToolOutputs = prefs[Keys.COMPACT_TOOL_OUTPUTS] ?: true,
            toolOutputMaxChars = prefs[Keys.TOOL_OUTPUT_MAX_CHARS] ?: 2400,
            compactWhitespace = prefs[Keys.COMPACT_WHITESPACE] ?: true,
            slidingHistoryTurns = prefs[Keys.SLIDING_HISTORY_TURNS] ?: 24,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            selectedTargetId = prefs[Keys.SELECTED_TARGET_ID] ?: "chain:free-auto",
            systemPrompt = prefs[Keys.SYSTEM_PROMPT]
                ?: "You are a concise, high-signal technical assistant running inside DeepSeek Harness (dsh-our-free-model)."
        )
    }

    suspend fun updateGatewayPort(port: Int) {
        context.dshSettingsDataStore.edit { it[Keys.GATEWAY_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun updateBindLan(bindLan: Boolean) {
        context.dshSettingsDataStore.edit { it[Keys.BIND_LAN] = bindLan }
    }

    suspend fun updateAutoStartGateway(autoStart: Boolean) {
        context.dshSettingsDataStore.edit { it[Keys.AUTO_START_GATEWAY] = autoStart }
    }

    suspend fun updateReasoningEffort(effort: ReasoningEffort) {
        context.dshSettingsDataStore.edit {
            it[Keys.REASONING_EFFORT] = effort.name
            it[Keys.CUSTOM_MAX_TOKENS] = effort.defaultBudgetTokens
        }
    }

    suspend fun updateEnforceHardBudget(enforce: Boolean) {
        context.dshSettingsDataStore.edit { it[Keys.ENFORCE_HARD_BUDGET] = enforce }
    }

    suspend fun updateCustomMaxOutputTokens(tokens: Int) {
        context.dshSettingsDataStore.edit {
            it[Keys.CUSTOM_MAX_TOKENS] = tokens.coerceIn(256, 32768)
        }
    }

    suspend fun updateCompactToolOutputs(enabled: Boolean) {
        context.dshSettingsDataStore.edit { it[Keys.COMPACT_TOOL_OUTPUTS] = enabled }
    }

    suspend fun updateToolOutputMaxChars(chars: Int) {
        context.dshSettingsDataStore.edit {
            it[Keys.TOOL_OUTPUT_MAX_CHARS] = chars.coerceIn(400, 12000)
        }
    }

    suspend fun updateCompactWhitespace(enabled: Boolean) {
        context.dshSettingsDataStore.edit { it[Keys.COMPACT_WHITESPACE] = enabled }
    }

    suspend fun updateSlidingHistoryTurns(turns: Int) {
        context.dshSettingsDataStore.edit { it[Keys.SLIDING_HISTORY_TURNS] = turns.coerceIn(0, 100) }
    }

    suspend fun updateDarkTheme(dark: Boolean) {
        context.dshSettingsDataStore.edit { it[Keys.DARK_THEME] = dark }
    }

    suspend fun updateSelectedTargetId(targetId: String) {
        context.dshSettingsDataStore.edit { it[Keys.SELECTED_TARGET_ID] = targetId }
    }
}
