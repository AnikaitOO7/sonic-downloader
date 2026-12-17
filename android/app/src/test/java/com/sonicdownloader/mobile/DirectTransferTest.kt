package com.sonicdownloader.mobile

import org.junit.Assert.*
import org.junit.Test

class DirectTransferTest {
    private val tag = "\"server-file-v1\""

    @Test fun weakOrMissingValidatorsRestartFromZero() {
        assertEquals("", DirectTransfer.validator("W/$tag", null, 0, 0))
        assertEquals("", DirectTransfer.validator(null, "modified", 100, 59999))
        assertEquals("modified", DirectTransfer.validator(null, "modified", 100, 60100))
        assertEquals(tag, DirectTransfer.validator(tag, null, 0, 0))
        assertEquals(0L, DirectTransfer.resumeOffset(256, 512, ""))
        assertEquals(0L, DirectTransfer.resumeOffset(512, 512, tag))
        assertEquals(256L, DirectTransfer.resumeOffset(256, -1, tag))
    }

    @Test fun requiresTheExactRemainderOfTheSameFile() {
        fun verify(header: String?, current: String = tag, length: Long = 512) =
            DirectTransfer.verifiedTotal(512, 1024, tag, current, header, length)
        assertEquals(1024L, verify("bytes 512-1023/1024"))
        assertEquals(1024L, verify("bytes 512-1023/1024", length = -1))
        assertNull(verify("bytes 512-1023/1024", "\"another\""))
        assertNull(verify("bytes 512-1023/1024", ""))
        assertNull(verify("bytes 512-1023/1024", length = 400))
        assertNull(verify("bytes 511-1023/1024"))
        assertNull(verify("bytes 512-999/1024"))
        assertNull(verify("bytes 512-1099/1100", length = 588))
        assertNull(verify("bytes 512-1023/*"))
        assertNull(verify(null))
    }

    @Test fun speedSkipsOldBytesAndDecaysOnStalls() {
        val meter = TransferMeter(2048, 1000)
        assertNull(meter.sample(2148, 1250))
        val first = requireNotNull(meter.sample(3072, 1500))
        assertEquals(2048L, first.rateAt(1600))
        assertEquals(0L, first.rateAt(6000))
        assertEquals(100L, meter.sample(3572, 6500)?.rate)
    }
}
