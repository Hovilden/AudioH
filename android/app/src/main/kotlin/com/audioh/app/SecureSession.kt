package com.audioh.app

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted AS2P session, compatible with the Rust sender.
 *
 * P-256 ECDH derives two AES-256-GCM keys through HKDF-SHA256. The media header
 * stays on v9: tick and timestamps are authenticated as associated data while
 * only the Opus payload is encrypted. Control packets use their own random
 * nonce and the "AS2P_CTL2" envelope.
 */
object SecureSession {
    const val PROTOCOL_VERSION = 10
    const val HEADER_LEN = 38
    private const val CONTROL_NONCE_LEN = 12
    private const val TAG_LEN = 16
    private const val PUBLIC_KEY_LEN = 65

    private val OFFER_PREFIX = "AS2P_OFFER".toByteArray(Charsets.US_ASCII)
    private val OFFER_CONTEXT = "AS2P-OFFER-V10".toByteArray(Charsets.US_ASCII)
    private val CONNECT_PREFIX = "AS2P_CONNECT".toByteArray(Charsets.US_ASCII)
    private val CONTROL_PREFIX = "AS2P_CTL2".toByteArray(Charsets.US_ASCII)
    private val AUDIO_PREFIX = "AS2P_AUDIO".toByteArray(Charsets.US_ASCII)
    private val S2C_INFO = "AudioH/v10/server-to-client".toByteArray(Charsets.US_ASCII)
    private val C2S_INFO = "AudioH/v10/client-to-server".toByteArray(Charsets.US_ASCII)

    private val random = SecureRandom()

    data class Offer(
        val serverPublic: ByteArray,
        val serverNonce: ByteArray,
        val identityPublic: ByteArray,
        val signature: ByteArray
    )

    /** sendKey protects phone -> PC, receiveKey protects PC -> phone. */
    data class Keys(val sendKey: ByteArray, val receiveKey: ByteArray)

    data class Handshake(
        val connectPacket: ByteArray,
        val keys: Keys,
        val identityPublic: ByteArray
    )

    private val ecParams: ECParameterSpec by lazy {
        val parameters = AlgorithmParameters.getInstance("EC")
        parameters.init(ECGenParameterSpec("secp256r1"))
        parameters.getParameterSpec(ECParameterSpec::class.java)
    }

    fun parseOffer(data: ByteArray, length: Int): Offer? {
        if (length < 159 || length > data.size) return null
        if (!startsWith(data, length, OFFER_PREFIX)) return null
        if (data[10].toInt() and 0xFF != PROTOCOL_VERSION) return null
        val serverPublic = data.copyOfRange(11, 76)
        if (serverPublic[0].toInt() and 0xFF != 4) return null
        val serverNonce = data.copyOfRange(76, 92)
        val identityPublic = data.copyOfRange(92, 157)
        if (identityPublic[0].toInt() and 0xFF != 4) return null
        val signatureLength = (data[157].toInt() and 0xFF) or
            ((data[158].toInt() and 0xFF) shl 8)
        if (signatureLength <= 0 || 159 + signatureLength > length) return null
        return Offer(
            serverPublic = serverPublic,
            serverNonce = serverNonce,
            identityPublic = identityPublic,
            signature = data.copyOfRange(159, 159 + signatureLength)
        )
    }

