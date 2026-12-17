package com.audioh.app

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureSessionTest {
    private fun hex(value: String): ByteArray {
        val clean = value.replace(":", "").replace(" ", "")
        return ByteArray(clean.length / 2) {
            ((Character.digit(clean[it * 2], 16) shl 4) or
                Character.digit(clean[it * 2 + 1], 16)).toByte()
        }
    }

    private fun u64(value: Long): ByteArray {
        val out = ByteArray(8)
        var current = value
        for (index in 0..7) {
            out[index] = (current and 0xFF).toByte()
            current = current ushr 8
        }
        return out
    }

    @Test
    fun hkdf_matches_rfc5869_case_1() {
        val okm = SecureSession.hkdf(
            hex("0b".repeat(22)),
            hex("000102030405060708090a0b0c"),
            hex("f0f1f2f3f4f5f6f7f8f9"),
            42
        )
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf" +
                "34007208d5b887185865",
            okm.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        )
    }

    @Test
    fun p256_ecdh_and_hkdf_match_the_rust_side() {
        val shared = SecureSession.sharedSecret(
            hex("3d4bd16cff397d696b33350c160ff4a1bf147a53c675f5c922db7b135f4b6951"),
            hex(
                "04b3ce7bf43f2b2ad8041effb279c9e7e0fce4ad26f0bd535f226a448ae5e2b0c587d9" +
                    "ae1b37ad438d1a4965592fe4c1df3b1bba14201e41ddb47b16385f225d28"
            )
        )
        assertEquals(
            "02c631c16705f140974bd66f0cb0511240a3e2ee210e72730f32d50364b6a3bb",
            shared.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        )
        val keys = SecureSession.deriveKeys(
            shared,
            hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
        )
        assertEquals(
            "50c03f45fe2e3efa8af44adcdcbe57ec3f99ba0fd050b1a53b20be074b9ce318",
            keys.sendKey.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        )
        assertEquals(
            "61a67df6aaf395c23db2cd5fd7dfc49866afef6c579a5e9d65520a9f96c1c221",
            keys.receiveKey.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        )
    }

    @Test
    fun signed_offer_is_accepted_and_handshake_derives_the_same_keys() {
        val offerBytes = hex(
            "415332505f4f464645520a04b3ce7bf43f2b2ad8041effb279c9e7e0fce4ad26f0bd53"
                + "5f226a448ae5e2b0c587d9ae1b37ad438d1a4965592fe4c1df3b1bba14201e41ddb47b"
                + "16385f225d28000102030405060708090a0b0c0d0e0f04bd8e3784e36d28edee185ed0"
                + "151025b4f140b73acb55bd4cbb93a99db8b68adc76d45006b2749b256373df4af6d128"
                + "89e9b333f6c343b7dfca9d02fb264d01b547003045022100dcdba924644c4709f1416a"
                + "777282607a4f78ff2d73cd2ad9b9a7317468e57bf002207c055fa84378018c24400a99"
                + "5d8f51fa8cb56e45ea1b10581f166fa19b5dd03a"
        )
        val offer = SecureSession.parseOffer(offerBytes, offerBytes.size)
        assertNotNull(offer)
        assertTrue(SecureSession.verifyOffer(offer!!))

        val handshake = SecureSession.createHandshake(offer, 160000, 8)
        assertNotNull(handshake)
        val connect = handshake!!.connectPacket
        assertEquals("AS2P_CONNECT", String(connect, 0, 12))
        assertEquals(114, connect.size)

        val clientPoint = connect.copyOfRange(12, 77)
        val clientNonce = connect.copyOfRange(93, 109)
        val serverShared = SecureSession.sharedSecret(
            hex("6dfe7e66941b636bd0928ff36662d49c49cedad3d1027106b7c12723ce4a6768"),
            clientPoint
        )
        val serverKeys = SecureSession.deriveKeys(
            serverShared,
            offer.serverNonce + clientNonce
        )
        assertArrayEquals(serverKeys.sendKey, handshake.keys.sendKey)
        assertArrayEquals(serverKeys.receiveKey, handshake.keys.receiveKey)
    }

    @Test
    fun decrypts_rust_audio_and_control_vectors() {
        val s2c = hex("61a67df6aaf395c23db2cd5fd7dfc49866afef6c579a5e9d65520a9f96c1c221")
        val c2s = hex("50c03f45fe2e3efa8af44adcdcbe57ec3f99ba0fd050b1a53b20be074b9ce318")

        val tick = 123456L
        val header = ByteArray(28)
        u64(tick).copyInto(header, 0)
        u64(7890L).copyInto(header, 8)
        u64(0L).copyInto(header, 16)
        val audioCipher = hex("7b7907e9a9891061d07d41a08d5b6b34d457aad453363e47830b")
        val audioPacket = ByteArray(10 + 28 + audioCipher.size)
        "AS2P_AUDIO".toByteArray().copyInto(audioPacket, 0)
        header.copyInto(audioPacket, 10)
        audioCipher.copyInto(audioPacket, 38)

        val decoded = SecureSession.decryptAudio(
            SecureSession.Keys(sendKey = c2s, receiveKey = s2c),
            audioPacket,
            audioPacket.size
        )
        assertNotNull(decoded)
        assertEquals(38, decoded!!.size)
        assertEquals("opus-frame", String(decoded, 28, 10))

        val controlNonce = hex("202122232425262728292a2b")
        val controlCipher = hex("393f3c2600498269adf65d572a8c6ea7c58e95f5210a1ebd0ccf")
        val controlPacket = ByteArray(9 + controlNonce.size + controlCipher.size)
        "AS2P_CTL2".toByteArray().copyInto(controlPacket, 0)
        controlNonce.copyInto(controlPacket, 9)
        controlCipher.copyInto(controlPacket, 21)
        val control = SecureSession.decryptControl(
            SecureSession.Keys(sendKey = s2c, receiveKey = c2s),
            controlPacket,
            controlPacket.size
        )
        assertNotNull(control)
        assertEquals("AS2P_ALIVE", String(control!!))
    }

    @Test
    fun control_prefix_is_nine_bytes_and_round_trips_volset() {
        assertEquals(9, "AS2P_CTL2".toByteArray(Charsets.US_ASCII).size)
        val keys = SecureSession.Keys(
            sendKey = ByteArray(32) { 7 },
            receiveKey = ByteArray(32) { 7 }
        )
        val plaintext = "AS2P_VOLSET".toByteArray(Charsets.US_ASCII) + byteArrayOf(64)
        val packet = SecureSession.encryptControl(keys, plaintext)
        assertNotNull(packet)
        assertTrue(SecureSession.hasControlPrefix(packet!!, packet.size))
        assertTrue(!SecureSession.hasControlPrefix(packet, 8))
        assertTrue(
            !SecureSession.hasControlPrefix(
                "AS2P_AUDIO".toByteArray(Charsets.US_ASCII),
                10
            )
        )
        val decoded = SecureSession.decryptControl(keys, packet, packet.size)
        assertNotNull(decoded)
        assertArrayEquals(plaintext, decoded!!)
    }
}
