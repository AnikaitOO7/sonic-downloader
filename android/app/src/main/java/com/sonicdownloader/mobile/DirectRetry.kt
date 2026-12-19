package com.sonicdownloader.mobile

import java.io.EOFException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal class TransferHttpError(val code: Int, val retryAfter: String?) :
    IOException("Server returned HTTP $code.")

internal object DirectRetry {
    private val delays = longArrayOf(5_000, 15_000, 45_000)
    val limit get() = delays.size

    fun delayMillis(error: Throwable, attempts: Int): Long? {
        val delay = delays.getOrNull(attempts) ?: return null
        return when (error) {
            is TransferHttpError -> {
                if (error.code !in setOf(408, 429, 500, 502, 503, 504)) return null
                val header = error.retryAfter ?: return delay
                // Leave long or date-based waits to the user instead of retrying early.
                val seconds = header.trim().toLongOrNull()?.takeIf { it in 0..60 } ?: return null
                maxOf(delay, seconds * 1000)
            }
            is SocketTimeoutException, is SocketException, is UnknownHostException, is EOFException -> delay
            is ProtocolException -> if (error.message?.contains("unexpected end of stream", true) == true) delay else null
            else -> null
        }
    }
}
