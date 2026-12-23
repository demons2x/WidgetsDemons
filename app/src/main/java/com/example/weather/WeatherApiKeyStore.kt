package com.example.weather

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class WeatherApiKeyStatus {
    NOT_CONFIGURED,
    CONFIGURED_UNTESTED,
    VALID,
    INVALID,
    ERROR
}

interface WeatherApiKeyCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String?
}

/**
 * Hardware-backed Android Keystore AES-256-GCM cipher.
 * Uses a randomized 12-byte IV per encryption and never logs key material.
 */
object AndroidKeyStoreWeatherApiCipher : WeatherApiKeyCipher {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "hud_weather_api_key_master"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_SIZE_BYTES = 12
    private const val DELIMITER = ":"

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$ivB64$DELIMITER$dataB64"
    }

    override fun decrypt(ciphertext: String): String? {
        return runCatching {
            val parts = ciphertext.split(DELIMITER, limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            if (iv.size != IV_SIZE_BYTES) return null
            val data = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(data), StandardCharsets.UTF_8)
        }.getOrNull()
    }
}

/**
 * Private on-device store for the optional user-entered WeatherAPI.com API key.
 * - Stored in MODE_PRIVATE SharedPreferences excluded from Auto Backup & device transfer.
 * - Encrypted with Android Keystore AES-256-GCM.
 * - Never logged, never bundled in APK or repository.
 */
object WeatherApiKeyStore {

    internal const val PREFS_NAME = "weather_api_key_private"
    private const val KEY_ENCRYPTED_API_KEY = "enc_api_key"
    private const val KEY_STATUS = "key_status"
    private const val KEY_LAST_ERROR = "last_error"

    private val PLACEHOLDER_KEYS = setOf(
        "MY_WEATHER_API_KEY",
        "YOUR_WEATHER_API_KEY",
        "WEATHER_API_KEY",
        "REPLACE_ME"
    )

    @Volatile
    private var cachedKey: String = ""

    @Volatile
    private var cachedStatus: WeatherApiKeyStatus = WeatherApiKeyStatus.NOT_CONFIGURED

    @Volatile
    private var cachedStatusMessage: String? = null

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    internal var cipherForTests: WeatherApiKeyCipher? = null

    private fun activeCipher(): WeatherApiKeyCipher = cipherForTests ?: AndroidKeyStoreWeatherApiCipher

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isValidKeyFormat(rawKey: String?): Boolean {
        val trimmed = rawKey?.trim().orEmpty()
        return trimmed.isNotEmpty() && trimmed.uppercase(Locale.US) !in PLACEHOLDER_KEYS
    }

