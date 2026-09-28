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

### Phase 2 – Eingehender und laufender Anruf, vollständig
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

**Testkarte:** Anruf bei gesperrtem Gerät → Vollbild. Bitte nicht stören an/aus. Lautstärketaste macht stumm. Umschalten Lautsprecher ↔ Hörmuschel ↔ Bluetooth-Headset. Halten. DTMF an eine Hotline. Näherungssensor. Ablehnen aus der Benachrichtigung. Im Log jeweils die Entscheidung des Klingeltons und die Endpoint-Wechsel.

### Phase 3 – Wählen, SIM-Auswahl, Sondercodes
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

**Testkarte:** Wählen mit beiden SIMs, fragen bzw. Standard. `*#06#`, `*100#` (Guthaben, je nach Netz). `112` eintippen → Notruf-Kennzeichnung im Log und in der Oberfläche, **nicht** wählen. Wählen über einen `tel:`-Link aus dem Browser.

### Phase 4 – Anrufliste, Kontakte, verpasste Anrufe
- **Anrufliste** aus `CallLog.Calls`: Seitenweise laden, nach Nummer und Tag gruppieren, Filter (verpasst, SIM), Einträge löschen, Rückruf, SIM-Kennzeichnung, bei Anrufen über SIM die Kennzeichnung „verifiziert“.
- **Verpasste Anrufe:** Receiver für `ACTION_SHOW_MISSED_CALLS_NOTIFICATION` (ab API 24, geht an den Standard-Dialer), dazu eine eigene Benachrichtigung mit Rückruf und SMS, `cancelMissedCallsNotification`, beim Öffnen als gelesen markieren (`IS_READ`/`NEW`).
- **Kontakte und Favoriten:** `ContactsContract` (markiert, häufig), Kontaktdetails mit allen Nummern, `QuickContact`, Bearbeiten über den System-Editor (`ACTION_EDIT`/`ACTION_INSERT`).
- **Anrufer-Suche** über `PhoneLookup` im Hintergrund, mit Cache, Fotos über Coil bzw. `ContactsContract`-Streams.
- Im Private Space (Android 15) keine Daten ins Hauptprofil weiterreichen.

**Testkarte:** Verpasster Anruf → unsere Benachrichtigung (nicht die von Samsung). Rückruf daraus. 1.000 und mehr Einträge scrollen flüssig. Favorit anrufen.

### Phase 5 – Mehrere Anrufe
- **Anklopfen:** Annehmen und Halten bzw. Annehmen und Beenden, Ablehnen.
- **Wechseln** (`swapConference` bzw. `hold`/`unhold`), **Zusammenführen** (`conference`/`mergeConference`), **Konferenz verwalten** (`getChildren`, `splitFromConference`, einzelne Teilnehmer trennen), **Anruf hinzufügen** (`canAddCall`/`onCanAddCallChanged`).
- Anrufe auf beiden SIMs gleichzeitig (`PROPERTY_CROSS_SIM`) sichtbar machen.
- **Weiterleiten:** erst ab API 37 (`Call.transfer`, `CAPABILITY_TRANSFER`). Wir bauen es mit Prüfung der Version, auf Android 15/16 ist es ausgeblendet.
- Externe Anrufe (`INCLUDE_EXTERNAL_CALLS`, `pullExternalCall`) bleiben optional und hinter einem Schalter.

**Testkarte:** Zwei Anrufer nacheinander, Anklopfen, Wechseln, Konferenz, einen Teilnehmer trennen. Log: Parent/Children und Capabilities bei jedem Schritt.

### Phase 6 – Sperren, Screening, SMS-Antworten
- **Sperrliste** über `BlockedNumberContract` (als Standard-Dialer beschreibbar), Oberfläche mit Import/Export (SAF). Die Systemseite öffnet `createManageBlockedNumbersIntent`.
- **`CallScreeningService`** (Rolle `ROLE_CALL_SCREENING`, schon seit Phase 1 angefragt, jetzt bekommt er Regeln):
  - Regeln: unterdrückte Nummern, Nummern ohne Kontakt, STIR/SHAKEN FAILED → stumm, sperren oder warnen,
  - Vorwahl-Muster,
  - nie Notrufe und nie Rückrufe von Notdiensten anfassen.
