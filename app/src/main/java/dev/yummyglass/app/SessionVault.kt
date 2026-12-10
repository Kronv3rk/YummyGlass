package dev.yummyglass.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.*


private val SESSION_AAD = "YummyGlass session v1".toByteArray(Charsets.UTF_8)

internal fun sealSession(session: AccountSession, key: SecretKey): ByteArray {
    userAuthorization(session.token)
    val json = buildJsonObject {
        put("token", session.token)
        put("id", session.profile.id)
        put("nickname", session.profile.nickname)
        put("refreshedAt", session.refreshedAt)
    }.toString()
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    cipher.updateAAD(SESSION_AAD)
    val iv = cipher.iv
    require(iv.size == 12)
    return byteArrayOf(1) + iv + cipher.doFinal(json.toByteArray(Charsets.UTF_8))
}

internal fun unsealSession(bytes: ByteArray, key: SecretKey): AccountSession {
    require(bytes.size >= 29 && bytes[0] == 1.toByte())
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
    cipher.updateAAD(SESSION_AAD)
    val json = Json.parseToJsonElement(String(cipher.doFinal(bytes.copyOfRange(13, bytes.size)), Charsets.UTF_8)).jsonObject
    val token = json.getValue("token").jsonPrimitive.content
    userAuthorization(token)
    val id = json.getValue("id").jsonPrimitive.long
    val nickname = json.getValue("nickname").jsonPrimitive.content
    require(id > 0 && nickname.isNotBlank())
    return AccountSession(token, AccountProfile(id, nickname), json.getValue("refreshedAt").jsonPrimitive.long)
}

internal class SessionVault(context: Context, namespace: String = "account_session") {
    private companion object {
        // All vault instances share the lock so key deletion cannot interrupt decryption.
        val storageLock = Any()
    }

    private val keyAlias = "yummyglass.session.v1.$namespace"
    private val preferences = context.applicationContext.getSharedPreferences(namespace, Context.MODE_PRIVATE)

    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val existing = keys().getKey(keyAlias, null)
        if (existing is SecretKey) return existing
        check(create) { "Session key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    fun load(): AccountSession? = synchronized(storageLock) {
        val raw = preferences.getString("sealed", null) ?: return@synchronized null
        unsealSession(Base64.getDecoder().decode(raw), key(false))
    }

    @android.annotation.SuppressLint("UseKtx") // A successful durable commit is required.
    fun save(session: AccountSession) = synchronized(storageLock) {
        val sealed = Base64.getEncoder().encodeToString(sealSession(session, key(true)))
        check(preferences.edit().putString("sealed", sealed).commit())
    }

    @android.annotation.SuppressLint("UseKtx") // Verify removal after destroying the key.
    fun clear() = synchronized(storageLock) {
        // Destroy the key before clearing the encrypted preference.
        keys().deleteEntry(keyAlias)
        check(preferences.edit().remove("sealed").commit())
    }
}
