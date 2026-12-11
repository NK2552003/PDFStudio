package com.pdftools.core.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores the optional conversion server API bearer token encrypted at rest using an
 * Android Keystore AES-256-GCM key inside `noBackupFilesDir`. Never writes plaintext
 * tokens to DataStore, SharedPreferences, logs, or app backups.
 */
@Singleton
class ServerCredentialsStore @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  companion object {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "pdftools_server_api_token_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val FILE_NAME = "server_token.enc"
  }

  private val tokenFile: File
    get() = File(context.noBackupFilesDir, FILE_NAME)

  @Synchronized
  fun saveApiToken(rawToken: String) {
    val cleaned = rawToken.trim()
    if (cleaned.isEmpty()) {
      clearApiToken()
      return
    }
    val key = getOrCreateKey()
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val iv = cipher.iv
    val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
    val payload = ByteArray(1 + iv.size + ciphertext.size)
    payload[0] = iv.size.toByte()
    System.arraycopy(iv, 0, payload, 1, iv.size)
    System.arraycopy(ciphertext, 0, payload, 1 + iv.size, ciphertext.size)

    tokenFile.parentFile?.mkdirs()
    val tmp = File(tokenFile.parentFile, "$FILE_NAME.tmp")
    tmp.writeText(Base64.encodeToString(payload, Base64.NO_WRAP), Charsets.UTF_8)
    if (!tmp.renameTo(tokenFile)) {
      tokenFile.writeBytes(tmp.readBytes())
      tmp.delete()
    }
  }

  @Synchronized
  fun readApiToken(): String {
    val file = tokenFile
    if (!file.exists()) return ""
    return runCatching {
      val payload = Base64.decode(file.readText(Charsets.UTF_8).trim(), Base64.NO_WRAP)
      if (payload.size < 2) return ""
      val ivLen = payload[0].toInt() and 0xFF
      if (payload.size <= 1 + ivLen) return ""
      val iv = payload.copyOfRange(1, 1 + ivLen)
      val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
      val key = getExistingKey() ?: return ""
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrDefault("")
  }

  @Synchronized
  fun hasApiToken(): Boolean = tokenFile.exists() && tokenFile.length() > 0L

  @Synchronized
  fun clearApiToken() {
    runCatching {
      if (tokenFile.exists()) {
        // Overwrite before deleting
        tokenFile.writeBytes(ByteArray(tokenFile.length().coerceAtMost(4096L).toInt()))
        tokenFile.delete()
      }
    }
  }

  private fun getExistingKey(): SecretKey? {
    val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
    val entry = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
    return entry?.secretKey
  }

  private fun getOrCreateKey(): SecretKey {
    getExistingKey()?.let { return it }
    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setRandomizedEncryptionRequired(true)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }
}
