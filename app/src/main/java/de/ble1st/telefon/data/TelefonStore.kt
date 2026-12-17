package de.ble1st.telefon.data

import android.content.ComponentName
import android.content.Context
import android.telecom.PhoneAccountHandle
import de.ble1st.telefon.R
import de.ble1st.telefon.calllog.CallLogGrouping
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.screening.PrefixRule
import de.ble1st.telefon.screening.RuleAction
import de.ble1st.telefon.screening.ScreeningConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Brücke zwischen der verschlüsselten Datenbank und dem Rest der App: hält Filter-Regeln,
 * SMS-Vorlagen und SIM je Kontakt als StateFlow im Speicher, damit Anruf-Filter und Wählen nicht
 * auf die Datenbank warten müssen. Wird in `TelefonApp.onCreate` gestartet (Öffnen auf IO).
 */
object TelefonStore {
    private const val TAG = "Store"
    private const val KEY_HIDDEN = "rule.hidden"
    private const val KEY_UNKNOWN = "rule.unknown"
    private const val KEY_SPOOFED = "rule.spoofed"
    private const val KEY_TEMPLATES_SEEDED = "templates.seeded"
    private const val KEY_VIBRATE_CONNECT = "pref.vibrate_connect"
    private const val KEY_PROXIMITY = "pref.proximity"
    const val MAX_TEMPLATE_LENGTH = 160

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private lateinit var appContext: Context

    private val _screening = MutableStateFlow<ScreeningConfig?>(null)
    /** null, solange die Datenbank noch nicht gelesen ist. */
    val screening: StateFlow<ScreeningConfig?> = _screening.asStateFlow()

    private val _templates = MutableStateFlow<List<SmsTemplateEntity>>(emptyList())
    val templates: StateFlow<List<SmsTemplateEntity>> = _templates.asStateFlow()

    /** Komfort-Einstellungen (Phase 7). Vorgabe bis zum Laden: Näherungssensor an, Vibrieren aus. */
    data class Prefs(val vibrateOnConnect: Boolean = false, val proximity: Boolean = true)

