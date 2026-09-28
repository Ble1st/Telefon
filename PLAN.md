# Telefon – Umsetzungsplan

Stand: 2026-09-28. Ziel: eine FOSS-Telefon-App, die **als Standard-Telefon-App (ROLE_DIALER)** SIM-Anrufe vollständig abwickelt. Sie läuft ab Android 15 und nutzt Material 3 Expressive.
**Nicht Teil dieses Plans: SIP/VoIP (Linphone/Asterisk).** Das kommt später mit einem eigenen Konzept. Die Architektur hält die Tür dafür offen (siehe Entscheidung 4).

## Leitplanken

- **Nur Oberfläche, keine Anruflogik.** Die App implementiert `InCallService`. Die Anrufe selbst macht der Telephony-ConnectionService des Systems.
- **Kein `INTERNET`.** Im Manifest mit `tools:node="remove"` ausgeschlossen, wie bei Nachrichten. Ohne Tracking, ohne Play Services, ohne Online-Anruferkennung.
- **Notrufe haben Vorrang vor allem.** Nie blockieren, filtern oder umleiten. Angerufen wird immer über `TelecomManager.placeCall()`, nie über `ACTION_CALL`. Notrufe übernimmt die vorinstallierte Telefon-App.
- **Logging zuerst und ausführlich, aber mit Redaktion.** Nummern und Namen landen nie im Klartext im Log (siehe Logging-Konzept).
- **Fremde Eingaben bereinigen.** Anzeigename, CNAP-Name und Nummer kommen vom Netz bzw. vom Anrufer und sind potenziell manipuliert.
- **Du testest am Gerät.** Jede Phase endet mit einem Build, den ich prüfe (Unit-Tests, Lint), und einer **Testkarte**: Aktion → erwartetes Verhalten → Log-Zeilen.
- **Die Konventionen der Suite übernehmen:** Kotlin 2.4.20, AGP 9.4.0, compile/targetSdk 37, Compose, Release-Signing ohne Rückfall auf den Debug-Key, `SECURE_WINDOW` per BuildConfig, SQLCipher und Keystore nach dem Muster `DatabaseKeyStore`, aber ohne Legacy-Migration.

## Eckdaten

| | |
|---|---|
| Paket / applicationId | `de.ble1st.telefon` |
| minSdk / target / compile | 35 / 37 / 37 |
| UI | Compose, Material 3 **1.5.0-alpha** (festgepinnt), weil `MaterialExpressiveTheme` in 1.4.0 (aus BOM 2026.09.00) noch intern ist. Plan B: der Shapes-Nachbau wie in Nachrichten |
| Testgerät | SM-A156B (Android 16). Ein zweites Telefon als Anrufer ist nötig |
| Referenz-Code (nur lesen) | `referenz/`: Fossify Phone (GPL-3.0, aktiv), LineageOS Dialer (Randfälle), Google `platform-samples/telecom` |

## Architekturentscheidungen

### 1. Ein InCallService als einzige Quelle für den Anrufzustand
`TelefonInCallService` hält die `android.telecom.Call`-Objekte und spiegelt sie in einen `CallRepository` (`StateFlow<List<CallUi>>`). Die Oberfläche (Activity, Benachrichtigung, Klingelton) liest nur daraus und steuert über `CallCommands`. Niemand außer dem Repository fasst `Call` direkt an.
**Warum:** ein Ort für die Logs, für Tests (ein Fake-Repository für die UI) und später für SIP. SIP-Anrufe aus Core-Telecom landen dann im selben Repository.

### 2. `onBind` darf nie scheitern
Wenn das Binden fehlschlägt, fällt Android auf die Samsung-Telefon-App zurück. Deshalb:
- im InCallService nichts Schweres beim Start: keine Datenbank, keine Kontaktabfrage im Hauptthread,
- jede Ausnahme in Callbacks fangen und loggen,
- `Thread.setDefaultUncaughtExceptionHandler` schreibt noch ins Log.

### 3. Den Klingelton spielt die App selbst (`IN_CALL_SERVICE_RINGING`)
Dafür haben wir volle Kontrolle über Klingeltöne pro Kontakt, Vibrationsmuster, lautloses Klingeln und Bitte nicht stören.
**Pflicht dabei:**
- `Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB` (API 34) und `NotificationManager.matchesCallFilter()` beachten,
- `Call.EXTRA_SILENT_RINGING_REQUESTED` beachten,
- `onSilenceRinger()` umsetzen (Lautstärketaste, Ein-/Aus-Taste).
**Plan B**, falls das auf Samsung Probleme macht: Metadatum weglassen, dann klingelt Telecom.

### 4. SIP bleibt anschließbar, wird aber nicht gebaut
Kein Linphone und keine Build-Variante jetzt. Offen halten wir es nur über drei Dinge:
- das abstrakte `CallUi`-Modell mit einer Quelle `SIM(subId)` bzw. später `SIP(account)`,
- das Metadatum `INCLUDE_SELF_MANAGED_CALLS`, das wir erst mit SIP setzen,
- die eigene verschlüsselte Datenbank für Zusatzdaten.

### 5. Plattform-Telefonnummern statt libphonenumber
Wir nutzen `PhoneNumberUtils` (Formatieren, Vergleichen, `isEmergencyNumber` über `TelephonyManager`). Das spart eine große Abhängigkeit. Reicht es für die T9-Suche oder die Normalisierung nicht, kommt libphonenumber (Apache-2.0) später nach.

### Struktur
```
app/src/main/java/de/ble1st/telefon/
  log/          TLog, LogSystem, Redact, SessionHeader, LogExporter, Crash-Handler
  telecom/      TelefonInCallService, CallRepository, CallCommands, CallUi, Ringer,
                AudioEndpoints, DialerRole, PhoneAccounts, EmergencyGuard
  notify/       CallNotifications (CallStyle), MissedCallNotifier, Kanäle
  dial/         Wählen: DialIntentParser, Mmi, T9
  calllog/      CallLogRepository (System-CallLog), Gruppierung
  contacts/     ContactLookup (PhoneLookup, Foto, Klingelton), Favoriten
  block/        BlockedNumbers (BlockedNumberContract), ScreeningService (Phase 6)
  data/         eigene SQLCipher-DB (Notizen, Regeln, SMS-Vorlagen), DatabaseKeyStore
  security/     CallerTextSanitizer, OverlayGuard
  ui/           theme/, onboarding/, dialpad/, incall/, calllog/, contacts/, settings/, logs/
```

## Logging-Konzept (Phase 0)

- **Eine Session-Datei** `files/logs/session-<ts>.log` im Zeilenformat von Silberling, mit Rotation. Dazu ein logcat-Mitschnitt des eigenen Prozesses und ein Crash-Handler.
- **Mit ApplicationExitInfo** wird beim Start protokolliert, warum der Prozess beim letzten Mal beendet wurde. Das ist wichtig, weil Telecom den InCallService bindet und wieder löst.
- **Kein Rust nötig.** Es gibt keine eigene native Logik, die Senke ist reines Kotlin (Aufbau wie `FallbackLog`). Kommt später nativer Code, dann in Rust.
- **Redaktion (`Redact`) läuft vor dem Schreiben:**
  - Nummern → `+49•••••23` (Ländervorwahl und die letzten 2 Ziffern bleiben),
  - Namen → `N[7]#a3f1` (Länge plus kurzer Hash pro Sitzung, damit man Anrufe im Log zuordnen kann, ohne den Namen zu sehen),
  - `tel:`/`sip:`-URIs werden erkannt,
  - `Call.toString()` und `Bundle`-Extras werden **nie** ungefiltert geloggt.
- **Was protokolliert wird:**
  - jeder Callback des InCallService und von `Call.Callback` (Zustand, Capabilities und Properties als Klartext-Flags, Disconnect-Cause, PhoneAccount-Handle, Verifikationsstatus),
  - jeder Befehl aus der Oberfläche und sein Ergebnis,
  - Audio-Endpoints und Stummschaltung,
  - Entscheidungen des Klingeltons (warum er klingelt oder nicht),
  - Benachrichtigungen (gepostet, aktualisiert, entfernt),
  - Status der Rolle und der Permissions,
  - Näherungssensor.
- **Log-Tab:** Live-Ansicht, Marker setzen, Logs teilen (ZIP), Level umschalten. Der Tab liegt in den Einstellungen und ist nicht prominent.

## Test-Workflow

