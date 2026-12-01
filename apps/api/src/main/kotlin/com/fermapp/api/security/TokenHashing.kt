package com.fermapp.api.security

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.HexFormat

/** SHA-256 hashing and random tokens, compatible with the values the Node.js server stored. */
object TokenHashing {

    private val RANDOM = SecureRandom()

    /** `createHash('sha256').update(value).digest('hex')`. */
    @JvmStatic
    fun sha256(value: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8)))

    /** `randomBytes(n).toString('base64url')`. */
    @JvmStatic
    fun randomBase64Url(bytes: Int): String {
        val buffer = ByteArray(bytes)
        RANDOM.nextBytes(buffer)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer)
    }
}
