package app.airhand.android.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore

/** Fixed pairing secrets stay encrypted at rest with a non-exportable AndroidKeyStore AES key. */
internal object PairingSecret {
    private const val alias = "airhand.fixed-pairing.v1"
    private val aad = alias.toByteArray(Charsets.UTF_8)

    @Synchronized
    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val found = ks.getKey(alias, null) as? SecretKey
        if (found != null || !create) return found
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    fun seal(code: String): String? = runCatching {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(true) ?: error("key unavailable"))
        c.updateAAD(aad)
        Base64.encodeToString(c.iv + c.doFinal(code.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }.getOrNull()

    fun open(box: String): String? = runCatching {
        val bytes = Base64.decode(box, Base64.NO_WRAP)
        require(bytes.size in 36..44)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(false) ?: error("key unavailable"), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        c.updateAAD(aad)
        String(c.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }.getOrNull()
}