- Hier geht **Kabel-adb** (anders als bei Silberling). logcat ist also zusätzlich verfügbar. Trotzdem muss jede Phase allein über die App-Logs auswertbar sein.
- Ein zweites Telefon ist nötig. Für manche Phasen braucht es zwei SIMs oder einen zweiten Anrufer (Anklopfen, Konferenz).
- **Sicherheitsnetz:** Die Samsung-Telefon-App bleibt installiert. Zurück geht es über Einstellungen → Apps → Standard-Apps → Telefon-App. Stürzt unser InCallService ab, übernimmt Telecom automatisch.
- **Anruf-Simulator (nur Debug-Build, `app/src/debug/`).** Ein eigener verwalteter ConnectionService mit dem Konto „Telefon-Simulator“ (nur eingehend; ausgehende Anrufe darüber scheitern, Notrufnummern lehnt er ab). So lassen sich Klingeln, Screening, Sperrliste, verpasste Anrufe, Annehmen/Halten/Auflegen ohne echten Anruf testen:
  - einmalig: `adb shell am broadcast -a de.ble1st.telefon.debug.SIM_REGISTER -n de.ble1st.telefon/.debug.SimCallReceiver`, dann `adb shell telecom set-phone-account-enabled de.ble1st.telefon/de.ble1st.telefon.debug.SimConnectionService sim 0`
  - Anruf: `adb shell am broadcast -a de.ble1st.telefon.debug.SIM_INCOMING -n de.ble1st.telefon/.debug.SimCallReceiver --es number +4930123456 --es name "Max Test"` (optional `--ez hidden true`, `--es verstat failed|passed`)
  - Gegenseite legt auf: `… -a de.ble1st.telefon.debug.SIM_HANGUP …` (klingelnd → verpasst, sonst beendet)
  - Receiver ist mit `android.permission.DUMP` geschützt, also nur per adb auslösbar. „Mit Nachricht ablehnen“ **nicht** damit testen: Telecom verschickt die SMS über die SIM, egal von welchem Konto der Anruf kam.
- **Notruf nie echt testen.** Nur die Erkennung prüfen: `112` eintippen → Hinweis in der Oberfläche plus Log, **nicht** wählen. Wählen mit einer Notrufnummer nur mit ausdrücklichem Testmodus des Netzes, sonst gar nicht.

---

## Phasen

### Phase 0 – Fundament — 🔧 umgesetzt 2026-09-28 (Build, 35 Unit-Tests und Lint grün, kein INTERNET im APK), am Gerät noch nicht getestet
**Umgesetzt:**
- Gradle-Projekt nach Suite-Muster (Versionskatalog, Signing-Check, R8, `SECURE_WINDOW`), material3 **1.5.0-alpha29** mit echtem `MaterialExpressiveTheme` und `MotionScheme.expressive()`.
- Manifest: `INTERNET`/`ACCESS_NETWORK_STATE` per `tools:node="remove"`, `allowBackup=false` plus Regeln, `intentMatchingFlags="enforceIntentFilter"` (greift ab API 36), `enableOnBackInvokedCallback`, `telephony` ist Pflicht.
- **Logging:**
  - `log/TLog` → `LogWriter`: eigener Schreib-Thread, damit die InCallService-Callbacks im Main-Thread keine Platten-I/O machen; fsync ab WARN und bei `flush()`; Rotation bei 8 MiB,
  - `LogSystem`: Crash-Handler, Aufräumen ab 64 MiB, Level-Umschalter,
  - `SessionHeader` mit Telefonie-Stand (`telecom/TelecomStatus`: Rollen, Standard-Dialer, Modems, PhoneAccounts mit gehashter ID, FSI, Bitte nicht stören, Berechtigungen),
  - `ExitReasonReporter`, `LogcatCapture` (auch dort geschwärzt), `LogExporter` (ZIP), Log-Viewer.
- **`log/Redact`**: Nummer (`+49•••••••23`), Name (`N[len]#hash` mit Sitzungs-Salz), URI, freier Text als Sicherheitsnetz auf **jeder** Zeile. Mit Tests, auch dafür, dass PIDs, Epoch-Zeiten und Größen stehen bleiben.
- **`security/CallerTextSanitizer`**: Bidi- und unsichtbare Zeichen entfernen, NFC, Leerraum zusammenfassen, Kürzen nach Graphemen (keine zerrissenen Emoji), Warnung bei gemischtem Latein und Kyrillisch/Griechisch, `sanitizeNumber`. Mit Tests.
- Oberfläche: `NavigationSuiteScaffold` (Leiste bzw. Rail ab 600 dp) mit Favoriten/Anrufliste/Kontakte als Platzhalter, großer Wählen-FAB, Einstellungen (Status, Protokoll, Über), Edge-to-Edge, StrictMode im Debug.

**Testkarte Phase 0** (`./gradlew :app:installDebug`):
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | App „Telefon“ starten | Hörer-Icon (auch monochrom), Tab Anrufliste, Leiste mit 3 Tabs, dynamische Farben | `===== Telefon Sitzung …`, `Application.onCreate abgeschlossen` |
| 2 | Wählen-FAB, dann Zurück-Geste | Platzhalter „Wähltastatur … Phase 3“, Predictive-Back-Animation | `Tab →`, `lifecycle` |
| 3 | Zahnrad → Einstellungen | Standard-Telefon-App **Nein**, Anruf-Filter **Nein**, Vollbild Ja/Nein | `Status gelesen: dialer=false screening=false fsi=…` |
| 4 | Protokoll öffnen | Kopf mit `--- Telefonie ---`: `Rolle DIALER: false`, `Standard-Dialer laut Telecom: com.samsung.android.dialer` (o. ä.), `PhoneAccounts: unbekannt (READ_PHONE_STATE fehlt)` | – |
| 5 | Marker „Test 0170 1234567“ | Zeile erscheint **geschwärzt** | `USER MARK: Test 0••••••••67` |
| 6 | Logs teilen | ZIP `telefon-logs-SM-A156B-….zip` im Share-Sheet | `Log-Export fertig` |
| 7 | ⋮ → Absturz-Tests → Kotlin, dann neu starten | App stürzt ab, danach normal | alt: `UNCAUGHT EXCEPTION`; neu: `Prozessende …: CRASH` |
| 8 | Querformat, Dunkelmodus, Schriftgröße max. | Nichts abgeschnitten, Leiste bzw. Rail passt | – |
| 9 | Screenshot | geht (Debug); im Release gesperrt | – |

### Phase 1 – Rolle und erste Bindung (der Kern-Risikotest) — 🔧 umgesetzt 2026-09-28 (Build, 53 Unit-Tests und Lint grün), am Gerät noch nicht getestet
- Manifest:
  - `ACTION_DIAL` (ohne Daten und mit `tel:`), `ACTION_VIEW` für `tel:`/`voicemail:`, `CALL_BUTTON`,
  - InCallService (`BIND_INCALL_SERVICE`, **exported=true**, `IN_CALL_SERVICE_UI`, `IN_CALL_SERVICE_RINGING`),
  - Receiver für `ACTION_DEFAULT_DIALER_CHANGED`.
- Einrichtung:
  - Erklärung, dann `RoleManager.createRequestRoleIntent(ROLE_DIALER)`.
  - Direkt danach **`ROLE_CALL_SCREENING`** anfragen (Entscheidung vom 28.09.). Dazu kommt schon jetzt ein minimaler `TelefonScreeningService`, der alles durchlässt und nur loggt. Die Regeln folgen in Phase 6.
  - Danach die Permissions prüfen: `READ_CONTACTS`, `READ_CALL_LOG`/`WRITE_CALL_LOG`, `READ_PHONE_STATE`, `CALL_PHONE`, `POST_NOTIFICATIONS`, `USE_FULL_SCREEN_INTENT`. Nur anfragen, was die Rolle nicht schon gewährt hat.
  - Wird die Rolle entzogen, zeigt die App das an.
- `TelefonInCallService` + `CallRepository` in minimaler Form. Alles wird geloggt, Anrufe werden nur in einer einfachen Activity angezeigt, dazu die Knöpfe Annehmen, Ablehnen, Auflegen.
- `DialIntentParser`: `tel:`-URIs aus fremden Intents strikt parsen, nur Ziffern, `+ * # , ;` erlauben. Unit-Tests.

**Umgesetzt (Abweichungen vom Plan fett):**
- `telecom/TelefonInCallService`: jeder Callback in `safe {}`, `onBind` gibt immer den Binder der Oberklasse zurück, Audio-Callbacks (Endpoint/Mute) werden schon protokolliert und gespeichert. Startet `ui/incall/InCallActivity` direkt (InCallService darf Activities aus dem Hintergrund starten).
- `telecom/CallRepository`: einziger Zugriff auf `android.telecom.Call`, `StateFlow<List<CallUi>>`, Befehle Annehmen/Ablehnen (`REJECT_REASON_DECLINED`)/Auflegen, Callback-Logging (Details nur bei Änderung).
- `telecom/CallUi` + `RawCall`: Abbild ohne Android, Konstanten per Test gegen android.jar geprüft; Nummer und Namen bereinigt, Kontaktname vor Netz-Name, Netz-Name nur bei `PRESENTATION_ALLOWED`, Homoglyphen-Hinweis, STIR/SHAKEN.
- `telecom/CallDescriber`: vollständige, geschwärzte Logzeilen (Capabilities/Properties als Klartext, Extras nur als Schlüssel, PhoneAccount-ID gehasht).
- `telecom/TelefonScreeningService`: lässt alles durch, protokolliert, antwortet immer (finally).
- Einrichtung (`ui/setup`): Rolle DIALER → Rolle CALL_SCREENING → fehlende Berechtigungen → Vollbild-Einstellung; öffnet sich bei jedem Fortsetzen, solange die App nicht Standard ist und du nicht „Später“/Zurück gewählt hast.
- `dial/DialIntentParser` (DIAL, VIEW `tel:`/`voicemail:`, CALL_BUTTON; wählt nie selbst) + minimale Nummerneingabe (`ui/dial/DialScreen`) → `OutgoingCalls.place` → `placeCall`.
- **Ohne `IN_CALL_SERVICE_RINGING`**: Bis zum eigenen Klingelton (Phase 2) klingelt Telecom – sonst wären eingehende Anrufe stumm.
- **Keine Anruf-Benachrichtigung** bis Phase 2; als Weg zurück in den Anruf gibt es das Banner „Zurück zum Anruf“ in der Hauptansicht.
- **`ACTION_DEFAULT_DIALER_CHANGED` nur dynamisch** in der MainActivity registriert (Manifest-Empfänger bekommen implizite Broadcasts nicht); maßgeblich ist der RoleManager-Stand bei jedem onResume.

