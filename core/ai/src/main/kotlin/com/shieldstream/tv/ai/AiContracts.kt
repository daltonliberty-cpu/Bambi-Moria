package com.shieldstream.tv.ai

/**
 * Shared contracts for D+ AI. This module deliberately has no Android, provider,
 * catalogue or credential dependencies so AI can evolve without coupling to playback.
 */
enum class AiIntent {
    SEARCH,
    RECOMMEND,
    CONTINUE_WATCHING,
    HELP,
    UNKNOWN,
}

enum class AiMediaType {
    MOVIE,
    SERIES,
    LIVE_TV,
    ANY,
}

enum class AiResolution {
    SD,
    HD,
    FULL_HD,
    UHD_4K,
}

data class AiQueryConstraints(
    val genres: List<String> = emptyList(),
    val language: String? = null,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val maxRuntimeMinutes: Int? = null,
    val resolution: AiResolution? = null,
)

data class AiQueryInterpretation(
    val originalQuery: String,
    val searchText: String,
    val intent: AiIntent,
    val mediaType: AiMediaType,
    val constraints: AiQueryConstraints = AiQueryConstraints(),
    /** 0..1; heuristic confidence is not a probability. */
    val confidence: Float,
    /** True when a remote language model is needed to understand the request reliably. */
    val requiresRemoteModel: Boolean = false,
)

data class AiPromptRequest(
    val prompt: String,
    val localeTag: String,
    val context: Map<String, String> = emptyMap(),
)

data class AiPromptResponse(
    val text: String,
    val provider: String,
    val model: String? = null,
)

/** Provider adapter contract. Implementations must keep credentials outside the APK. */
interface AiProvider {
    val id: String
    suspend fun complete(request: AiPromptRequest): AiPromptResponse
}

/** Entry point used by app features; a missing provider must never disable D+. */
interface AiAssistant {
    suspend fun answer(request: AiPromptRequest): Result<AiPromptResponse>
}
