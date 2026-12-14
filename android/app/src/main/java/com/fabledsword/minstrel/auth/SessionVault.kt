package com.fabledsword.minstrel.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import timber.log.Timber
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where the session cookie lives at rest.
 *
 * The cookie is a bearer credential: anyone holding it is signed in as the
 * user until the server expires or revokes it. In plain text it would be
 * readable from any copy of the app's data directory (a rooted device, an
 * adb backup of a debuggable build, a forensic image). Only ciphertext is
 * stored, under an AES key that lives in the Android Keystore and never
 * leaves it, so a copy of the files alone yields nothing usable.
 */
interface SessionVault {
    /** The stored cookie, or null when none is stored or it can't be decrypted. */
    fun read(): String?

    /**
     * Stores [value], or clears the stored cookie when null. Returns false
     * when the Keystore could not be used, so the caller can fall back
     * rather than lose the session.
     */
    fun write(value: String?): Boolean
}

/**
 * AES-GCM sealing of a short string, framed as base64(iv || ciphertext+tag).
 * Kept apart from the Keystore so the framing can be unit-tested on the JVM
 * with an ordinary key; the Android Keystore has no JVM implementation.
 */
internal object SealedBox {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val IV_BYTES = 12

    // Binds a sealed value to its purpose: a blob sealed for something else
    // under the same key will not open as a session cookie.
    private val AAD = "minstrel-session-cookie-v1".toByteArray(Charsets.UTF_8)

    fun seal(
        key: SecretKey,
        plaintext: String,
    ): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // No IV passed: the provider generates a fresh random one. Keystore
        // keys refuse a caller-chosen IV for encryption by default.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(AAD)
        val sealed = cipher.iv + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(sealed)
    }

    fun open(
        key: SecretKey,
        sealed: String,
    ): String {
        val bytes = Base64.getDecoder().decode(sealed)
        require(bytes.size > IV_BYTES) { "sealed value too short" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        cipher.updateAAD(AAD)
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }
}

/**
 * [SessionVault] backed by a Keystore AES key and a private prefs file that
 * holds only the sealed value.
 *
 * A value that will not open (the key was wiped by a factory-reset of the
 * Keystore, or the file was restored onto another device; app backup is off,
 * but a vendor transfer tool may still copy files) is discarded and reported
 * as absent. The user signs in again, which is the right outcome for a
 * credential that no longer verifies.
 */
@Singleton
class KeystoreSessionVault
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : SessionVault {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        override fun read(): String? {
            val sealed = prefs.getString(KEY_COOKIE, null) ?: return null
            return runCatching { SealedBox.open(key(), sealed) }
                .onFailure {
                    Timber.w(it, "session vault: stored cookie would not decrypt; discarding it")
                    prefs.edit().remove(KEY_COOKIE).commit()
                }.getOrNull()
        }

        override fun write(value: String?): Boolean =
            runCatching {
                val editor = prefs.edit()
                if (value == null) {
                    editor.remove(KEY_COOKIE)
                } else {
                    editor.putString(KEY_COOKIE, SealedBox.seal(key(), value))
                }
                editor.commit()
            }.onFailure {
                Timber.w(it, "session vault: Keystore unavailable; cookie not stored in the vault")
            }.getOrDefault(false)

        private fun key(): SecretKey {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec
                    .Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_BITS)
                    .build(),
            )
            return generator.generateKey()
        }

        private companion object {
            const val ANDROID_KEYSTORE = "AndroidKeyStore"
            const val KEY_ALIAS = "minstrel_session_cookie"
            const val KEY_BITS = 256
            const val PREFS_NAME = "session_vault"
            const val KEY_COOKIE = "sealed_cookie"
        }
    }

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionVaultModule {
    @Binds
    abstract fun bindSessionVault(impl: KeystoreSessionVault): SessionVault
}