**Testkarte Phase 1** (Zweitgerät als Anrufer nötig; vorher Marker setzen erleichtert das Lesen):
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | App frisch starten | Einrichtung öffnet sich | `Nicht Standard-Telefon-App → Einrichtung`, `Status (resume): dialer=false …` |
| 2 | Schritt 1 „Festlegen“ | System-Dialog, Telefon wählen → Schritt 1 ✓ | `Fordere Rolle DIALER an`, `Rollen-Dialog beendet, resultCode=-1`, `dialer=true` |
| 3 | Schritt 2 „Erlauben“ | Dialog Anruf-Filter/Spam-App → ✓ | `resultCode=-1`, `screening=true` |
| 4 | Schritt 3 / 4 | fehlende Berechtigungen erteilen; Vollbild-Einstellung öffnet sich | `Berechtigungs-Dialog: …` |
| 5 | Samsung-Einstellungen → Standard-Apps → Telefon-App | zeigt „Telefon“ | beim nächsten Start im Kopf: `Rolle DIALER: true`, `Standard-Dialer laut Telecom: de.ble1st.telefon` |
| 6 | Zweitgerät ruft an (Handy **entsperrt**) | Telecom klingelt, unser Anruf-Bildschirm mit Nummer/Name, „Eingehender Anruf“ | `onBind`, `onScreenCall` (nur bei Nummer ohne Kontakt), `Anruf hinzugefügt: … state=RINGING dir=IN`, `InCallActivity gestartet` |
| 7 | Annehmen, 10 s reden, Auflegen | Timer läuft, nach Auflegen schließt der Bildschirm | `Befehl answer`, `onStateChanged → ACTIVE`, `Audio-Ausgang → EARPIECE`, `Befehl disconnect`, `DISCONNECTED cause=LOCAL`, `Anruf entfernt`, `onUnbind` |
| 8 | Zweitgerät ruft an, **Ablehnen** | Anrufer hört besetzt/Mailbox | `Befehl reject`, `cause=REJECTED` |
| 9 | Anruf bei **gesperrtem** Handy | Anruf-Bildschirm über dem Sperrbildschirm (Risiko – ohne Vollbild-Benachrichtigung evtl. nur Klingeln; dann bitte Log schicken) | `InCallActivity gestartet` oder Fehlermeldung |
| 10 | Während eines Anrufs Home drücken, App öffnen | Banner „Zurück zum Anruf“ bringt den Anruf-Bildschirm zurück | `Zurück zum Anruf` |
| 11 | Wählen-FAB → eigene Nummer des Zweitgeräts → Anrufen | Zweitgerät klingelt; bei zwei SIMs fragt Telecom nach der SIM (Anzeige „SIM wählen …“ – Auswahl kommt erst in Phase 3, notfalls vorher Standard-SIM festlegen) | `placeCall tel:+49•••…`, `state=DIALING dir=OUT`, `ACTIVE` |
| 12 | Im Browser einen `tel:`-Link antippen (z. B. Kontaktseite) | Wählen öffnet sich **vorbefüllt**, ruft aber nicht selbst an | `Intent android.intent.action.VIEW data=tel:… → Wählen(…)` |
| 13 | `112` eintippen | **Nicht anrufen!** Nur prüfen, dass nichts automatisch passiert | – |
| 14 | Rolle in den Samsung-Einstellungen zurück auf Samsung, App öffnen | Einrichtung erscheint wieder | `dialer=false`, `ACTION_DEFAULT_DIALER_CHANGED` (falls App lief) |

### Phase 2 – Eingehender und laufender Anruf, vollständig — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- **Klingelton (`Ringer`):**
  - Klingelton vom Kontakt (`CUSTOM_RINGTONE`) oder vom System,
  - Vibration mit `VibratorManager`, abgestimmt auf den Klingelmodus,
  - Bitte nicht stören, lautloses Klingeln und `onSilenceRinger` (siehe Entscheidung 3),
  - Audio-Fokus bzw. Audio-Attribut `USAGE_NOTIFICATION_RINGTONE`.
- **Benachrichtigungen:**
  - `CallStyle.forIncomingCall` mit `Person` und Full-Screen-Intent. Vorher `canUseFullScreenIntent()` prüfen, sonst Hinweis und `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`,
  - `CallStyle.forOngoingCall` (nicht wegwischbar),
  - Kanäle „Eingehend“ (HIGH) und „Laufend“ (DEFAULT),
  - alle PendingIntents `FLAG_IMMUTABLE`, explizit und nicht exportiert.
- **Anruf-Bildschirm:**
  - `showWhenLocked`/`turnScreenOn`, Näherungssensor (`PROXIMITY_SCREEN_OFF_WAKE_LOCK`),
  - Timer, Zustand, Anrufer (bereinigt, mit Kontaktfoto über `Details.getContactPhotoUri`),
  - Stummschalten (`setMuted`/`onMuteStateChanged`),
  - **Audio-Ausgang** über `getCurrentCallEndpoint`, `onAvailableCallEndpointsChanged` und `requestCallEndpointChange` (Hörmuschel, Lautsprecher, Kabel-Headset, Bluetooth, Hörgeräte bzw. LE Audio),
  - Halten und Fortsetzen, DTMF-Tastatur (`playDtmfTone`/`stopDtmfTone`), `onPostDialWait` mit Rückfrage,
  - Ablehnen mit `REJECT_REASON_DECLINED`.
- **Schutz vor Overlays:** `setHideOverlayWindows(true)`, `filterTouchesWhenObscured` auf Annehmen/Ablehnen, Wisch- statt Tipp-Geste zum Annehmen bei gesperrtem Gerät.
- **Anzeige der Anrufer-Identität:**
  - STIR/SHAKEN (`getCallerNumberVerificationStatus`),
  - unterdrückte Nummer (`Details.getHandlePresentation`),
  - geschäftliche Anruferkennung (`EXTRA_ASSERTED_DISPLAY_NAME`, `EXTRA_IS_BUSINESS_CALL`).
- Anzeige der Disconnect-Cause (besetzt, abgelehnt, kein Netz …) für 2 s, danach schließen.

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- `telecom/Ringer`: Entscheidungskette Anruf-Filter-Stille → DND (Telecom-Extra; sonst `matchesCallFilter` auf IO mit 1,5 s Zeitlimit; ohne READ_CONTACTS bei aktivem DND still) → Klingelmodus/Lautstärke/„Beim Klingeln vibrieren“ → Kontakt-Klingelton (`contacts/ContactLookup`) bzw. Standard. `Ringtone` (Loop, `USAGE_NOTIFICATION_RINGTONE`) + Vibration (`USAGE_RINGTONE`). **Anklopfton** (`ToneGenerator`, alle 4 s) statt Klingelton, wenn schon telefoniert wird. Manifest jetzt mit `IN_CALL_SERVICE_RINGING`.
- `notify/CallNotifier`: CallStyle eingehend (HIGH, Kanal stumm, FSI) und laufend (DEFAULT, Chronometer, privat mit öffentlicher Version). **Die laufende Benachrichtigung trägt ebenfalls einen FSI** – CallStyle verlangt FGS oder FSI; auf einem DEFAULT-Kanal startet SystemUI ihn nie. „Annehmen“ → Activity (Trampolin-Verbot), „Ablehnen“/„Auflegen“ → nicht exportierter `NotificationActionReceiver`.
- `TelefonInCallService`: eingehend nur über die Benachrichtigung; **Activity direkt nur, wenn Benachrichtigungen oder FSI nicht erlaubt sind**. Ausgehend sofort Activity.
- `InCallActivity`: `setHideOverlayWindows(true)` (+ `HIDE_OVERLAY_WINDOWS`), `filterTouchesWhenObscured` auf dem ganzen Fenster, Näherungssensor nur bei Hörmuschel (freigegeben mit `RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY`), **Lautstärketaste beim Klingeln → `TelecomManager.silenceRinger`**.
- `InCallScreen`: Kontaktfoto (IO, verkleinert), Präsentation (unterdrückt, Münztelefon, nicht verfügbar), Geschäftskennung nur bei `EXTRA_IS_BUSINESS_CALL` und nie vor dem eigenen Kontakt, **Wischen zum Annehmen/Ablehnen bei gesperrtem Gerät** (TalkBack: Custom Actions), Stumm/Tastatur/Audio/Halten, Audio als Umschalter (nur Hörmuschel + Lautsprecher) oder Bottom-Sheet (Bluetooth-Namen bereinigt), DTMF (gedrückt halten = Ton, Ziffern nie im Log), Rückfrage bei `onPostDialWait`, Disconnect-Grund 2 s (`CallRepository.ended`).

