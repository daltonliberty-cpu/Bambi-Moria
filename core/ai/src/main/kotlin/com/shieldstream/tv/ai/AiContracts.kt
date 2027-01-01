package com.shieldstream.tv.ai

enum class AiIntent { SEARCH, RECOMMEND, CONTINUE_WATCHING, HELP, UNKNOWN }
enum class AiMediaType { MOVIE, SERIES, LIVE_TV, ANY }
enum class AiResolution { SD, HD, FULL_HD, UHD_4K }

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
    val confidence: Float,
    val requiresRemoteModel: Boolean = false,
)

data class AiPromptRequest(val prompt: String, val localeTag: String, val context: Map<String, String> = emptyMap())
data class AiPromptResponse(val text: String, val provider: String, val model: String? = null)

interface AiProvider {
    val id: String
    suspend fun complete(request: AiPromptRequest): AiPromptResponse
}

interface AiAssistant {
    suspend fun answer(request: AiPromptRequest): Result<AiPromptResponse>
}
