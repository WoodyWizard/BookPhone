package com.bookphone.app.data.prefs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AiProviderPreset(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String>
) {
    OPENCODE_GO(
        displayName = "OpenCode Go",
        defaultBaseUrl = "https://opencode.ai/zen/go/v1",
        defaultModel = "deepseek-v4.1-flash",
        suggestedModels = listOf("deepseek-v4.1-flash", "deepseek-v4-pro")
    ),
    OPENCODE_ZEN(
        displayName = "OpenCode Zen",
        defaultBaseUrl = "https://opencode.ai/zen/v1",
        defaultModel = "deepseek-v4.1-flash",
        suggestedModels = listOf("deepseek-v4.1-flash", "deepseek-v4-pro")
    ),
    DEEPSEEK(
        displayName = "DeepSeek API",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-flash",
        suggestedModels = listOf("deepseek-flash", "deepseek-v4-pro", "deepseek-chat")
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-5-mini",
        suggestedModels = listOf("gpt-6-luna", "gpt-5-nano", "gpt-5-mini", "gpt-4o-mini")
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "deepseek/deepseek-v4.1-flash",
        suggestedModels = listOf("deepseek/deepseek-v4.1-flash", "anthropic/claude-haiku-5.5")
    ),
    CUSTOM(
        displayName = "Custom API",
        defaultBaseUrl = "https://opencode.ai/zen/go/v1",
        defaultModel = "deepseek-v4.1-flash",
        suggestedModels = emptyList()
    )
}

enum class BookTranslationStyle(
    val label: String,
    val subtitle: String,
    val promptInstruction: String
) {
    LITERARY(
        label = "Literary",
        subtitle = "Natural, rich literary English preserving the author's voice",
        promptInstruction = "Translate into natural, idiomatic literary English that faithfully preserves the author's tone, rhythm, metaphors, and character voices."
    ),
    NATURAL_B2(
        label = "Natural (B2)",
        subtitle = "Clear modern English without archaic phrasing",
        promptInstruction = "Translate into clear, natural, modern upper-intermediate (B2) English. Preserve the full plot, emotions, and dialogue nuances, avoiding archaic or overly obscure vocabulary."
    ),
    CLEAR_B1(
        label = "Easy (B1)",
        subtitle = "Accessible vocabulary for smooth reading without constant lookups",
        promptInstruction = "Translate into smooth, readable intermediate (B1) English with natural phrasing and accessible vocabulary, keeping every event, dialogue, and meaning intact without summarizing."
    ),
    ADAPTIVE_RAMP(
        label = "Adaptive B1 -> C1",
        subtitle = "Starts approachable in Ch. 1, smoothly deepens to rich literary English by the end",
        promptInstruction = "Adapt vocabulary and syntax smoothly along the reader's progression through the book."
    )
}

data class AiTranslatorConfig(
    val preset: AiProviderPreset = AiProviderPreset.OPENCODE_GO,
    val baseUrl: String = AiProviderPreset.OPENCODE_GO.defaultBaseUrl,
    val apiKey: String = "",
    val modelId: String = AiProviderPreset.OPENCODE_GO.defaultModel,
    val style: BookTranslationStyle = BookTranslationStyle.LITERARY,
    val fetchedModels: List<String> = emptyList()
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank()
}

class AiConfigPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("bookphone_ai_prefs", Context.MODE_PRIVATE)
    private val _config = MutableStateFlow(load())
    val config: StateFlow<AiTranslatorConfig> = _config.asStateFlow()

    private fun load(): AiTranslatorConfig {
        val preset = prefs.getString("ai_preset", AiProviderPreset.OPENCODE_GO.name)
            ?.let { runCatching { AiProviderPreset.valueOf(it) }.getOrNull() }
            ?: AiProviderPreset.OPENCODE_GO
        val style = prefs.getString("ai_style", BookTranslationStyle.LITERARY.name)
            ?.let { runCatching { BookTranslationStyle.valueOf(it) }.getOrNull() }
            ?: BookTranslationStyle.LITERARY
        val fetchedRaw = prefs.getString("ai_fetched_models", "").orEmpty()
        val fetched = fetchedRaw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

        return AiTranslatorConfig(
            preset = preset,
            baseUrl = prefs.getString("ai_base_url", preset.defaultBaseUrl).orEmpty()
                .ifBlank { preset.defaultBaseUrl },
            apiKey = prefs.getString("ai_api_key", "").orEmpty(),
            modelId = prefs.getString("ai_model_id", preset.defaultModel).orEmpty()
                .ifBlank { preset.defaultModel },
            style = style,
            fetchedModels = fetched
        )
    }

    fun selectPreset(preset: AiProviderPreset) {
        update { cur ->
            cur.copy(
                preset = preset,
                baseUrl = if (preset == AiProviderPreset.CUSTOM) cur.baseUrl else preset.defaultBaseUrl,
                modelId = if (preset == AiProviderPreset.CUSTOM) cur.modelId else preset.defaultModel,
                fetchedModels = emptyList()
            )
        }
    }

    fun update(transform: (AiTranslatorConfig) -> AiTranslatorConfig) {
        val next = transform(_config.value)
        _config.value = next
        prefs.edit()
            .putString("ai_preset", next.preset.name)
            .putString("ai_base_url", next.baseUrl.trim())
            .putString("ai_api_key", next.apiKey.trim())
            .putString("ai_model_id", next.modelId.trim())
            .putString("ai_style", next.style.name)
            .putString("ai_fetched_models", next.fetchedModels.joinToString("\n"))
            .apply()
    }
}