**Testkarte Phase 2** (Zweitgerät als Anrufer; vorher Marker setzen):
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | Update installieren, App öffnen, Einrichtung Schritt 4 | Vollbild erlaubt | Kopf: `canUseFullScreenIntent: true` |
| 2 | Anruf, Handy **entsperrt** | Heads-up im CallStyle (Annehmen/Ablehnen), **unser** Klingelton + Vibration | `Eingehend: Anzeige über Benachrichtigung/Vollbild`, `Benachrichtigung eingehend … fsiErlaubt=true`, `Klingel-Entscheidung …: Ton=true Vibration=… – Klingelmodus normal …`, `Klingelton läuft` |
| 3 | In der Heads-up „Ablehnen“ | Klingeln stoppt, Anrufer wird abgewiesen | `Aktion de.ble1st.telefon.action.DECLINE`, `Befehl reject`, `Klingeln beendet` |
| 4 | Anruf, Handy **gesperrt**, Bildschirm aus | Bildschirm geht an, Anruf-Bildschirm mit **Schieberegler** | `InCallActivity onCreate action=…SHOW_CALL` |
| 5 | Regler nur halb ziehen, loslassen | springt zurück, nichts passiert | `Wischen abgebrochen bei … %` |
| 6 | Regler ganz nach rechts | angenommen, Timer läuft | `Wischen → Annehmen`, `Befehl answer`, `ACTIVE` |
| 7 | Handy ans Ohr | Bildschirm aus, beim Wegnehmen wieder an | `Näherungssensor aktiv` / `frei` |
| 8 | Lautsprecher antippen, nochmal | Umschalten Hörmuschel ↔ Lautsprecher; Näherungssensor aus bei Lautsprecher | `requestCallEndpointChange → SPEAKER`, `Audio-Ausgang → SPEAKER`, `Näherungssensor frei (kein Hörmuschel-Gespräch)` |
| 9 | Bluetooth-Headset verbinden, Audio antippen | Auswahlliste mit Headset-Namen | `Verfügbare Audio-Ausgänge: …BLUETOOTH…` |
| 10 | Stumm | Gegenseite hört nichts | `setMuted(true)`, `Stummschaltung → true` |
| 11 | Halten / nochmal | Gegenseite hört Wartemusik/Stille, Zustand „Gehalten“ | `Befehl hold`, `HOLDING`, `Befehl unhold` |
| 12 | Tastatur, Hotline-Menü mit Ziffern bedienen | Hotline reagiert; Ziffern stehen auf dem Bildschirm, **nicht** im Log | `Befehl playDtmf`/`stopDtmf` ohne Ziffer |
| 13 | Home drücken | laufende Benachrichtigung mit Dauer + Auflegen; Tippen bringt den Bildschirm zurück | `Benachrichtigung laufend` |
| 14 | Gegenseite legt auf | „Beendet“ bzw. Grund 2 s sichtbar, dann schließt der Bildschirm | `Anruf entfernt`, `Keine Anrufe mehr – beende Anruf-Bildschirm` |
| 15 | Anruf, beim Klingeln **Lautstärketaste** | Klingeln verstummt, Anruf klingelt weiter optisch | `Lautstärketaste beim Klingeln → silenceRinger`, `onSilenceRinger`, `Klingeln beendet … stummgeschaltet` |
| 16 | Bitte nicht stören an (Kontakt nicht ausgenommen), Anruf | still, nur Benachrichtigung | `Klingel-Entscheidung …: Ton=false … Bitte nicht stören …` |
| 17 | Klingelmodus Vibration / lautlos | nur Vibration / still | `Klingelmodus vibrieren` / `lautlos` |
| 18 | Anruf mit unterdrückter Nummer | „Unterdrückte Nummer“ | `presentation=RESTRICTED` |
| 19 | Während eines Gesprächs ruft ein Dritter an | Anklopfton im Hörer statt Klingelton | `Anklopfen id=…: Anklopfton statt Klingelton` |
| 20 | Nummer mit `;1234` wählen (z. B. Mailbox + PIN) | nach Verbinden Rückfrage „Weitere Ziffern senden?“ | `onPostDialWait (Rest: 4 Zeichen)`, `postDialContinue(true)` |
| 21 | Bildschirm-Overlay-App (z. B. Bubble) aktiv, Anruf | Overlay verschwindet auf dem Anruf-Bildschirm | – |

### Phase 3 – Wählen, SIM-Auswahl, Sondercodes — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- **Wähltastatur** (M3 Expressive, große Tasten, Haptik, lange Taste `0` → `+`, `1` → Mailbox), Einfügen mit Bereinigung, Formatieren während der Eingabe (`PhoneNumberUtils`).
- **Wählen** nur über `placeCall`. **Mehrere SIMs:**
  - `STATE_SELECT_PHONE_ACCOUNT` mit `EXTRA_SUGGESTED_PHONE_ACCOUNTS`, dann `phoneAccountSelected`,
  - eigene Auswahl im Voraus über `getCallCapablePhoneAccounts` und `EXTRA_PHONE_ACCOUNT_HANDLE`,
  - Standard-SIM pro Kontakt in der eigenen DB.
- **EmergencyGuard:** `TelephonyManager.isEmergencyNumber()`. Notrufnummern gehen immer ohne eigenes Konto und ohne Nachfrage an `placeCall`. Die Oberfläche zeigt „Notruf“, SIM-Regeln und Sperren gelten dafür nie.
- **Sondercodes:**
  - MMI/USSD über `TelecomManager.handleMmi` (mit PhoneAccount),
  - `*#*#…#*#*` über `TelephonyManager.sendDialerSpecialCode`,
  - `*#06#` (IMEI) übernimmt das System, prüfen.
- **Mailbox:** `voicemail:`-URI bzw. `getVoiceMailNumber`.
- **T9-Suche** über Kontakte und Anrufliste während der Eingabe.

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- `ui/dial/DialScreen`: Tastatur mit Buchstaben, Haptik (`KEYBOARD_TAP`/`LONG_PRESS`, folgt der Systemeinstellung), lokale Tastentöne nur bei „Wähltastentöne“ an, lange `0` → `+`, lange `1` (leere Eingabe) → Mailbox, langes Löschen → alles weg, Einfügen aus der Zwischenablage (bereinigt), Anzeige formatiert mit `PhoneNumberUtils.formatNumber` (Land aus Netz/SIM), TalkBack-Aktionen für lange Tasten.
- `dial/T9` + `contacts/DialerSearch`: Namens-Präfix pro Wort → Initialen → Nummer enthält Ziffern; Umlaute/ß gefaltet. Basis: alle Kontaktnummern + letzte 200 Anrufnummern ohne Kontakt, einmal auf IO geladen, im Speicher gefiltert. Tests.
- `telecom/PhoneAccounts`: SIM-Liste mit bereinigtem Label, Farbe, Standard. Chips auf der Tastatur („Standard/Fragen“ oder SIM) → `EXTRA_PHONE_ACCOUNT_HANDLE`. Im Anruf-Bildschirm bei `SELECT_PHONE_ACCOUNT` Auswahl mit Vorschlagsgrund (`EXTRA_SUGGESTED_PHONE_ACCOUNTS`) und „Als Standard merken“ → `phoneAccountSelected`.
- `dial/EmergencyGuard`: nur Kennzeichnung (rot, „Notruf wählen“), SIM-Vorauswahl wird verworfen, keine Sondercode-Auswertung; wirft die Prüfung, gilt die Nummer vorsichtshalber als Notruf.
- `dial/SpecialCodes` + `SpecialCodeRunner`: `*#*#…#*#*` beim Tippen → `sendDialerSpecialCode`; `*#06#` → `getImei`, **ohne privilegierte Berechtigung erwartbar SecurityException → Hinweis auf Telefoninfo**. **MMI/USSD nicht über `handleMmi`, sondern über `placeCall`** – die Telefonie erkennt MMI im Wählstring selbst; die App zeigt nur „Dienstcode“ an. Tests.
- **Nicht umgesetzt: Standard-SIM pro Kontakt** – braucht die eigene DB, kommt mit ihr (Phase 6).

