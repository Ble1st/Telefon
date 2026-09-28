package de.ble1st.telefon.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogLineParserTest {
    @Test
    fun parsesOwnSessionFormat() {
        val raw = "2026-09-28 14:02:03.123 +0000001.234567 I  12345 main             InCall               | onCallAdded"
        val line = LogLineParser.parse(raw)
        assertEquals(LogLevel.INFO, line.level)
        assertEquals("InCall", line.module)
        assertEquals("14:02:03.123 I InCall | onCallAdded", line.display)
    }

    @Test
    fun parsesLogcatThreadtimeWithYear() {
        val raw = "2026-09-28 14:02:03.123  4321  4321 W InCallService: bind failed"
        val line = LogLineParser.parse(raw)
        assertEquals(LogLevel.WARN, line.level)
        assertEquals("InCallService", line.module)
    }

    @Test
    fun unknownLineHasNoLevel() {
        assertNull(LogLineParser.parse("===== Fortsetzung von Teil 1 =====").level)
    }

    @Test
    fun logcatRedactionOnlyTouchesMessage() {
        val raw = "2026-09-28 14:02:03.123  4321  4321 I Telecom: call from +491701234567"
        val out = LogcatCapture.redactLine(raw)
        assertEquals("2026-09-28 14:02:03.123  4321  4321 I Telecom: call from +49••••••••67", out)
    }
}
