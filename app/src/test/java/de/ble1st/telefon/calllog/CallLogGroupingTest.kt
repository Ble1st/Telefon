package de.ble1st.telefon.calllog

import android.provider.CallLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class CallLogGroupingTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private var nextId = 1L

    private fun at(y: Int, m: Int, d: Int, h: Int) = ZonedDateTime.of(y, m, d, h, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun entry(number: String, date: Long, type: CallType = CallType.INCOMING, presentation: Int = 1) = CallLogEntry(
        id = nextId++, number = number, presentation = presentation, name = null, date = date, durationSec = 0, type = type,
        isNew = false, accountComponent = null, accountId = null, features = 0, isBusiness = false, photoUri = null, lookupUri = null,
    )

    @Test
    fun typeConstantsMatchSdk() {
        assertEquals(CallType.INCOMING, CallType.fromCallLog(CallLog.Calls.INCOMING_TYPE))
        assertEquals(CallType.OUTGOING, CallType.fromCallLog(CallLog.Calls.OUTGOING_TYPE))
        assertEquals(CallType.MISSED, CallType.fromCallLog(CallLog.Calls.MISSED_TYPE))
        assertEquals(CallType.VOICEMAIL, CallType.fromCallLog(CallLog.Calls.VOICEMAIL_TYPE))
        assertEquals(CallType.REJECTED, CallType.fromCallLog(CallLog.Calls.REJECTED_TYPE))
        assertEquals(CallType.BLOCKED, CallType.fromCallLog(CallLog.Calls.BLOCKED_TYPE))
        assertEquals(CallType.ANSWERED_EXTERNALLY, CallType.fromCallLog(CallLog.Calls.ANSWERED_EXTERNALLY_TYPE))
        assertEquals(CallType.UNKNOWN, CallType.fromCallLog(99))
    }

    @Test
    fun consecutiveSameNumberSameDayIsOneGroup() {
        val groups = CallLogGrouping.group(
            listOf(
                entry("+491701234567", at(2026, 9, 28, 12), CallType.MISSED),
                entry("01701234567", at(2026, 9, 28, 11), CallType.MISSED),
                entry("01701234567", at(2026, 9, 28, 10), CallType.OUTGOING),
            ),
            zone,
        )
        assertEquals(listOf(3), groups.map { it.entries.size })
    }

    @Test
    fun otherNumberOrOtherDaySplits() {
        val groups = CallLogGrouping.group(
            listOf(
                entry("01701234567", at(2026, 9, 28, 12)),
                entry("030123456", at(2026, 9, 28, 11)),
                entry("01701234567", at(2026, 9, 28, 10)),
                entry("01701234567", at(2026, 9, 27, 22)),
            ),
            zone,
        )
        assertEquals(listOf(1, 1, 1, 1), groups.map { it.entries.size })
    }

    @Test
    fun hiddenNumbersGroupOnlyWithSamePresentation() {
        val groups = CallLogGrouping.group(
            listOf(
                entry("", at(2026, 9, 28, 12), presentation = CallLog.Calls.PRESENTATION_RESTRICTED),
                entry("", at(2026, 9, 28, 11), presentation = CallLog.Calls.PRESENTATION_RESTRICTED),
                entry("", at(2026, 9, 28, 10), presentation = CallLog.Calls.PRESENTATION_UNKNOWN),
            ),
            zone,
        )
        assertEquals(listOf(2, 1), groups.map { it.entries.size })
    }

    @Test
    fun sameNumber() {
        assertTrue(CallLogGrouping.sameNumber("+49 170 1234567", "0170/1234567"))
        assertTrue(CallLogGrouping.sameNumber("112", "112"))
        assertFalse(CallLogGrouping.sameNumber("1234567", "01234567"))
        assertFalse(CallLogGrouping.sameNumber("*100#", "100"))
        assertFalse(CallLogGrouping.sameNumber("", ""))
    }

    @Test
    fun dayBuckets() {
        val now = at(2026, 9, 28, 12)
        assertEquals(DayBucket.Today, CallLogGrouping.bucket(at(2026, 9, 28, 0), now, zone))
        assertEquals(DayBucket.Yesterday, CallLogGrouping.bucket(at(2026, 9, 27, 23), now, zone))
        assertEquals(DayBucket.Earlier(LocalDate.of(2026, 9, 26)), CallLogGrouping.bucket(at(2026, 9, 26, 23), now, zone))
    }
}
