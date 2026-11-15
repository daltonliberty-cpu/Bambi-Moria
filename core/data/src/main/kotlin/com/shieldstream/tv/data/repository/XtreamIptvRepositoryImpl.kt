package com.shieldstream.tv.data.repository

import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.domain.IptvRepository
import com.shieldstream.tv.model.IptvCategory
import com.shieldstream.tv.model.IptvChannel
import com.shieldstream.tv.network.api.XtreamApi
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class XtreamIptvRepositoryImpl @Inject constructor(
    private val api: Lazy<XtreamApi>,
    private val secrets: TokenStore,
) : IptvRepository {
    override val isConfigured: Boolean
        get() = !secrets.getSecret(KEY_SERVER).isNullOrBlank() &&
            !secrets.getSecret(KEY_USERNAME).isNullOrBlank() &&
            !secrets.getSecret(KEY_PASSWORD).isNullOrBlank()

    override suspend fun saveCredentials(server: String, username: String, password: String) {
        val normalized = normalizeServer(server)
        require(username.isNotBlank()) { "Escribe el usuario de Xtream Codes." }
        require(password.isNotBlank()) { "Escribe la contraseña de Xtream Codes." }
        secrets.setSecret(KEY_SERVER, normalized)
        secrets.setSecret(KEY_USERNAME, username.trim())
        secrets.setSecret(KEY_PASSWORD, password)
    }

    override suspend fun clearCredentials() {
        secrets.setSecret(KEY_SERVER, null)
        secrets.setSecret(KEY_USERNAME, null)
        secrets.setSecret(KEY_PASSWORD, null)
    }

    override suspend fun getLiveCategories(): List<IptvCategory> = withContext(Dispatchers.IO) {
        val credentials = credentials()
        api.get().liveCategories(credentials.apiUrl, credentials.username, credentials.password)
            .mapNotNull { dto ->
                val id = dto.category_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val name = dto.category_name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                IptvCategory(id, name)
            }
            .distinctBy { it.id }
    }

    override suspend fun getLiveChannels(): List<IptvChannel> = withContext(Dispatchers.IO) {
        val credentials = credentials()
        val base = credentials.server.toHttpUrl()
        api.get().liveChannels(credentials.apiUrl, credentials.username, credentials.password)
            .mapNotNull { dto ->
                val id = dto.stream_id.asScalar()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val name = dto.name.trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                val url = base.newBuilder()
                    .addPathSegment("live")
                    .addPathSegment(credentials.username)
                    .addPathSegment(credentials.password)
                    .addPathSegment("$id.ts")
                    .build()
                    .toString()
                IptvChannel(
                    id = id,
                    name = name,
                    categoryId = dto.category_id.asScalar(),
                    iconUrl = dto.stream_icon?.trim()?.takeIf(String::isNotBlank),
                    streamUrl = url,
                    epgId = dto.epg_channel_id?.trim()?.takeIf(String::isNotBlank),
                )
            }
            .distinctBy { it.id }
    }

    private fun credentials(): Credentials {
        val server = secrets.getSecret(KEY_SERVER)?.takeIf(String::isNotBlank)
            ?: error("Configura tu servidor Xtream Codes.")
        return Credentials(
            server = server,
            apiUrl = server.toHttpUrl().newBuilder().addPathSegment("player_api.php").build().toString(),
            username = secrets.getSecret(KEY_USERNAME)?.takeIf(String::isNotBlank)
                ?: error("Configura tu usuario Xtream Codes."),
            password = secrets.getSecret(KEY_PASSWORD)?.takeIf(String::isNotBlank)
                ?: error("Configura tu contraseña Xtream Codes."),
        )
    }

    private fun normalizeServer(value: String): String {
        val input = value.trim().trimEnd('/')
        val parsed = input.toHttpUrlOrNull() ?: error("La dirección del servidor no es válida.")
        require(parsed.isHttps || parsed.scheme == "http") { "Usa una dirección http:// o https:// válida para Xtream Codes." }
        return parsed.toString().trimEnd('/')
    }

    private fun JsonElement?.asScalar(): String? = runCatching { this?.jsonPrimitive?.contentOrNull }.getOrNull()

    private data class Credentials(val server: String, val apiUrl: String, val username: String, val password: String)

    private companion object {
        const val KEY_SERVER = "xtream_server"
        const val KEY_USERNAME = "xtream_username"
        const val KEY_PASSWORD = "xtream_password"
    }
}
