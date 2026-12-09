package io.github.linuxkernel44.mixledger.ui

import io.github.linuxkernel44.mixledger.ui.util.clock
import io.github.linuxkernel44.mixledger.ui.util.plural
import io.github.linuxkernel44.mixledger.ui.util.relativeTime
import io.github.linuxkernel44.mixledger.ui.util.shortAge
import io.github.linuxkernel44.mixledger.ui.util.sizeLabel
import org.junit.Assert.assertEquals
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Test

class FormatTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private fun ago(seconds: Long) = now.minusSeconds(seconds).toString()

    @Test fun `relative times`() {
        assertEquals("just now", relativeTime(ago(10), now))
        assertEquals("1 min ago", relativeTime(ago(60), now))
        assertEquals("5 min ago", relativeTime(ago(300), now))
        assertEquals("3 h ago", relativeTime(ago(3 * 3600), now))
        assertEquals("yesterday", relativeTime(ago(30 * 3600), now))
        assertEquals("6 days ago", relativeTime(ago(6 * 86400), now))
        assertEquals("Oct 20, 2026", relativeTime(ago(50 * 86400L), now, ZoneOffset.UTC))
        assertEquals("never", relativeTime(null, now))
        assertEquals("never", relativeTime("not a date", now))
    }

    @Test fun `short age drops the ago`() = assertEquals("3 h", shortAge(ago(3 * 3600), now))

    @Test fun `sizes`() {
        assertEquals("", sizeLabel(null))
        assertEquals("1 KB", sizeLabel(10))
        assertEquals("42 MB", sizeLabel(41_800_000))
        assertEquals("1.5 GB", sizeLabel(1_500_000_000))
    }

    @Test fun `clock`() {
        assertEquals("0:00", clock(0.0))
        assertEquals("1:12", clock(72.4))
        assertEquals("12:05", clock(725.9))
        assertEquals("0:00", clock(-3.0))
    }

    @Test fun `plurals`() {
        assertEquals("1 file", plural(1, "file"))
        assertEquals("0 files", plural(0, "file"))
        assertEquals("2 changes", plural(2, "change"))
    }
}