- **Ablehnen mit SMS:** `Call.reject(true, text)`, Vorlagen über `onCannedTextResponsesLoaded` bzw. selbst gepflegt.
- Eigene Regeln und Vorlagen liegen in der SQLCipher-DB.

**Testkarte:** Nummer sperren → Anruf kommt nicht durch und steht als gesperrt in der Liste. Unterdrückte Nummer mit Regel „stumm“. Ablehnen mit SMS.

### Phase 7 – System-Integration und Komfort
- **Bluetooth (HFP), Android Auto, Wear:** läuft über Telecom. Nur testen und die Anzeige der Endpoints verbessern. `METADATA_IN_CALL_SERVICE_CAR_MODE_UI` nur, wenn wir eine Auto-Oberfläche bauen (vorerst nicht).
- **Barrierefreiheit:** TalkBack-Semantik überall, große Trefferflächen, RTT (`Call.RttCall`, `isTtySupported`) als Minimalumsetzung, `ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS`.
- **Adaptive Layouts** (Foldables, Querformat, ≥ 600dp: Liste und Details nebeneinander), Predictive Back.
- **Shortcuts** (`ShortcutManager`: Favoriten dynamisch bzw. angeheftet), Glance-Widget für die Kurzwahl.
- **Einstellungen:** Anrufeinstellungen des Systems (`ACTION_SHOW_CALL_SETTINGS`), Vibrieren beim Verbinden, Näherungssensor, Standard-SIM, SMS-Vorlagen.
- **Visual Voicemail** (`VisualVoicemailService`) nur, wenn dein Netz es unterstützt. Das prüfen wir vorher, sonst entfällt es.

### Phase 8 – Härtung und Audit
- Alle exportierten Komponenten prüfen: jede mit Bind- bzw. Broadcast-Permission oder ohne Export.
- PendingIntents, Intent-Parser und der Sanitizer bekommen Fuzz- bzw. Eigenschaftstests.
- `setRecentsScreenshotEnabled(false)` für den Anruf-Bildschirm, Erkennung von Bildschirmaufnahmen (API 35) → Hinweis. `FLAG_SECURE` nach Suite-Muster.
- StrictMode im Debug (`detectUnsafeIntentLaunch`), Lint ohne Warnungen, R8-Regeln prüfen, das Release-APK auf Permissions prüfen.
- Robustheit: Prozess-Kill während eines Anrufs (Telecom bindet neu → Zustand muss vollständig aus `getCalls()` wiederhergestellt werden), ANR-freie Callbacks, Speicherlecks (keine Activity-Referenz im Service).
- Build: reproduzierbar, F-Droid-Metadaten, Abhängigkeiten minimal und festgepinnt, LICENSE GPL-3.0 (mit SIP später AGPL-3.0; die App bleibt privat).

### Später (nicht in diesem Plan)
- **SIP/VoIP** mit Linphone für Asterisk und Co. (eigenes Konzept: Core-Telecom Self-Managed, TLS/SRTP/ZRTP, UnifiedPush, Build-Variante).
- Anrufnotizen, verschlüsselter Export der Einstellungen, Routing-Regeln im Detail, Transkription.

---

## Entscheidungen (28.09.2026)
1. Name und Paket: **„Telefon“ / `de.ble1st.telefon`**.
2. Lizenz: **GPL-3.0**, später mit SIP AGPL-3.0. Die App bleibt privat.
3. Die Call-Screening-Rolle wird **schon bei der Einrichtung** angefragt (Phase 1).
4. Die **Anrufliste (jetzt Phase 4) kommt vor den Mehrfach-Anrufen (jetzt Phase 5)**.