    private val _prefs = MutableStateFlow(Prefs())
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private val _contactSims = MutableStateFlow<Map<String, PhoneAccountHandle>>(emptyMap())
    val contactSims: StateFlow<Map<String, PhoneAccountHandle>> = _contactSims.asStateFlow()

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        appContext = context.applicationContext
        scope.launch {
            try {
                val db = TelefonDatabase.get(appContext)
                seedTemplates(db)
                db.config().observeAll().onEach { list ->
                    val map = list.associate { it.key to it.value }
                    _prefs.value = Prefs(
                        vibrateOnConnect = map[KEY_VIBRATE_CONNECT] == "1",
                        proximity = map[KEY_PROXIMITY] != "0",
                    )
                }.launchIn(scope)
                combine(db.config().observeAll(), db.prefixRules().observeAll()) { config, prefixes -> toConfig(config, prefixes) }
                    .onEach {
                        _screening.value = it
                        TLog.i(TAG, "Filter-Regeln: unterdrückt=${it.hidden} unbekannt=${it.unknown} gefälscht=${it.spoofed} Vorwahlen=${it.prefixes.size}")
                    }
                    .launchIn(scope)
                db.smsTemplates().observeAll().onEach { _templates.value = it }.launchIn(scope)
                db.contactSim().observeAll().onEach { list ->
                    _contactSims.value = list.mapNotNull { e ->
                        ComponentName.unflattenFromString(e.component)?.let { e.numberKey to PhoneAccountHandle(it, e.accountId) }
                    }.toMap()
                    TLog.d(TAG, "SIM je Kontakt: ${list.size} Nummer(n)")
                }.launchIn(scope)
            } catch (t: Throwable) {
                // Ohne Datenbank laufen Anrufe trotzdem: Filter erlaubt alles, Vorlagen fehlen.
                TLog.e(TAG, "Datenbank nicht verfügbar – Filter bleibt aus", t)
                _screening.value = ScreeningConfig()
            }
        }
    }

    /** Für den Anruf-Filter: aktueller Stand, notfalls direkt aus der Datenbank. */
    suspend fun screeningNow(context: Context): ScreeningConfig {
        _screening.value?.let { return it }
        val db = TelefonDatabase.get(context)
        return toConfig(db.config().all(), db.prefixRules().all())
    }

    fun setRule(which: Rule, action: RuleAction) = write("Regel $which → $action") {
        it.config().put(ConfigEntry(which.key, action.ordinal.toString()))
    }

    fun setVibrateOnConnect(on: Boolean) = write("Vibrieren beim Verbinden → $on") {
        it.config().put(ConfigEntry(KEY_VIBRATE_CONNECT, if (on) "1" else "0"))
    }

    fun setProximity(on: Boolean) = write("Näherungssensor → $on") {
        it.config().put(ConfigEntry(KEY_PROXIMITY, if (on) "1" else "0"))
    }

    fun addPrefix(prefix: String, action: RuleAction) = write("Vorwahl-Regel hinzugefügt ($action)") {
        it.prefixRules().insert(PrefixRuleEntity(prefix = prefix, action = action.ordinal))
    }

    fun removePrefix(id: Long) = write("Vorwahl-Regel #$id entfernt") { it.prefixRules().delete(id) }

    fun addTemplate(text: String) = write("SMS-Vorlage hinzugefügt") {
        it.smsTemplates().insert(SmsTemplateEntity(text = text.take(MAX_TEMPLATE_LENGTH), position = _templates.value.size))
    }

    fun updateTemplate(id: Long, text: String) = write("SMS-Vorlage #$id geändert") { it.smsTemplates().update(id, text.take(MAX_TEMPLATE_LENGTH)) }

    fun deleteTemplate(id: Long) = write("SMS-Vorlage #$id gelöscht") { it.smsTemplates().delete(id) }

    /** Standard-SIM für alle [numbers] eines Kontakts setzen; null = wieder Telecom fragen lassen. */
    fun setContactSim(numbers: List<String>, handle: PhoneAccountHandle?) {
        val keys = numbers.map(CallLogGrouping::numberKey).filter { it.isNotEmpty() }.distinct()
        if (keys.isEmpty()) return
        write("SIM je Kontakt für ${keys.size} Nummer(n) → ${if (handle == null) "fragen" else "fest"}") { db ->
            if (handle == null) db.contactSim().deleteAll(keys)
            else db.contactSim().putAll(keys.map { ContactSimEntity(it, handle.componentName.flattenToString(), handle.id) })
        }
    }

    fun contactSim(number: String): PhoneAccountHandle? =
        CallLogGrouping.numberKey(number).takeIf { it.isNotEmpty() }?.let { _contactSims.value[it] }

    enum class Rule(val key: String) { HIDDEN(KEY_HIDDEN), UNKNOWN(KEY_UNKNOWN), SPOOFED(KEY_SPOOFED) }

    private fun write(what: String, block: suspend (TelefonDatabase) -> Unit) {
        scope.launch {
            try {
                block(TelefonDatabase.get(appContext))
                TLog.i(TAG, what)
            } catch (t: Throwable) {
                TLog.e(TAG, "Speichern fehlgeschlagen: $what", t)
            }
        }
    }

    private fun toConfig(config: List<ConfigEntry>, prefixes: List<PrefixRuleEntity>): ScreeningConfig {
        val map = config.associate { it.key to it.value }
        fun rule(key: String) = RuleAction.fromStored(map[key]?.toIntOrNull() ?: 0)
        return ScreeningConfig(
            hidden = rule(KEY_HIDDEN),
            unknown = rule(KEY_UNKNOWN),
            spoofed = rule(KEY_SPOOFED),
            prefixes = prefixes.map { PrefixRule(it.id, it.prefix, RuleAction.fromStored(it.action)) },
        )
    }

    /** Beim ersten Start drei Vorlagen anlegen – danach nie wieder (auch nicht, wenn alle gelöscht sind). */
    private suspend fun seedTemplates(db: TelefonDatabase) {
        if (db.config().all().any { it.key == KEY_TEMPLATES_SEEDED }) return
        val defaults = appContext.resources.getStringArray(R.array.sms_template_defaults)
        defaults.forEachIndexed { i, text -> db.smsTemplates().insert(SmsTemplateEntity(text = text, position = i)) }
        db.config().put(ConfigEntry(KEY_TEMPLATES_SEEDED, "1"))
        TLog.i(TAG, "${defaults.size} Standard-SMS-Vorlagen angelegt")
    }
}