    fun maskKey(rawKey: String?): String {
        val trimmed = rawKey?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.length >= 6) {
            "••••${trimmed.takeLast(4)}"
        } else {
            "••••"
        }
    }

    fun sanitizeMessage(message: String?, secretKey: String? = null): String {
        var sanitized = message.orEmpty().trim()
        val keyToHide = secretKey?.trim().orEmpty().ifEmpty { cachedKey }
        if (keyToHide.isNotEmpty() && sanitized.contains(keyToHide, ignoreCase = false)) {
            sanitized = sanitized.replace(keyToHide, "***")
        }
        // Also guard against accidental URL query leak (?key=...)
        sanitized = sanitized.replace(Regex("([?&]key=)[^&\\s]+", RegexOption.IGNORE_CASE), "$1***")
        return sanitized
    }

    @Synchronized
    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        val sp = prefs(appCtx)
        val encrypted = sp.getString(KEY_ENCRYPTED_API_KEY, null)
        val decrypted = if (!encrypted.isNullOrBlank()) {
            activeCipher().decrypt(encrypted)?.trim().orEmpty()
        } else {
            ""
        }
        if (isValidKeyFormat(decrypted)) {
            cachedKey = decrypted
            val savedStatus = sp.getString(KEY_STATUS, null)
                ?.let { runCatching { WeatherApiKeyStatus.valueOf(it) }.getOrNull() }
                ?.takeIf { it != WeatherApiKeyStatus.NOT_CONFIGURED }
                ?: WeatherApiKeyStatus.CONFIGURED_UNTESTED
            cachedStatus = savedStatus
            cachedStatusMessage = sanitizeMessage(sp.getString(KEY_LAST_ERROR, null), decrypted)
                .takeIf { it.isNotBlank() }
        } else {
            cachedKey = ""
            cachedStatus = WeatherApiKeyStatus.NOT_CONFIGURED
            cachedStatusMessage = null
            if (!encrypted.isNullOrBlank()) {
                // Corrupt/invalidated keystore entry — clear silently without crashing or logging
                sp.edit().remove(KEY_ENCRYPTED_API_KEY).remove(KEY_STATUS).remove(KEY_LAST_ERROR).apply()
            }
        }
        initialized = true
    }

    fun getCachedKey(): String = cachedKey

    fun getApiKey(context: Context): String {
        if (!initialized) {
            init(context)
        }
        return cachedKey
    }

    fun getStatus(context: Context? = null): WeatherApiKeyStatus {
        if (!initialized && context != null) {
            init(context)
        }
        return cachedStatus
    }

    fun getStatusMessage(context: Context? = null): String? {
        if (!initialized && context != null) {
            init(context)
        }
        return cachedStatusMessage
    }

    fun getMaskedPreview(context: Context? = null): String {
        if (!initialized && context != null) {
            init(context)
        }
        return maskKey(cachedKey)
    }

    /**
     * Encrypts and stores the user-entered API key privately on device.
     * Returns false if the key is blank/placeholder or encryption fails.
     */
    @Synchronized
    fun saveApiKey(
        context: Context,
        rawKey: String,
        initialStatus: WeatherApiKeyStatus = WeatherApiKeyStatus.CONFIGURED_UNTESTED,
        statusMessage: String? = null
    ): Boolean {
        val trimmed = rawKey.trim()
        if (!isValidKeyFormat(trimmed)) return false
        val appCtx = context.applicationContext
        appContextRef = appCtx
        val encrypted = runCatching { activeCipher().encrypt(trimmed) }.getOrNull() ?: return false
        val safeMsg = sanitizeMessage(statusMessage, trimmed).takeIf { it.isNotBlank() }
        val resolvedStatus = if (initialStatus == WeatherApiKeyStatus.NOT_CONFIGURED) {
            WeatherApiKeyStatus.CONFIGURED_UNTESTED
        } else {
            initialStatus
        }
        prefs(appCtx).edit()
            .putString(KEY_ENCRYPTED_API_KEY, encrypted)
            .putString(KEY_STATUS, resolvedStatus.name)
            .apply {
                if (safeMsg != null) putString(KEY_LAST_ERROR, safeMsg) else remove(KEY_LAST_ERROR)
            }
            .commit()
        cachedKey = trimmed
        cachedStatus = resolvedStatus
        cachedStatusMessage = safeMsg
        initialized = true
        return true
    }

    @Synchronized
    fun clearApiKey(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        prefs(appCtx).edit()
            .remove(KEY_ENCRYPTED_API_KEY)
            .remove(KEY_STATUS)
            .remove(KEY_LAST_ERROR)
            .commit()
        cachedKey = ""
        cachedStatus = WeatherApiKeyStatus.NOT_CONFIGURED
        cachedStatusMessage = null
        initialized = true
    }

    @Synchronized
    fun updateStatus(
        status: WeatherApiKeyStatus,
        message: String? = null,
        context: Context? = null
    ) {
        val targetCtx = context?.applicationContext ?: appContextRef
        val effectiveStatus = if (cachedKey.isBlank()) WeatherApiKeyStatus.NOT_CONFIGURED else status
        val safeMsg = sanitizeMessage(message, cachedKey).takeIf { it.isNotBlank() }
        cachedStatus = effectiveStatus
        cachedStatusMessage = if (effectiveStatus == WeatherApiKeyStatus.NOT_CONFIGURED) null else safeMsg
        if (targetCtx != null) {
            prefs(targetCtx).edit()
                .putString(KEY_STATUS, effectiveStatus.name)
                .apply {
                    if (cachedStatusMessage != null) putString(KEY_LAST_ERROR, cachedStatusMessage)
                    else remove(KEY_LAST_ERROR)
                }
                .apply()
        }
    }

    internal fun resetForTests() {
        cachedKey = ""
        cachedStatus = WeatherApiKeyStatus.NOT_CONFIGURED
        cachedStatusMessage = null
        initialized = false
        appContextRef = null
        cipherForTests = null
    }
}
