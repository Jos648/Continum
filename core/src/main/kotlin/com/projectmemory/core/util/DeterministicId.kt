package com.projectmemory.core.util

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object DeterministicId {
    fun of(prefix: String, vararg parts: String): String {
        require(prefix.isNotBlank()) { "ID prefix must not be blank" }
        val framed = buildString {
            append(prefix.length)
            append(':')
            append(prefix)
            append('|')
            for (part in parts) {
                append(part.length)
                append(':')
                append(part)
                append('|')
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(framed.toByteArray(StandardCharsets.UTF_8))
        val hex = buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
        return "${prefix}_${hex.substring(0, 16)}"
    }
}
