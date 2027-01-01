// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * What goes from one device to another over the Wi-Fi is for nobody else: the two agree on keys (P-256), show the same number so nobody can stand between them, and everything after that is sealed (AES-256-GCM).
 * The desktop's `seal.rs` does the very same.
 */
class Seal(key: ByteArray) {
    private val key = SecretKeySpec(key, "AES")
    private var count = 0L
    private fun run(mode: Int, b: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run { init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(count++).array())); doFinal(b) }

    fun close(plain: ByteArray) = run(Cipher.ENCRYPT_MODE, plain)
    /** Fails if anything about it was changed, or if it isn't the next one. */
    fun open(sealed: ByteArray) = run(Cipher.DECRYPT_MODE, sealed)

    /** One device's half of what's agreed on, used once. */
    class Key {
        private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val public: ByteArray get() = (pair.public as ECPublicKey).w.let { byteArrayOf(4) + wide(it.affineX) + wide(it.affineY) }

        fun with(theirs: ByteArray): ByteArray {
            require(theirs.size == PUBLIC && theirs[0].toInt() == 4) { "that's no key" }
            val (x, y) = BigInteger(1, theirs.copyOfRange(1, 33)) to BigInteger(1, theirs.copyOfRange(33, 65))
            // (A point beside the curve would tell something about our half.)
            val p = (CURVE.curve.field as java.security.spec.ECFieldFp).p
            require(x < p && y < p && y.multiply(y).mod(p) == x.pow(3).add(CURVE.curve.a.multiply(x)).add(CURVE.curve.b).mod(p)) { "that's no key" }
            val k = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), CURVE))
            return wide(BigInteger(1, KeyAgreement.getInstance("ECDH").run { init(pair.private); doPhase(k, true); generateSecret() }))
        }
    }

    /** What's said by the one that spoke first, what's said by the other, and the number both show. */
    class Agreed(val first: Seal, val second: Seal, val number: String)

    companion object {
        const val PUBLIC = 65
        private val CURVE: ECParameterSpec by lazy { AlgorithmParameters.getInstance("EC").run { init(ECGenParameterSpec("secp256r1")); getParameterSpec(ECParameterSpec::class.java) } }
        private fun wide(n: BigInteger) = ByteArray(32).also { to -> n.toByteArray().let { b -> val m = minOf(32, b.size); b.copyInto(to, 32 - m, b.size - m) } }

        fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
        fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }
        private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }
        fun derive(salt: ByteArray, secret: ByteArray, what: String) = hmac(hmac(salt, secret), what.encodeToByteArray() + 1)

        /** Said before its key is shown, so nobody can pick one that makes the numbers fit. */
        fun promise(public: ByteArray, nonce: ByteArray) = sha256("yield promise".encodeToByteArray(), public, nonce)

        fun agree(mine: Key, theirs: ByteArray, first: Pair<ByteArray, ByteArray>, second: Pair<ByteArray, ByteArray>): Agreed {
            val secret = mine.with(theirs)
            val all = sha256("yield data 1".encodeToByteArray(), first.first, first.second, second.first, second.second)
            val n = ((ByteBuffer.wrap(derive(all, secret, "number")).int.toLong() and 0xFFFFFFFFL) % 1_000_000).toInt()
            return Agreed(Seal(derive(all, secret, "first")), Seal(derive(all, secret, "second")), "%03d %03d".format(java.util.Locale.ROOT, n / 1000, n % 1000))
        }

        /** Shows that somebody has this key, without showing it. */
        fun tag(key: ByteArray, vararg parts: ByteArray) = hmac(key, parts.fold(ByteArray(0)) { a, b -> a + b })
        /** Two that know each other (they have the key `pair`) agree on new ones for this once. The first seal is for the one that began. */
        fun agreeAgain(mine: Key, theirs: ByteArray, pair: ByteArray, first: Pair<ByteArray, ByteArray>, second: Pair<ByteArray, ByteArray>): Pair<Seal, Seal> {
            val secret = mine.with(theirs) + pair
            val all = sha256("yield sync 1".encodeToByteArray(), first.first, first.second, second.first, second.second)
            return Seal(derive(all, secret, "first")) to Seal(derive(all, secret, "second"))
        }

        fun text(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
        fun bytes(s: String): ByteArray? = runCatching { Base64.getUrlDecoder().decode(s) }.getOrNull()
    }
}
