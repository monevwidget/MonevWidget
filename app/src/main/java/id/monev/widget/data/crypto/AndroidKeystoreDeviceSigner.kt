package id.monev.widget.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * The phone's license key, generated inside Android Keystore on first use.
 *
 * The private key never leaves the Keystore, so it is not in any backup, APK or app data copy: a license
 * bound to this key stops working on any phone but this one. A failed call answers null and the caller
 * carries on without a device key, which buys a version 1 license.
 */
class AndroidKeystoreDeviceSigner(
    private val alias: String = DEFAULT_ALIAS,
) : DeviceProofSigner {

    /** The point does not change while the process lives, so the Keystore is read for it once. */
    @Volatile
    private var cachedPoint: String? = null

    override fun publicPoint(): String? = cachedPoint ?: runCatching {
        keyPair()?.let { DeviceProof.pointOf(it.public as ECPublicKey) }
    }.getOrNull()?.also { cachedPoint = it }

    override fun signDer(message: ByteArray): ByteArray? = runCatching {
        val privateKey = keyPair()?.private ?: return null
        Signature.getInstance("SHA256withECDSA").apply {
            initSign(privateKey)
            update(message)
        }.sign()
    }.getOrNull()

    /**
     * Loads the pair, or generates it when the alias is missing. An alias that exists but cannot be read is
     * left alone: deleting it would throw away the key a donor's license is bound to.
     */
    @Synchronized
    private fun keyPair(): KeyPair? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!store.containsAlias(alias)) return generate()
        val public = store.getCertificate(alias)?.publicKey as? ECPublicKey ?: return null
        val private = store.getKey(alias, null) as? PrivateKey ?: return null
        if (DeviceProof.pointOf(public) == null) return null
        return KeyPair(public, private)
    }

    private fun generate(): KeyPair {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build(),
        )
        return generator.generateKeyPair()
    }

    companion object {
        const val DEFAULT_ALIAS = "monev_license_device_v2"

        /** The provider name, as `KeyStore.ANDROID_KEYSTORE` spells it. Written out so the file reads without the SDK. */
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
