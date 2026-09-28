package de.ble1st.telefon.calllog

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Art eines Anrufs laut `CallLog.Calls.TYPE`. */
enum class CallType {
    INCOMING, OUTGOING, MISSED, VOICEMAIL, REJECTED, BLOCKED, ANSWERED_EXTERNALLY, UNKNOWN;

    companion object {
        fun fromCallLog(type: Int): CallType = when (type) {
            1 -> INCOMING
            2 -> OUTGOING
            3 -> MISSED
            4 -> VOICEMAIL
            5 -> REJECTED
            6 -> BLOCKED
            7 -> ANSWERED_EXTERNALLY
            else -> UNKNOWN
        }
    }
}

/** Ein Eintrag der System-Anrufliste, Texte bereits bereinigt. Android-frei, damit testbar. */
data class CallLogEntry(
    val id: Long,
    /** Bereinigte Nummer oder "" (unterdrückt/unbekannt). */
    val number: String,
    /** `CallLog.Calls.PRESENTATION_*`: 1 erlaubt, 2 unterdrückt, 3 unbekannt, 4 Münztelefon, 5 nicht verfügbar. */
    val presentation: Int,
    val name: String?,
    val date: Long,
    val durationSec: Long,
    val type: CallType,
    val isNew: Boolean,
    val accountComponent: String?,
    val accountId: String?,
    val features: Int,
    val isBusiness: Boolean,
    val photoUri: String?,
    val lookupUri: String?,
) {
    val numberHidden: Boolean get() = number.isEmpty()
}

/** Aufeinanderfolgende Anrufe derselben Nummer am selben Tag – eine Zeile in der Liste. */
data class CallLogGroup(val entries: List<CallLogEntry>) {
    val first: CallLogEntry get() = entries.first()
    val ids: List<Long> get() = entries.map { it.id }
    val key: Long get() = first.id
}

sealed interface DayBucket {
    data object Today : DayBucket
    data object Yesterday : DayBucket
    data class Earlier(val date: LocalDate) : DayBucket
}

object CallLogGrouping {
    /** Einträge müssen nach Datum absteigend kommen (wie `CallLog.Calls.DEFAULT_SORT_ORDER`). */
    fun group(entries: List<CallLogEntry>, zone: ZoneId): List<CallLogGroup> {
        val groups = ArrayList<CallLogGroup>()
        var current = ArrayList<CallLogEntry>()
        for (e in entries) {
            val last = current.lastOrNull()
            if (last != null && (!sameCaller(last, e) || day(last.date, zone) != day(e.date, zone))) {
                groups += CallLogGroup(current)
                current = ArrayList()
            }
            current += e
        }
        if (current.isNotEmpty()) groups += CallLogGroup(current)
        return groups
    }

    fun bucket(date: Long, now: Long, zone: ZoneId): DayBucket {
        val d = day(date, zone)
        val today = day(now, zone)
        return when (d) {
            today -> DayBucket.Today
            today.minusDays(1) -> DayBucket.Yesterday
            else -> DayBucket.Earlier(d)
        }
    }

    private fun day(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /** Unterdrückte Nummern gruppieren nur mit gleicher Präsentation, sichtbare nach [sameNumber]. */
    private fun sameCaller(a: CallLogEntry, b: CallLogEntry): Boolean = when {
        a.numberHidden || b.numberHidden -> a.numberHidden && b.numberHidden && a.presentation == b.presentation
        else -> sameNumber(a.number, b.number)
    }

    /**
     * Gleiche Rufnummer trotz unterschiedlicher Schreibweise (`+49 170 …` vs. `0170 …`): Ziffern
     * gleich, oder beide haben mindestens 8 Ziffern und die letzten 8 stimmen überein. Grob, aber
     * nur für Gruppierung und Häufigkeit genutzt – nie für Sperren oder Notrufe.
     */
    fun sameNumber(a: String, b: String): Boolean {
        val da = a.filter { it.isDigit() }
        val db = b.filter { it.isDigit() }
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return a.count { it == '*' || it == '#' } == b.count { it == '*' || it == '#' }
        return da.length >= MATCH_DIGITS && db.length >= MATCH_DIGITS && da.takeLast(MATCH_DIGITS) == db.takeLast(MATCH_DIGITS)
    }

    /** Schlüssel für Häufigkeits-Zählung, passend zu [sameNumber]. */
    fun numberKey(number: String): String = number.filter { it.isDigit() }.takeLast(MATCH_DIGITS)

    private const val MATCH_DIGITS = 8
}