**Testkarte Phase 3:**
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | Wählen-FAB, Ziffern tippen | Vibration + Tastenton (falls in den Systemeinstellungen an), Nummer formatiert (`0170 1234567`) | – |
| 2 | `5367` tippen (bei Kontakt „Jens“) | Kontakt oben in der Liste, Tippen übernimmt die Nummer | `Suchbasis geladen: N Kontaktnummern, M weitere …` |
| 3 | Lange `0` | `+` erscheint | – |
| 4 | Lange Löschen | Eingabe leer | – |
| 5 | Nummer kopieren (z. B. aus einer Mail mit Leerzeichen/Klammern), Einfügen-Knopf | bereinigt eingefügt | `Nummer eingefügt (… Zeichen, bereinigt)` |
| 6 | Leere Eingabe, lange `1` | Mailbox wird angerufen | `Taste 1 lang → Mailbox`, `Mailbox: Nummer hinterlegt=…`, `placeCall voicemail:` |
| 7 | Zwei SIMs: Chip „Standard/Fragen“, anrufen | Telecom nimmt die Standard-SIM oder fragt → unser Auswahl-Bildschirm | `SIM-Auswahl: 2 Konten …`, `SIM gewählt: #…`, `phoneAccountSelected` |
| 8 | Chip SIM 2 wählen, anrufen | ruft ohne Rückfrage über SIM 2 an | `SIM vorgewählt: #2`, `placeCall … sim=vorgewählt` |
| 9 | `112` tippen, **nicht anrufen** | rote Kennzeichnung „Notrufnummer“, Knopf rot, SIM-Chips verschwinden | `Eingabe ist eine Notrufnummer …` |
| 10 | `*#06#` | Dialog: IMEI oder Hinweis auf Telefoninfo | `Sondercode erkannt: Imei`, `*#06#: …` |
| 11 | `*#*#4636#*#*` | System-Testmenü (falls Samsung es zulässt) | `Geheimcode (4 Ziffern) an das System übergeben` |
| 12 | `*100#` (bzw. Guthaben-Code deines Netzes), anrufen | Hinweis „Dienstcode“; Antwort des Netzes als System-Dialog | `placeCall tel:… (MMI/USSD)` |
| 13 | `tel:`-Link im Browser | Tastatur vorbefüllt, wählt nicht selbst | wie Phase 1 |

### Phase 4 – Anrufliste, Kontakte, verpasste Anrufe — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- **Anrufliste** aus `CallLog.Calls`: Seitenweise laden, nach Nummer und Tag gruppieren, Filter (verpasst, SIM), Einträge löschen, Rückruf, SIM-Kennzeichnung, bei Anrufen über SIM die Kennzeichnung „verifiziert“.
- **Verpasste Anrufe:** Receiver für `ACTION_SHOW_MISSED_CALLS_NOTIFICATION` (ab API 24, geht an den Standard-Dialer), dazu eine eigene Benachrichtigung mit Rückruf und SMS, `cancelMissedCallsNotification`, beim Öffnen als gelesen markieren (`IS_READ`/`NEW`).
- **Kontakte und Favoriten:** `ContactsContract` (markiert, häufig), Kontaktdetails mit allen Nummern, `QuickContact`, Bearbeiten über den System-Editor (`ACTION_EDIT`/`ACTION_INSERT`).
- **Anrufer-Suche** über `PhoneLookup` im Hintergrund, mit Cache, Fotos über Coil bzw. `ContactsContract`-Streams.
- Im Private Space (Android 15) keine Daten ins Hauptprofil weiterreichen.

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- `calllog/CallLogRepository`: seitenweise (200er-Schritte, Nachladen kurz vor Listenende), `ContentObserver` → automatisch neu laden, Löschen einzeln/Gruppe/alles, verpasste beim Anzeigen als gesehen (`NEW=0`, `IS_READ=1`) + `cancelMissedCallsNotification`. Rückruf über dieselbe SIM, falls es sie noch gibt.
- `calllog/CallLogGrouping` (rein, getestet): aufeinanderfolgend gleiche Nummer am selben Tag, Nummernvergleich über die letzten 8 Ziffern, unterdrückte Nummern nur mit gleicher Präsentation; Tages-Abschnitte Heute/Gestern/Datum.
- `ui/calllog`: Filter Alle/Verpasst/SIM, Typ-Symbole, Anzahl, SIM-Label (nur bei 2 SIMs), Aufklappen → Nachricht, Kontakt öffnen bzw. Zu Kontakten, Kopieren (als sensibel markiert), Verlauf, Löschen. **„Verifiziert“ nur als Geschäftskennung (`IS_BUSINESS_CALL`)** – CallLog hat keine STIR/SHAKEN-Spalte (in android.jar geprüft).
- **Verpasste Anrufe:** `MissedCallReceiver` (exportiert, **ohne Berechtigung – vertraut dem Broadcast nicht**, liest nur die Anzahl fürs Log, der Inhalt kommt aus der eigenen Abfrage; einmal Nachfassen nach 1,5 s). `MissedCallNotifier`: Kanal stumm, einzeln mit Zurückrufen/Nachricht, mehrere als Liste; Tippen → Anrufliste „Verpasst“ über den Standard-Intent `VIEW vnd.android.cursor.dir/calls`; Wegwischen = gesehen. **Telecoms PendingIntents (`EXTRA_CALL_BACK_INTENT`) werden nicht benutzt** – nicht öffentlich und fälschbar; Zurückrufen läuft über die nicht exportierte `CallBackActivity`.
- **Kontakte:** Liste mit Suche (Umlaut-unabhängig) und Buchstaben-Abschnitten, Details mit allen Nummern (Anrufen, SMS, Kopieren), Bearbeiten/Neu nur im System-Editor – **kein WRITE_CONTACTS**. **Favorit setzen daher auch im System-Editor.**
- **Favoriten:** markierte Kontakte als Kacheln + **„Häufig“ aus der Anrufliste der letzten 30 Tage** (die System-Statistik `TIMES_CONTACTED` gibt es seit Android 10 nicht mehr).
- `contacts/ContactNameCache`: `PhoneLookup` für Einträge ohne `CACHED_NAME`, Treffer und Nicht-Treffer im Speicher, geleert bei jeder Kontaktänderung. **Fotos ohne Coil** – eigener verkleinernder Loader mit LRU-Cache (`ui/common/ContactAvatar`).
- Private Space: nur Standard-URIs des eigenen Profils, keine Enterprise-/Cross-Profile-Abfragen.

**Testkarte Phase 4:**
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | App öffnen | Anrufliste mit Heute/Gestern/Datum, gruppiert, Typ-Symbole | `N Einträge geladen (Limit 200 …) in … ms` |
| 2 | Ganz nach unten scrollen (bei > 200 Einträgen) | lädt nach, ruckelfrei | `Nachladen → Limit 400` |
| 3 | Chip „Verpasst“, bei 2 SIMs Chip SIM 2 | nur passende Einträge | `Filter verpasst=true`, `Filter SIM=#2` |
| 4 | Eintrag antippen → Verlauf | alle Anrufe der Gruppe mit Uhrzeit/Dauer | – |
| 5 | Anruf-Symbol rechts | Rückruf, bei 2 SIMs über dieselbe SIM | `Rückruf aus der Anrufliste`, `placeCall … sim=vorgewählt` |
| 6 | Zweitgerät ruft an, **nicht annehmen** | **unsere** Benachrichtigung „Verpasster Anruf“ (keine von Samsung) mit Zurückrufen/Nachricht | `SHOW_MISSED_CALLS_NOTIFICATION (Telecom meldet 1)`, `Benachrichtigung: 1 verpasste(r) Anruf(e)` |
| 7 | In der Benachrichtigung „Zurückrufen“ | ruft sofort zurück, Benachrichtigung weg | `Rückruf aus Benachrichtigung`, `placeCall` |
| 8 | Zwei verpasste von verschiedenen Nummern, Benachrichtigung antippen | Liste in der Benachrichtigung; Tippen öffnet Anrufliste mit „Verpasst“ | `Intent Anrufliste anzeigen (verpasst=true)`, `… als gesehen markiert` |
| 9 | Verpasster Anruf, Benachrichtigung wegwischen, Handy neu starten | nach Neustart keine neue Benachrichtigung | `weggewischt → als gesehen markieren` |
| 10 | Verpasster Anruf, Handy neu starten ohne anzusehen | Benachrichtigung erscheint nach dem Start wieder | `SHOW_MISSED_CALLS_NOTIFICATION` |
| 11 | Eintrag löschen / „Anrufliste leeren“ | Rückfrage, dann weg (auch in der Samsung-App) | `1 Eintrag/Einträge gelöscht` |
| 12 | Unbekannte Nummer → „Zu Kontakten“ → speichern, zurück | Eintrag zeigt sofort den Namen | `… Nummer(n) nachgeschlagen` |
| 13 | Tab Kontakte, „jurg“ suchen | findet „Jürgen“; Antippen → Details mit allen Nummern | `N Kontakte geladen` |
| 14 | Details → Bearbeiten → Stern setzen → zurück | Stern erscheint, Kontakt im Tab Favoriten | – |
| 15 | Tab Favoriten | Kacheln + „Häufig“ (letzte 30 Tage), Häufig antippen ruft an | `Häufig: … Nummern` |
| 16 | Kontakte-Berechtigung in den Einstellungen entziehen, App öffnen | Hinweis + Knopf „Einrichtung“ statt Absturz | – |

