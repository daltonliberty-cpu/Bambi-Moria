package com.shieldstream.tv.data.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.shieldstream.tv.data.subtitles.SubtitleHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registro automático del dispositivo D+.
 *
 * Android 6+ guarda la clave privada ECDSA P-256 en Android Keystore.
 * Android 5 y anteriores usan la copia cifrada de TokenStore como compatibilidad.
 */
@Singleton
class TelegramDeviceAuth @Inject constructor(
    private val store: TokenStore,
    private val http: SubtitleHttp,
) {
    private val mutex = Mutex()

    suspend fun credential(): String = mutex.withLock {
        withContext(Dispatchers.IO) {
            store.getSecret(DEVICE_CREDENTIAL)?.takeIf { it.isNotBlank() }?.let { return@withContext it }

            val pair = loadOrCreateKeyPair()
            var deviceId = store.getSecret(DEVICE_ID)
            if (deviceId.isNullOrBlank()) {
                val body = JSONObject()
                    .put("device_name", "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(100))
                    .put("public_key_pem", publicKeyPem(pair))
                val registered = post("/auth/register", body)
                deviceId = registered.optString("device_id").takeIf { it.isNotBlank() }
                    ?: throw IOException("El servidor no devolvió el identificador del dispositivo")
                store.setSecret(DEVICE_ID, deviceId)
            }

            val challenge = post(
                "/auth/challenge",
                JSONObject().put("device_id", deviceId),
            )
            val challengeId = challenge.optString("challenge_id")
            val nonce = challenge.optString("nonce")
            if (challengeId.isBlank() || nonce.isBlank()) {
                throw IOException("El servidor devolvió un reto incompleto")
            }

            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(pair.private)
            signer.update(nonce.toByteArray(Charsets.UTF_8))
            val signature = Base64.encodeToString(
                signer.sign(),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
            )
            val claimed = post(
                "/auth/claim",
                JSONObject()
                    .put("device_id", deviceId)
                    .put("challenge_id", challengeId)
                    .put("signature_b64", signature),
            )
            val token = claimed.optString("credential").takeIf { it.isNotBlank() }
                ?: throw IOException("El servidor no entregó la credencial del dispositivo")
            store.setSecret(DEVICE_CREDENTIAL, token)
            token
        }
    }

    /** Borra la identidad local si el propietario revoca el dispositivo en el panel. */
    fun resetAfterRevocation() {
        store.setSecret(DEVICE_CREDENTIAL, null)
        store.setSecret(DEVICE_ID, null)
        store.setSecret(SOFTWARE_PRIVATE_KEY, null)
        store.setSecret(SOFTWARE_PUBLIC_KEY, null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun post(path: String, json: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(BASE_URL + path)
            .header("Accept", "application/json")
            .header("User-Agent", "Dplus-Android")
            .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        http.client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                if (response.code == 403) {
                    throw IOException("D+ está esperando autorización. Autoriza este dispositivo en el panel D+ y vuelve a intentarlo.")
                }
                throw IOException("El servidor D+ respondió con HTTP ${response.code}")
            }
            return try {
                JSONObject(body)
            } catch (error: Exception) {
                throw IOException("Respuesta de autenticación D+ no válida", error)
            }
        }
    }

    private fun loadOrCreateKeyPair(): KeyPair {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null)
            if (existing != null) {
                val certificate = keyStore.getCertificate(KEY_ALIAS)
                    ?: throw IOException("No se encuentra la clave pública del dispositivo")
                return KeyPair(certificate.publicKey, existing as java.security.PrivateKey)
            }
            val generator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                "AndroidKeyStore",
            )
            generator.initialize(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
                )
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build(),
            )
            return generator.generateKeyPair()
        }

        val privateEncoded = store.getSecret(SOFTWARE_PRIVATE_KEY)
        val publicEncoded = store.getSecret(SOFTWARE_PUBLIC_KEY)
        if (!privateEncoded.isNullOrBlank() && !publicEncoded.isNullOrBlank()) {
            val factory = KeyFactory.getInstance("EC")
            val privateKey = factory.generatePrivate(
                PKCS8EncodedKeySpec(Base64.decode(privateEncoded, Base64.DEFAULT)),
            )
            val publicKey = factory.generatePublic(
                X509EncodedKeySpec(Base64.decode(publicEncoded, Base64.DEFAULT)),
            )
            return KeyPair(publicKey, privateKey)
        }
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        store.setSecret(SOFTWARE_PRIVATE_KEY, Base64.encodeToString(pair.private.encoded, Base64.NO_WRAP))
        store.setSecret(SOFTWARE_PUBLIC_KEY, Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
        return pair
    }

    private fun publicKeyPem(pair: KeyPair): String {
        val encoded = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)
        return "-----BEGIN PUBLIC KEY-----\n" +
            encoded.chunked(64).joinToString("\n") +
            "\n-----END PUBLIC KEY-----"
    }

    private companion object {
        const val BASE_URL = "https://daltontv.duckdns.org"
        const val KEY_ALIAS = "dplus_device_auth_p256"
        const val DEVICE_ID = "dplus_device_id"
        const val DEVICE_CREDENTIAL = "dplus_device_credential"
        const val SOFTWARE_PRIVATE_KEY = "dplus_device_private_key"
        const val SOFTWARE_PUBLIC_KEY = "dplus_device_public_key"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
