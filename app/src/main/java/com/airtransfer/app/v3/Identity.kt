package com.airtransfer.app.v3

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** Every session needs proof of possession, including sessions found via the saved-device shortcut. */
internal object Identity {
    private const val alias = "airxfer.peer.v1"
    private val encode = Base64.getUrlEncoder().withoutPadding()
    private val decode = Base64.getUrlDecoder()

    @Synchronized
    fun load(): KeyPair {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey(alias, null) as? PrivateKey
        if (key != null) return KeyPair(store.getCertificate(alias).publicKey, key)
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256).build())
        }.generateKeyPair()
    }

    fun fingerprint(key: PublicKey): String =
        encode.encodeToString(MessageDigest.getInstance("SHA-256").digest(key.encoded))

    // Use the full Nearby channel token, never the human-readable four digits.
    private fun statement(token: ByteArray, incoming: Boolean): ByteArray {
        require(token.size >= 16)
        return "AirXfer/7/peer/$incoming/".toByteArray() + token
    }

    fun sign(keys: KeyPair, token: ByteArray, incoming: Boolean): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keys.private)
            update(statement(token, incoming))
            sign()
        }
        return "K|${encode.encodeToString(keys.public.encoded)}|${encode.encodeToString(signature)}".toByteArray()
    }

    fun verify(bytes: ByteArray, token: ByteArray, incoming: Boolean, pin: String?): String? = runCatching {
        require(bytes.size in 100..384)
        val fields = String(bytes).split('|')
        require(fields.size == 3 && fields[0] == "K")
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decode.decode(fields[1])))
        val id = fingerprint(key)
        require(pin == null || id == pin)
        require(Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(statement(token, !incoming))
            verify(decode.decode(fields[2]))
        })
        id
    }.getOrNull()
}