### Phase 5 – Mehrere Anrufe — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- **Anklopfen:** Annehmen und Halten bzw. Annehmen und Beenden, Ablehnen.
- **Wechseln** (`swapConference` bzw. `hold`/`unhold`), **Zusammenführen** (`conference`/`mergeConference`), **Konferenz verwalten** (`getChildren`, `splitFromConference`, einzelne Teilnehmer trennen), **Anruf hinzufügen** (`canAddCall`/`onCanAddCallChanged`).
- Anrufe auf beiden SIMs gleichzeitig (`PROPERTY_CROSS_SIM`) sichtbar machen.
- **Weiterleiten:** erst ab API 37 (`Call.transfer`, `CAPABILITY_TRANSFER`). Wir bauen es mit Prüfung der Version, auf Android 15/16 ist es ausgeblendet.
- Externe Anrufe (`INCLUDE_EXTERNAL_CALLS`, `pullExternalCall`) bleiben optional und hinter einem Schalter.

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- `CallUi`/`RawCall`: Eltern/Kinder/zusammenführbare Anrufe, Konferenz- und Cross-SIM-Property, Fähigkeiten Merge/Swap/Verwalten/Trennen/Einzeln-Auflegen (Werte per Test gegen android.jar). `CallRepository` veröffentlicht jetzt auch bei `onChildrenChanged`/`onParentChanged`/`onConferenceableCallsChanged`.
- **Anklopfen:** Hinweis „Annehmen hält das laufende Gespräch“, Annehmen (Telecom hält selbst), Ablehnen, „Laufendes Gespräch beenden und annehmen“ (`endActiveAndAnswer`); bei gesperrtem Gerät Wischen + Text-Knopf. Anklopfton im Hörer kommt aus Phase 2.
- **Leiste der übrigen Anrufe** oben (Name, Zustand); gehaltenen antippen = wechseln. Konferenz-Teilnehmer erscheinen nicht als eigene Anrufe, auch nicht in der Benachrichtigung.
- **Wechseln:** `swapConference`, wenn das Netz es für die Konferenz anbietet, sonst `unhold` des gehaltenen (Telecom hält den aktiven). **Zusammenführen:** `conference(other)`, wenn der andere als zusammenführbar gemeldet ist, sonst `mergeConference`. **Konferenz verwalten:** Bottom-Sheet mit „Privat“ (`splitFromConference`) und Einzel-Auflegen, je nach Fähigkeit.
- **Hinzufügen** (nur bei `canAddCall`): öffnet die Wähltastatur; Telecom hält den laufenden Anruf beim Wählen.
- **Weiterleiten** (blind an Nummer oder an den anderen Anruf): nur ab API 37 und nur, wenn `CAPABILITY_TRANSFER(_CONSULTATIVE)` gesetzt ist – **diese Fähigkeiten sind in `Call.Details` `@hide`**, die Werte stammen aus `Call.java` (API 37). Auf Android 15/16 unsichtbar.
- **Externe Anrufe (`INCLUDE_EXTERNAL_CALLS`) nicht umgesetzt** – optional laut Plan, ohne Testmöglichkeit.

**Testkarte Phase 5** (Zweit- und Drittgerät nötig; Konferenz hängt vom Netz ab):
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | Gespräch mit B, C ruft an | Anklopfton im Hörer, Bildschirm „Anklopfen …“ mit Annehmen/Ablehnen/„beenden und annehmen“ | `Anklopfen id=…`, `state=RINGING` für C |
| 2 | Annehmen | C aktiv, B oben in der Leiste „Gehalten“ | `Befehl answer`, B `onStateChanged → HOLDING` |
| 3 | Leiste (B) antippen | B aktiv, C gehalten | `Leiste: wechsle zu …`, `Befehl unhold` |
| 4 | Wechseln-Knopf | wieder zurück | `Wechseln: … → gehalten` |
| 5 | Zusammen | Titel „Konferenz (2)“, Leiste leer | `conference(mit …)` oder `mergeConference`, `onChildrenChanged → [.., ..]`, `onParentChanged` |
| 6 | Konferenz → Teilnehmer „Privat“ bzw. Auflegen (falls angeboten) | Teilnehmer getrennt bzw. beendet | `splitFromConference` / `Befehl disconnect` |
| 7 | Gespräch mit B, C ruft an, „Laufendes Gespräch beenden und annehmen“ | B beendet, C aktiv | `Beenden und annehmen: beende [..], nehme .. an` |
| 8 | Gespräch mit B, C ruft an, Ablehnen | C abgewiesen, B läuft weiter | `Befehl reject` |
| 9 | Im Gespräch „Hinzufügen“ → Nummer C wählen | B gehalten, C wird angerufen, danach wie 3–5 | `Anruf hinzufügen → Wähltastatur`, `placeCall` |
| 10 | Dual-SIM: Gespräch auf SIM 1, Anruf auf SIM 2 | Anklopfen funktioniert (je nach Gerät), ggf. „Über die andere SIM“ | `PROPERTY_CROSS_SIM` in den Properties |
| 11 | Konferenz, Home drücken | Benachrichtigung zeigt „Konferenz (2)“ | `Benachrichtigung laufend` |

### Phase 6 – Sperren, Screening, SMS-Antworten — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- **Sperrliste** über `BlockedNumberContract` (als Standard-Dialer beschreibbar), Oberfläche mit Import/Export (SAF). Die Systemseite öffnet `createManageBlockedNumbersIntent`.
- **`CallScreeningService`** (Rolle `ROLE_CALL_SCREENING`, schon seit Phase 1 angefragt, jetzt bekommt er Regeln):
  - Regeln: unterdrückte Nummern, Nummern ohne Kontakt, STIR/SHAKEN FAILED → stumm, sperren oder warnen,
  - Vorwahl-Muster,
  - nie Notrufe und nie Rückrufe von Notdiensten anfassen.
- **Ablehnen mit SMS:** `Call.reject(true, text)`, Vorlagen über `onCannedTextResponsesLoaded` bzw. selbst gepflegt.
- Eigene Regeln und Vorlagen liegen in der SQLCipher-DB.

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- **Eigene DB:** Room 2.8.5 + SQLCipher 4.19.0 (`telefon.db`), Passphrase zufällig, mit Keystore-AES-GCM verpackt in SharedPreferences (`DatabaseKeyStore`, Muster der Suite, keine Altdaten-Migration). Ist die Passphrase nicht mehr entschlüsselbar, wird die DB beiseitegelegt und neu angelegt. `TelefonStore` hält Regeln, Vorlagen und Kontakt-SIMs als StateFlow im Speicher; ohne DB lässt der Filter alles durch.
- **Sperrliste** (`BlockedNumbers`, Einstellungen → Sperrliste): Liste, Hinzufügen, Entsperren (`BlockedNumberContract.unblock`), Import/Export als Textdatei über SAF (höchstens 256 KiB und 5000 Nummern, jede Zeile bereinigt; Zeilen mit Buchstaben werden verworfen statt zu Ziffern geschrumpft), Menüpunkt zur Systemseite. Notrufnummern werden vorab abgelehnt. **„Sperren/Entsperren“ zusätzlich in der aufgeklappten Anruflisten-Zeile.** Gesperrte Anrufe weist Telecom selbst ab.
- **Anruf-Filter** (`TelefonScreeningService` + reine Logik `ScreeningPolicy`, 10 Tests): Regeln unterdrückt/unbekannt/gefälscht (STIR/SHAKEN FAILED) je Aus/Stumm/Abweisen, Vorwahl-Regeln (0900 trifft auch +49900/0049900, Ländervorwahl aus Netz/SIM). Strengste Regel gewinnt, Kontakte nie. **„Warnen“ gibt es nicht als Regel** – die Warnung bei gefälschter Nummer zeigt der Anrufbildschirm seit Phase 2 immer.
  - Notruf-Schutz: Notrufnummern nie; **nach einem eigenen ausgehenden Notruf eine Stunde lang gar keine Filterung** (Grundlage Anrufliste, weil `TelecomManager.isInEmergencyCall` nicht öffentlich ist).
  - Fehler, fehlende Berechtigung, Zeitlimit 3 s → durchlassen. Ausgehende Anrufe sofort durchlassen. Genau eine Antwort pro Anruf.
  - Abweisen = `setDisallowCall + setRejectCall`, Eintrag bleibt in der Anrufliste („Blockiert“), keine Verpasst-Benachrichtigung. Stumm = `setSilenceCall`.
- **Ablehnen mit SMS:** Knopf „Mit Nachricht ablehnen“ beim Klingeln, wenn `CAPABILITY_RESPOND_VIA_TEXT` gesetzt ist. Bottom-Sheet mit eigenen Vorlagen (3 Standardtexte beim ersten Start), Antworten des Systems (`cannedTextResponses`, bereinigt) und freiem Text (160 Zeichen). Vorlagen-Verwaltung unter Einstellungen → SMS-Vorlagen.
- **Standard-SIM je Kontakt** (aus Phase 3 nachgeholt): Chips im Kontakt (nur bei ≥ 2 SIMs), gilt für alle Nummern des Kontakts (Schlüssel: letzte 8 Ziffern). `OutgoingCalls` nimmt sie nur ohne ausdrückliche SIM-Wahl, nie bei Notruf, Mailbox oder MMI-Codes, und nur, wenn die SIM noch als Anrufkonto existiert.

