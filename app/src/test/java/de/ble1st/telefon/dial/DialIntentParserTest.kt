package de.ble1st.telefon.dial

import de.ble1st.telefon.dial.DialIntentParser.ACTION_CALL_BUTTON
import de.ble1st.telefon.dial.DialIntentParser.ACTION_DIAL
import de.ble1st.telefon.dial.DialIntentParser.ACTION_VIEW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DialIntentParserTest {
    @Test
    fun dialWithoutDataOpensEmptyDialpad() {
        assertEquals(DialRequest(""), DialIntentParser.parse(ACTION_DIAL, null, null))
    }

    @Test
    fun dialAndViewTelPrefillNumber() {
        assertEquals(DialRequest("+49301234567"), DialIntentParser.parse(ACTION_DIAL, "tel", "+49 30 1234567"))
        assertEquals(DialRequest("+49301234567"), DialIntentParser.parse(ACTION_VIEW, "TEL", "+49-30-1234567"))
    }

    @Test
    fun rfc3966ParametersAreStripped() {
        assertEquals(DialRequest("1234"), DialIntentParser.parse(ACTION_VIEW, "tel", "1234;phone-context=example.com"))
    }

    @Test
    fun pauseAndWaitCharactersSurvive() {
        assertEquals(DialRequest("0301234,5;6"), DialIntentParser.parse(ACTION_DIAL, "tel", "0301234,5;6"))
    }

    @Test
    fun hostileContentIsSanitized() {
        assertEquals(DialRequest("0900123"), DialIntentParser.parse(ACTION_VIEW, "tel", "0900\u202E123<script>"))
    }

    @Test
    fun voicemail() {
        assertEquals(DialRequest("", voicemail = true), DialIntentParser.parse(ACTION_VIEW, "voicemail", ""))
    }

    @Test
    fun callButtonOpensDialpad() {
        assertEquals(DialRequest(""), DialIntentParser.parse(ACTION_CALL_BUTTON, null, null))
    }

    @Test
    fun otherSchemesAndActionsAreIgnored() {
        assertNull(DialIntentParser.parse(ACTION_VIEW, "https", "//example.com"))
        assertNull(DialIntentParser.parse(ACTION_VIEW, "sip", "a@b"))
        assertNull(DialIntentParser.parse(ACTION_VIEW, null, null))
        assertNull(DialIntentParser.parse("android.intent.action.CALL", "tel", "112"))
        assertNull(DialIntentParser.parse(null, "tel", "112"))
    }
}
