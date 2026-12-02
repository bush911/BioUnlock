package cn.biounlock.app.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class KeystoreKeyInvalidatedException(message: String, cause: Throwable) : Exception(message, cause)

class KeystoreCrypto {
    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    fun ensureKeysExist() {
        if (!keyStore.containsAlias(UNLOCK_KEY_ALIAS)) {
            generateEcKeyPair(alias = UNLOCK_KEY_ALIAS, requireBiometric = true)
        }
        if (!keyStore.containsAlias(LOCK_KEY_ALIAS)) {
            generateEcKeyPair(alias = LOCK_KEY_ALIAS, requireBiometric = false)
        }
    }

    fun regenerateKeys() {
        deleteKeyQuietly(UNLOCK_KEY_ALIAS)
        deleteKeyQuietly(LOCK_KEY_ALIAS)
        generateEcKeyPair(alias = UNLOCK_KEY_ALIAS, requireBiometric = true)
        generateEcKeyPair(alias = LOCK_KEY_ALIAS, requireBiometric = false)
    }

    fun getUnlockPublicKeySpkiB64(): String = getPublicKeySpkiB64(UNLOCK_KEY_ALIAS)

    fun getLockPublicKeySpkiB64(): String = getPublicKeySpkiB64(LOCK_KEY_ALIAS)

    @Throws(KeystoreKeyInvalidatedException::class)
    fun createUnlockSignatureForBiometric(): Signature {
        ensureKeysExist()
        val privKey = keyStore.getKey(UNLOCK_KEY_ALIAS, null) as PrivateKey
        val sig = Signature.getInstance(SIGNATURE_ALGO)
        return try {
            sig.initSign(privKey)
            sig
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw KeystoreKeyInvalidatedException("Biometric hardware key invalidated", e)
        }
    }

    fun signWithUnlockedSignature(signature: Signature, payload: ByteArray): String {
        signature.update(payload)
        val rawSig = signature.sign()
        return Base64.encodeToString(rawSig, Base64.NO_WRAP)
    }

    fun signLockPayload(payload: ByteArray): String {
        ensureKeysExist()
        val privKey = keyStore.getKey(LOCK_KEY_ALIAS, null) as PrivateKey
        val sig = Signature.getInstance(SIGNATURE_ALGO)
        sig.initSign(privKey)
        sig.update(payload)
        return Base64.encodeToString(sig.sign(), Base64.NO_WRAP)
    }

    private fun getPublicKeySpkiB64(alias: String): String {
        val cert = keyStore.getCertificate(alias)
            ?: throw IllegalStateException("Key alias not found: $alias")
        return Base64.encodeToString(cert.publicKey.encoded, Base64.NO_WRAP)
    }

    private fun deleteKeyQuietly(alias: String) {
        try {
            if (keyStore.containsAlias(alias)) {
                keyStore.deleteEntry(alias)
            }
        } catch (_: Exception) {
        }
    }

    private fun generateEcKeyPair(alias: String, requireBiometric: Boolean) {
        val kpg = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE,
        )
        val builder = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)

        if (requireBiometric) {
            builder
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                .setInvalidatedByBiometricEnrollment(true)
        }

        kpg.initialize(builder.build())
        kpg.generateKeyPair()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val SIGNATURE_ALGO = "SHA256withECDSA"
        const val UNLOCK_KEY_ALIAS = "biounlock_unlock_key"
        const val LOCK_KEY_ALIAS = "biounlock_lock_key"
    }
}