**Testkarte Phase 6** (Zweitgerät nötig):
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | Einstellungen → Sperrliste → + → Nummer B | Toast „Nummer gesperrt“, Eintrag in der Liste und in der System-Sperrliste (Menü) | `Blocked: Gesperrt: +49…` |
| 2 | B ruft an | klingelt nicht, Anrufliste „Blockiert“ | (Telecom sperrt selbst – kein `onScreenCall`) |
| 3 | Anrufliste → Eintrag B aufklappen → Entsperren | Toast „Nummer entsperrt“, B klingelt wieder | `Blocked: Entsperrt: …` |
| 4 | Sperrliste → Menü → Exportieren, Datei ansehen; danach Datei mit einer Zeile `Hallo 0170` und einer gültigen Nummer importieren | Datei mit Kopfzeile und Nummern; Import „neu gesperrt: 1, übersprungen: 1“ | `Import gelesen: 1 Nummern, 1 ungültige Zeilen` |
| 5 | Nummer 112 sperren | Toast „Notrufnummern können nicht gesperrt werden“ | `Notrufnummer wird nicht gesperrt` |
| 6 | Einstellungen → Anruf-Filter → Unterdrückte Nummern = Stumm; B ruft mit #31# an | klingelt nicht, erscheint als verpasst | `Screening: Antwort id=…: SILENCE – unterdrückte Nummer` |
| 7 | Unbekannte Nummern = Abweisen, B (nicht in Kontakten) ruft an | B hört besetzt, Anrufliste „Blockiert“, keine Benachrichtigung | `REJECT – unbekannte Nummer` |
| 8 | B als Kontakt anlegen, nochmal anrufen | klingelt normal | `ALLOW – Kontakt` |
| 9 | Vorwahl-Regel mit den ersten 4–5 Ziffern von B (national, z. B. 0170), B aus Kontakten entfernen, Regel „unbekannt“ aus | abgewiesen bzw. stumm je nach Wahl | `Vorwahl-Regel #…` |
| 10 | Alle Regeln aus | alles klingelt | `ALLOW – keine Regeln aktiv` |
| 11 | **Nicht mit echtem Notruf testen.** Code-Review: `EmergencyGuard.recentEmergencyCall` + `ScreeningPolicy`-Test `emergencyContextAlwaysWins` | — | — |
| 12 | B ruft an → „Mit Nachricht ablehnen“ → Vorlage | Anruf abgewiesen, B bekommt die SMS | `Befehl rejectWithMessage(… Zeichen)` |
| 13 | Dasselbe mit eigener Nachricht; Einstellungen → SMS-Vorlagen: Vorlage ändern/löschen/hinzufügen | SMS mit eigenem Text; Liste im Sheet aktualisiert | `SMS-Vorlage #… geändert` |
| 14 | Dual-SIM: Kontakt öffnen → SIM 2 wählen → Nummer antippen | Anruf ohne Rückfrage über SIM 2 | `Kontakt-SIM für …: verwendet`, `sim=Kontakt-Standard` |
| 15 | App neu starten, Einstellungen prüfen | Regeln/Vorlagen/Kontakt-SIM noch da | `Store: Filter-Regeln: …`, `Database: Datenbank bereit in … ms` |

### Phase 7 – System-Integration und Komfort — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- **Bluetooth (HFP), Android Auto, Wear:** läuft über Telecom. Nur testen und die Anzeige der Endpoints verbessern. `METADATA_IN_CALL_SERVICE_CAR_MODE_UI` nur, wenn wir eine Auto-Oberfläche bauen (vorerst nicht).
- **Barrierefreiheit:** TalkBack-Semantik überall, große Trefferflächen, RTT (`Call.RttCall`, `isTtySupported`) als Minimalumsetzung, `ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS`.
- **Adaptive Layouts** (Foldables, Querformat, ≥ 600dp: Liste und Details nebeneinander), Predictive Back.
- **Shortcuts** (`ShortcutManager`: Favoriten dynamisch bzw. angeheftet), Glance-Widget für die Kurzwahl.
- **Einstellungen:** Anrufeinstellungen des Systems (`ACTION_SHOW_CALL_SETTINGS`), Vibrieren beim Verbinden, Näherungssensor, Standard-SIM, SMS-Vorlagen.
- **Visual Voicemail** (`VisualVoicemailService`) nur, wenn dein Netz es unterstützt. Das prüfen wir vorher, sonst entfällt es.

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- **Bluetooth/Auto/Wear:** nichts Neues gebaut – läuft über Telecom. Bluetooth-Gerätenamen zeigt die Audio-Auswahl seit Phase 2 an (bereinigt). Keine Auto-Oberfläche.
- **RTT (Minimalumsetzung):** `RttSessions` liest `Call.RttCall` auf einem eigenen Thread. Der Verlauf erscheint statt Foto und Name, eigener Text geht **zeilenweise** raus (kein Tippen in Echtzeit). „RTT starten“ gibt es nur, wenn die Gegenseite RTT meldet (`CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT`). Anfragen der Gegenseite kommen als Dialog, „RTT beenden“ ruft `stopRtt`. Der Text wird nie geloggt, nur Längen. Link zu den Bedienungshilfen für Anrufe (`ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS`).
- **TalkBack:** Klick-Beschreibungen („Aktionen anzeigen“, „Kontakt öffnen“, „Anrufen“) und der Zustand aufgeklappt/zugeklappt in der Anrufliste. Wähltasten, Anruftasten und Wischen waren schon seit Phase 2/3 beschriftet.
- **Adaptiv:** Kontakte ab 600 dp als Liste und Kontakt nebeneinander. Der Anrufbildschirm im Querformat mit wenig Höhe (< 560 dp) nutzt zwei Spalten (Anrufer links, Steuerung rechts, scrollbar). Predictive Back war schon seit Phase 0 an (`enableOnBackInvokedCallback`).
- **Shortcuts:** bis zu 4 Favoriten als dynamische Shortcuts (langer Druck aufs App-Symbol), aktualisiert bei jedem Start der App. Favoriten mit mehreren Nummern ohne Standardnummer entfallen. Jede Nummer lässt sich im Kontakt „Auf Startbildschirm“ anheften. Ziel ist die **nicht exportierte** `ShortcutCallActivity` (der Launcher startet sie im Namen der App), ein fremder Intent kann also weiterhin nicht ohne Tippen wählen. **Kein Glance-Widget** – angeheftete Verknüpfungen erfüllen die Kurzwahl ohne zusätzliche Bibliothek.
- **Einstellungen:** „Vibrieren beim Verbinden“ (kurzer Impuls bei ausgehend DIALING/CONNECTING → ACTIVE, Vorgabe aus), „Näherungssensor“ (Vorgabe an; aus = Bildschirm bleibt am Ohr an), Links zu Anrufeinstellungen, SIM für Anrufe (`ACTION_CHANGE_PHONE_ACCOUNTS`) und Bedienungshilfen. Beide Schalter liegen in der verschlüsselten DB. SMS-Vorlagen gibt es seit Phase 6.
- **Visual Voicemail nicht umgesetzt:** Laut Plan nur, wenn dein Netz es unterstützt – bitte klären, welcher Anbieter und ob dort VVM (OMTP/CVVM) angeboten wird.

**Testkarte Phase 7:**
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | Kontakt mit Stern (eine Nummer oder Standardnummer), App öffnen, dann langer Druck aufs App-Symbol | Favorit als Shortcut, Antippen ruft direkt an | `Shortcuts: 1 Favoriten-Shortcut(s) gesetzt`, `ShortcutCall: Kurzwahl angetippt (fav)`, `placeCall` |
| 2 | Kontakt → Symbol „Auf Startbildschirm“ bei einer Nummer | Launcher-Dialog, danach ruft das Symbol an | `Angeheftete Verknüpfung angefragt: true`, `Kurzwahl angetippt (pin)` |
| 3 | Stern entfernen, App erneut öffnen | Shortcut verschwindet aus dem Menü (angeheftete bleiben) | `0 Favoriten-Shortcut(s)` |
| 4 | Einstellungen → Vibrieren beim Verbinden an, jemanden anrufen, der annimmt | kurzer Impuls beim Annehmen | `ConnectFeedback: id=… verbunden → Vibration` |
| 5 | Näherungssensor aus, Gespräch, Sensor abdecken | Bildschirm bleibt an; wieder an → geht aus | `Näherungssensor frei (… abgeschaltet)` bzw. `Näherungssensor aktiv` |
| 6 | Einstellungen → Anrufeinstellungen / SIM für Anrufe / Bedienungshilfen | jeweilige Systemseite öffnet sich | `System-Einstellung android.telecom.action.…` |
| 7 | Gespräch im Querformat | zwei Spalten, alle Knöpfe erreichbar | — |
| 8 | Foldable offen oder Tablet: Kontakte | Liste links, Kontakt rechts nach Antippen | — |
| 9 | TalkBack an: Anrufliste Eintrag fokussieren | „… aufgeklappt/zugeklappt, Doppeltippen, um Aktionen anzuzeigen“ | — |
| 10 | RTT (nur mit Netz/Gegenstelle mit RTT, z. B. zweites Gerät mit RTT an): im Gespräch „RTT (Text) starten“, Text senden | Verlauf erscheint, Gegenseite sieht den Text | `Befehl sendRttRequest`, `Rtt: id=… RTT aktiv`, `… Zeichen gesendet` |
| 11 | Bluetooth-Headset/Auto verbinden, Gespräch | Audio-Auswahl zeigt den Gerätenamen, Umschalten geht | `Audio-Ausgang gewechselt → …` |

