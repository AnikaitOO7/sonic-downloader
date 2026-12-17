package com.sonicdownloader.mobile

import java.net.HttpURLConnection

/** A partial file only belongs to the representation identified by its previous response. */
internal object DirectTransfer {
    private val range = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

    fun validator(etag: String?, modified: String?, modifiedAt: Long, serverDate: Long): String {
        if (etag != null && etag.length in 2..512 && etag.first() == '"' && etag.last() == '"' &&
            etag.substring(1, etag.lastIndex).none { it <= ' ' || it == '"' || it == '\u007f' }) return etag
        // Only use a Last-Modified date that can serve as a strong validator.
        if (modified != null && modifiedAt > 0 && serverDate - modifiedAt >= 60_000 &&
            modified.length <= 64 && modified.none { it.isISOControl() }) return modified
        return ""
    }

    fun validator(connection: HttpURLConnection) = validator(connection.getHeaderField("ETag"),
        connection.getHeaderField("Last-Modified"), connection.lastModified, connection.date)

    fun resumeOffset(size: Long, expected: Long, validator: String): Long =
        if (size > 0 && validator.isNotBlank() && (expected <= 0 || size < expected)) size else 0

    /** Null means the response must never be appended. Retry with a fresh full GET. */
    fun verifiedTotal(offset: Long, previousTotal: Long, previousValidator: String,
                      currentValidator: String, contentRange: String?, length: Long): Long? {
        if (offset <= 0 || previousValidator.isBlank() || previousValidator != currentValidator) return null
        val match = range.matchEntire(contentRange?.trim() ?: return null) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (start != offset || total <= offset || end != total - 1) return null
        if (previousTotal > 0 && total != previousTotal) return null
        if (length >= 0 && total - offset != length) return null
        return total
    }
}

/** Measure only bytes received since this connection started, using a monotonic clock. */
internal class TransferMeter(private var bytes: Long, private var time: Long) {
    private var rate = 0L
    fun sample(current: Long, now: Long): TransferSample? {
        val elapsed = now - time
        if (elapsed < 500) return null
        val measured = ((current - bytes).coerceAtLeast(0) * 1000.0 / elapsed).toLong()
        rate = if (rate == 0L || elapsed > 4000) measured else (rate * 0.65 + measured * 0.35).toLong()
        time = now
        bytes = current
        return TransferSample(bytes, rate, now)
    }
}

internal data class TransferSample(val bytes: Long, val rate: Long, val time: Long) {
    fun rateAt(now: Long) = if (now - time < 4000) rate else 0L
}