    fun verifyOffer(offer: Offer): Boolean {
        return try {
            val signed = concat(OFFER_CONTEXT, offer.serverPublic, offer.serverNonce, offer.identityPublic)
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey(offer.identityPublic))
            verifier.update(signed)
            verifier.verify(offer.signature)
        } catch (_: Exception) {
            false
        }
    }

    fun createHandshake(offer: Offer, bitrate: Int, complexity: Int): Handshake? {
        return try {
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"))
            val pair = generator.generateKeyPair()
            val clientPublic = encodePoint(pair.public as ECPublicKey)
            val clientNonce = ByteArray(16).also(random::nextBytes)

            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(pair.private)
            agreement.doPhase(publicKey(offer.serverPublic), true)
            val shared = agreement.generateSecret()

            val salt = concat(offer.serverNonce, clientNonce)
            val keys = deriveKeys(shared, salt)

            val packet = ByteArray(CONNECT_PREFIX.size + PUBLIC_KEY_LEN + 16 + 16 + 4 + 1)
            var offset = 0
            CONNECT_PREFIX.copyInto(packet, offset); offset += CONNECT_PREFIX.size
            clientPublic.copyInto(packet, offset); offset += PUBLIC_KEY_LEN
            offer.serverNonce.copyInto(packet, offset); offset += 16
            clientNonce.copyInto(packet, offset); offset += 16
            writeIntLe(packet, offset, bitrate); offset += 4
            packet[offset] = complexity.toByte()

            Handshake(packet, keys, offer.identityPublic)
        } catch (_: Exception) {
            null
        }
    }

    internal fun deriveKeys(shared: ByteArray, salt: ByteArray): Keys {
        return Keys(
            sendKey = hkdf(shared, salt, C2S_INFO, 32),
            receiveKey = hkdf(shared, salt, S2C_INFO, 32)
        )
    }

    /** ECDH helper used by unit tests and available for protocol diagnostics. */
    internal fun sharedSecret(privateScalar: ByteArray, peerPoint: ByteArray): ByteArray {
        val privateKey = KeyFactory.getInstance("EC").generatePrivate(
            ECPrivateKeySpec(BigInteger(1, privateScalar), ecParams)
        )
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey(peerPoint), true)
        return agreement.generateSecret()
    }

    /** Returns the 28-byte v9 header followed by decrypted Opus. */
    fun decryptAudio(keys: Keys, packet: ByteArray, length: Int): ByteArray? {
        if (length < HEADER_LEN + TAG_LEN || length > packet.size) return null
        if (!startsWith(packet, length, AUDIO_PREFIX)) return null
        return try {
            val tick = readLongLe(packet, 10)
            val aad = packet.copyOfRange(0, 26)
            val nonce = audioNonce(tick)
            val plaintext = gcmDecrypt(
                keys.receiveKey,
                nonce,
                aad,
                packet,
                HEADER_LEN,
                length - HEADER_LEN
            )
            val output = ByteArray(28 + plaintext.size)
            packet.copyInto(output, 0, 10, HEADER_LEN)
            plaintext.copyInto(output, 28)
            output
        } catch (_: Exception) {
            null
        }
    }

    /** AS2P_CTL2 is nine bytes: the 12-byte GCM nonce starts right after it. */
    fun hasControlPrefix(data: ByteArray, length: Int): Boolean =
        startsWith(data, length, CONTROL_PREFIX)

    fun decryptControl(keys: Keys, packet: ByteArray, length: Int): ByteArray? {
        val headerLength = CONTROL_PREFIX.size + CONTROL_NONCE_LEN
        if (length < headerLength + TAG_LEN || length > packet.size) return null
        if (!startsWith(packet, length, CONTROL_PREFIX)) return null
        return try {
            gcmDecrypt(
                keys.receiveKey,
                packet.copyOfRange(CONTROL_PREFIX.size, headerLength),
                CONTROL_PREFIX,
                packet,
                headerLength,
                length - headerLength
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encryptControl(keys: Keys, plaintext: ByteArray): ByteArray? {
        return try {
            val nonce = ByteArray(CONTROL_NONCE_LEN).also(random::nextBytes)
            val encrypted = gcmEncrypt(keys.sendKey, nonce, CONTROL_PREFIX, plaintext)
            ByteArray(CONTROL_PREFIX.size + nonce.size + encrypted.size).also {
                CONTROL_PREFIX.copyInto(it, 0)
                nonce.copyInto(it, CONTROL_PREFIX.size)
                encrypted.copyInto(it, CONTROL_PREFIX.size + nonce.size)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun audioNonce(tick: Long): ByteArray {
        val nonce = ByteArray(12)
        var value = tick
        for (index in 4..11) {
            nonce[index] = (value and 0xFF).toByte()
            value = value ushr 8
        }
        return nonce
    }

    internal fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmac(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val output = ByteArrayOutputStream()
        var previous = ByteArray(0)
        var counter = 1
        while (output.size() < length && counter <= 255) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            output.write(previous)
            counter++
        }
        return output.toByteArray().copyOf(length)
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun gcmEncrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, nonce)
        )
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    private fun gcmDecrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        source: ByteArray,
        offset: Int,
        length: Int
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, nonce)
        )
        cipher.updateAAD(aad)
        return cipher.doFinal(source, offset, length)
    }

    private fun publicKey(point: ByteArray): ECPublicKey {
        require(point.size == PUBLIC_KEY_LEN && point[0].toInt() and 0xFF == 4) {
            "invalid P-256 point"
        }
        val x = BigInteger(1, point.copyOfRange(1, 33))
        val y = BigInteger(1, point.copyOfRange(33, 65))
        return KeyFactory.getInstance("EC")
            .generatePublic(ECPublicKeySpec(ECPoint(x, y), ecParams)) as ECPublicKey
    }

    private fun encodePoint(key: ECPublicKey): ByteArray {
        val field = ecParams.curve.field
        val size = (field.fieldSize + 7) / 8
        val x = fixed(key.w.affineX, size)
        val y = fixed(key.w.affineY, size)
        return ByteArray(1 + size * 2).also {
            it[0] = 4
            x.copyInto(it, 1)
            y.copyInto(it, 1 + size)
        }
    }

    private fun fixed(value: BigInteger, size: Int): ByteArray {
        val raw = value.toByteArray()
        val start = if (raw.size > size && raw[0].toInt() == 0) raw.size - size else 0
        val output = ByteArray(size)
        val count = minOf(size, raw.size - start)
        raw.copyInto(output, size - count, start, start + count)
        return output
    }

    private fun startsWith(data: ByteArray, length: Int, prefix: ByteArray): Boolean {
        if (length < prefix.size) return false
        for (index in prefix.indices) {
            if (data[index] != prefix[index]) return false
        }
        return true
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val size = parts.sumOf { it.size }
        val output = ByteArray(size)
        var offset = 0
        for (part in parts) {
            part.copyInto(output, offset)
            offset += part.size
        }
        return output
    }

    private fun readLongLe(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in 7 downTo 0) {
            value = (value shl 8) or (data[offset + index].toLong() and 0xFF)
        }
        return value
    }

    private fun writeIntLe(data: ByteArray, offset: Int, value: Int) {
        data[offset] = (value and 0xFF).toByte()
        data[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        data[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