### Phase 8 – Härtung und Audit — 🔧 umgesetzt 2026-09-28, am Gerät noch nicht getestet
- Alle exportierten Komponenten prüfen: jede mit Bind- bzw. Broadcast-Permission oder ohne Export.
- PendingIntents, Intent-Parser und der Sanitizer bekommen Fuzz- bzw. Eigenschaftstests.
- `setRecentsScreenshotEnabled(false)` für den Anruf-Bildschirm, Erkennung von Bildschirmaufnahmen (API 35) → Hinweis. `FLAG_SECURE` nach Suite-Muster.
- StrictMode im Debug (`detectUnsafeIntentLaunch`), Lint ohne Warnungen, R8-Regeln prüfen, das Release-APK auf Permissions prüfen.
- Robustheit: Prozess-Kill während eines Anrufs (Telecom bindet neu → Zustand muss vollständig aus `getCalls()` wiederhergestellt werden), ANR-freie Callbacks, Speicherlecks (keine Activity-Referenz im Service).
- Build: reproduzierbar, F-Droid-Metadaten, Abhängigkeiten minimal und festgepinnt, LICENSE GPL-3.0 (mit SIP später AGPL-3.0; die App bleibt privat).

**Umgesetzt 2026-09-28 (Abweichungen fett):**
- **Exportierte Komponenten** (geprüft im Release-Manifest): MainActivity (Launcher/Wähl-Intents, füllt nur vor), InCallService (`BIND_INCALL_SERVICE`), ScreeningService (`BIND_SCREENING_SERVICE`), **MissedCallReceiver jetzt mit `android:permission="MODIFY_PHONE_STATE"`** (Telecom läuft als System-UID und hält sie, andere Apps nicht), `ProfileInstallReceiver` von AndroidX (`DUMP`, nur Shell). Alles andere ist nicht exportiert.
- **PendingIntents:** alle `FLAG_IMMUTABLE` und explizit. Laut SDK (`Intent.isMismatchingFilter`) sind Intents aus derselben App und vom System von der Filterprüfung aus „Safer Intents“ ausgenommen – eigene PendingIntents und Shortcuts sind also sicher.
- **Fuzz-/Eigenschaftstests** (`PropertyFuzzTest`, 8 Eigenschaften mit festen Seeds, bis zu 3000 Eingaben je Eigenschaft mit Bidi-, Steuer- und Surrogat-Zeichen): Sanitizer (nichts Unsichtbares, Längengrenze, idempotent), Nummern (nur wählbare Zeichen), `Redact.number` (höchstens 6 Ziffern sichtbar), `Redact.freeText` (eingebettete Nummern verschwinden), DialIntentParser (nur bekannte Actions/Schemata), Sperrlisten-Import (begrenzt, eindeutig, Rundreise), Filter (Notruf-Kontext und Kontakte immer durchlassen), Sondercodes/T9 (keine Ausnahmen).
- **Anrufbildschirm:** `FLAG_SECURE` nach Suite-Muster (nur Release), `setRecentsScreenshotEnabled(false)` seit Phase 2. **Neu: Erkennung von Bildschirmaufnahmen** (`addScreenRecordingCallback`, Berechtigung `DETECT_SCREEN_RECORDING`) → roter Hinweis oben.
- StrictMode (Debug) seit Phase 0. **Lint: nur die 2 AGP/Gradle-Versionshinweise** – bleiben bewusst im Gleichschritt mit der Suite. R8 geprüft: Room (`TelefonDatabase_Impl`) und SQLCipher bleiben erhalten, Release-APK ohne INTERNET.
- **Robustheit:** Nach einem Prozess-Kill bindet Telecom neu und meldet jeden Anruf per `onCallAdded` – `CallRepository` baut daraus den Zustand komplett neu auf (inkl. RTT). Der Service wird im Singleton nur schwach gehalten, alle Callbacks sind leicht (Datenbank, Kontakte, Anrufliste auf IO). Kein Code-Änderungsbedarf gefunden, deshalb nur als Test auf der Karte.
- **Build:** zwei saubere Release-Builds (Probe-Schlüssel, nicht im Repo) waren **bitgleich** (`vcsInfo` aus, `dependenciesInfo` aus). Versionen fest gepinnt (Version Catalog, BOM, material3-Alpha), Gradle-Wrapper mit SHA-256. F-Droid-Metadaten unter `fastlane/metadata/android/{de-DE,en-US}`. LICENSE GPL-3.0 seit Phase 0.

**Testkarte Phase 8:**
| # | Aktion | Erwartet | Log |
|---|---|---|---|
| 1 | Verpassten Anruf erzeugen (wegen der neuen Receiver-Berechtigung) | eigene Benachrichtigung „Verpasster Anruf“ erscheint wie bisher | `MissedCall…` Zeilen wie in Phase 4 |
| 2 | Falls 1 ausbleibt: Log exportieren und mir schicken – dann nehme ich die Berechtigung wieder heraus | — | — |
| 3 | Im Gespräch Bildschirmaufnahme starten (Schnelleinstellungen) | roter Hinweis „Der Bildschirm wird gerade aufgezeichnet“; im Release ist die Aufnahme schwarz | `Bildschirmaufnahme: läuft – Hinweis an` |
| 4 | Release-Build: Screenshot im Anruf, Übersicht der letzten Apps | Screenshot blockiert, keine Vorschau | — |
| 5 | Im Gespräch: Einstellungen → Protokoll → Absturz-Tests → Kotlin-Absturz | App stirbt, Anruf läuft weiter; Anrufbildschirm kommt mit dem laufenden Anruf zurück (evtl. über die Benachrichtigung) | `UNCAUGHT EXCEPTION`, danach neuer Prozess mit `onBind`, `Anruf hinzugefügt: … ACTIVE` |
| 6 | Eingehender Anruf, während die App im Hintergrund lange nicht lief | klingelt normal, kein ANR | `onCallAdded`, `Klingel-Entscheidung` |
| 7 | `adb shell am start -a android.intent.action.DIAL -d tel:030123456` (fremder Wähl-Intent) | Wählfeld öffnet sich von unten mit der Nummer, es wird **nicht** gewählt | `Intent android.intent.action.DIAL … → Wählen(0••••••56, mailbox=false)`, kein `placeCall` |

> **Nie** `am start -a android.intent.action.CALL` testen: Die Shell hat CALL_PHONE, das System wählt dann wirklich.

### Gerätetest 2026-09-28 (Samsung A15, ohne SIM, nur simulierte Anrufe)
- ✅ Rollen-Dialoge, Berechtigungen per Rolle, DB (SQLCipher) öffnet, SMS-Vorlagen angelegt.
- ✅ Anrufliste lädt nach der Einrichtung (Fix: Berechtigung wird bei jedem Resume neu geprüft, der ContentObserver neu angemeldet – vorher blieb „Berechtigung fehlt“ stehen).
- ✅ Wählfeld als Bottom-Sheet von unten (keine eigene Seite mehr), kleinerer Wähl-Knopf.
- ✅ Simuliert: Klingeln mit CallStyle-Benachrichtigung, Annehmen, Halten/Fortsetzen, Auflegen, Ablehnen aus der Benachrichtigung (CallType 5).
- ✅ Verpasster Anruf: Telecom schickt `SHOW_MISSED_CALLS_NOTIFICATION` an den mit MODIFY_PHONE_STATE geschützten Receiver, eigene Benachrichtigung erscheint.
- ✅ Sperrliste: Nummer gesperrt → Telecom weist ab, bevor es klingelt; entsperrt → klingelt wieder.
- ✅ Filter: unterdrückt → REJECT, gefälscht (verstat failed) → SILENCE (klingelt stumm); Regeln danach wieder auf „Aus“.
- ✅ Unterdrückte Nummer heißt jetzt auch in Anruf- und Verpasst-Benachrichtigung „Unterdrückte Nummer“ (vorher „Unbekannt“).
- ✅ Fremder DIAL-Intent füllt das Wählfeld vor, wählt nicht.
- offen: alles mit echtem Netz (ausgehend, DTMF, Konferenz, RTT, Mailbox, Mit-Nachricht-ablehnen).

### Später (nicht in diesem Plan)
- **SIP/VoIP** mit Linphone für Asterisk und Co. (eigenes Konzept: Core-Telecom Self-Managed, TLS/SRTP/ZRTP, UnifiedPush, Build-Variante).
- Anrufnotizen, verschlüsselter Export der Einstellungen, Routing-Regeln im Detail, Transkription.

---

## Entscheidungen (28.09.2026)
1. Name und Paket: **„Telefon“ / `de.ble1st.telefon`**.
2. Lizenz: **GPL-3.0**, später mit SIP AGPL-3.0. Die App bleibt privat.
3. Die Call-Screening-Rolle wird **schon bei der Einrichtung** angefragt (Phase 1).
4. Die **Anrufliste (jetzt Phase 4) kommt vor den Mehrfach-Anrufen (jetzt Phase 5)**.
