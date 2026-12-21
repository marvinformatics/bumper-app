package com.velo.bumperapp.store

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals the hub token for storage; [open] throws when the sealed bytes can't be opened. */
interface TokenCipher {
  fun seal(plain: ByteArray): ByteArray

  fun open(sealed: ByteArray): ByteArray
}

/** The sealed token can never be opened: its key is gone or the bytes aren't a sealed token. */
class TokenGone(message: String) : GeneralSecurityException(message)

/** The sealed token couldn't be opened this time, and is kept for the next try. */
class TokenUnreadable(cause: Exception) : Exception(cause.message, cause)

/** AES-256-GCM under an Android Keystore key; sealed bytes are the 12-byte IV, then ciphertext. */
class KeystoreCipher(private val alias: String = ALIAS) : TokenCipher {
  private fun keyStore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

  private fun existingKey(): SecretKey =
      keyStore().getKey(alias, null) as? SecretKey ?: throw TokenGone("no key")

  private fun key(): SecretKey =
      keyStore().getKey(alias, null) as? SecretKey
          ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
              .apply {
                init(
                    KeyGenParameterSpec.Builder(
                            alias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(KEY_BITS)
                        .build()
                )
              }
              .generateKey()

  override fun seal(plain: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
    return cipher.iv + cipher.doFinal(plain)
  }

  override fun open(sealed: ByteArray): ByteArray {
    if (sealed.size <= IV_BYTES) throw TokenGone("too short")
    val cipher =
        Cipher.getInstance(TRANSFORMATION).apply {
          init(
              Cipher.DECRYPT_MODE,
              existingKey(),
              GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES),
          )
        }
    return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
  }

  private companion object {
    const val KEYSTORE = "AndroidKeyStore"
    const val ALIAS = "hub-token"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val KEY_BITS = 256
    const val TAG_BITS = 128
    const val IV_BYTES = 12
  }
}
