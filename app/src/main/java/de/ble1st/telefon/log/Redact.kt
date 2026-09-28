package de.ble1st.telefon.log

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Schwärzt personenbezogene Daten, bevor sie ins Log gelangen. Grundregel der App: Rufnummern und
 * Namen stehen **nie** im Klartext in einer Log-Datei – die Logs werden geteilt (ZIP-Export) und
 * sind das einzige Diagnosewerkzeug, dürfen aber kein Anrufprotokoll werden.
 *
 * - [number]: Ländervorwahl bzw. führende Ziffern und die letzten zwei Ziffern bleiben sichtbar, der
 *   Rest wird zu `•`. Kurze Nummern (≤ [SHORT_NUMBER_DIGITS] Ziffern: 112, 110, *100#, Sondercodes)
 *   bleiben unverändert – sie sind nicht personenbezogen und für die Diagnose wichtig.
 * - [name]: Länge plus ein kurzer Hash mit Sitzungs-Salz (`N[7]#a3f1`). So lässt sich im Log
 *   verfolgen, dass zweimal derselbe Anrufer auftaucht, ohne den Namen zu kennen; über Sitzungen
 *   hinweg ist der Hash nicht vergleichbar.
 * - [uri]: `tel:`/`sip:`/`voicemail:`-URIs, Nummernteil über [number].
 * - [freeText]: Sicherheitsnetz für beliebigen Text – findet Rufnummern-artige Ziffernfolgen und
 *   Telefon-URIs und schwärzt sie. [TLog] wendet es auf jede Zeile an; gezielte Aufrufe von
 *   [number]/[name] bleiben trotzdem Pflicht, weil eine Heuristik nie alles erkennt (z. B. Namen).
 */
object Redact {
    const val SHORT_NUMBER_DIGITS = 5
    private const val MASK = '•'

    private val salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun number(raw: String?): String {
        if (raw == null) return "null"
        if (raw.isEmpty()) return "\"\""
        val digitCount = raw.count { it.isDigit() }
        if (digitCount <= SHORT_NUMBER_DIGITS) return raw
        // Führend sichtbar: "+" bzw. "00" plus zwei Ziffern (Ländervorwahl), sonst eine Ziffer
        // (nationale "0"). Hinten: zwei Ziffern.
        val international = raw.trimStart().let { it.startsWith("+") || it.startsWith("00") }
        val keepLeading = if (international) (if (raw.trimStart().startsWith("00")) 4 else 2) else 1
        val keepTrailing = 2
        var seen = 0
        val out = StringBuilder(raw.length)
        for (c in raw) {
            if (c.isDigit()) {
                seen++
                val visible = seen <= keepLeading || seen > digitCount - keepTrailing
                out.append(if (visible) c else MASK)
            } else if (c == '+' || c == '*' || c == '#') {
                out.append(c)
            }
            // Trennzeichen (Leerzeichen, -, /, Klammern) fallen weg: Die Gruppierung verrät sonst
            // mehr, als nötig ist, und die Ausgabe wird kompakter.
        }
        return out.toString()
    }

    fun name(raw: CharSequence?): String {
        if (raw == null) return "null"
        if (raw.isEmpty()) return "\"\""
        val digest = MessageDigest.getInstance("SHA-256").run {
            update(salt)
            digest(raw.toString().toByteArray(Charsets.UTF_8))
        }
        val hash = digest.take(2).joinToString("") { "%02x".format(it) }
        return "N[${raw.codePointCount()}]#$hash"
    }

    fun uri(raw: String?): String {
        if (raw == null) return "null"
        val colon = raw.indexOf(':')
        if (colon <= 0) return number(raw)
        val scheme = raw.substring(0, colon)
        val rest = raw.substring(colon + 1)
        return when (scheme.lowercase()) {
            "tel", "voicemail" -> "$scheme:${number(rest.substringBefore(';'))}${paramsHint(rest)}"
            "sip", "sips" -> {
                val user = rest.substringBefore('@')
                val host = if ('@' in rest) "@" + rest.substringAfter('@').substringBefore(';') else ""
                "$scheme:${if (user.any { it.isDigit() }) number(user) else name(user)}$host"
            }
            else -> "$scheme:${name(rest)}"
        }
    }

    private val uriPattern = Regex("""\b(tel|sip|sips|voicemail):[^\s,)\]}>"']+""", RegexOption.IGNORE_CASE)

    /**
     * Rufnummern-Heuristik für freien Text: beginnt mit `+`, `00` oder `0` und hat mindestens 7
     * Ziffern, getrennt höchstens durch Leerzeichen, `-`, `/`, `.` oder Klammern. Bewusst NICHT
     * erfasst werden Folgen, die mit 1–9 beginnen (Epoch-Millis, PIDs, Byte-Größen), und Uhrzeiten
     * mit `:` – sonst würde das Log für die Diagnose unbrauchbar. Mit einer führenden 1–9 steht eine
     * Nummer nur in Logzeilen, die [number] ohnehin gezielt schwärzen muss.
     */
    private val numberPattern = Regex("""(?<![\w+])(?:\+|0)[\d][\d \-/().]{4,}\d(?!\w)""")

    fun freeText(text: String): String {
        if (text.isEmpty()) return text
        val withoutUris = uriPattern.replace(text) { uri(it.value) }
        return numberPattern.replace(withoutUris) { match ->
            val digits = match.value.count { it.isDigit() }
            if (digits >= 7) number(match.value) else match.value
        }
    }

    private fun paramsHint(rest: String): String =
        if (';' in rest) ";…" else ""

    private fun CharSequence.codePointCount(): Int = Character.codePointCount(this, 0, length)
}
