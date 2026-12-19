package com.sonicdownloader.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class DirectRetryTest {
    @Test fun temporaryFailuresHaveAFiniteBudget() {
        val timeout = SocketTimeoutException()
        assertEquals(listOf(5000L, 15000L, 45000L, null), (0..3).map { DirectRetry.delayMillis(timeout, it) })
        assertEquals(5000L, DirectRetry.delayMillis(EOFException(), 0))
        assertEquals(5000L, DirectRetry.delayMillis(ProtocolException("unexpected end of stream"), 0))
    }

    @Test fun respectsServerWaits() {
        fun delay(code: Int, header: String?) = DirectRetry.delayMillis(TransferHttpError(code, header), 1)
        assertEquals(15000L, delay(503, null))
        assertEquals(15000L, delay(503, "1"))
        assertEquals(30000L, delay(429, "30"))
        assertNull(delay(429, "61"))
        assertNull(delay(503, "Wed, 21 Oct 2037 07:28:00 GMT"))
    }

    @Test fun refusesToLoopOnPermanentFailures() {
        for (error in listOf(TransferHttpError(403, null), TransferHttpError(404, null),
            IOException("disk full"), SSLHandshakeException("certificate"), ProtocolException("invalid range"))) {
            assertNull(DirectRetry.delayMillis(error, 0))
        }
    }
}
