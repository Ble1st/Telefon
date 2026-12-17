# CLAUDE.md

Guidance for Claude Code in this repository.

## Project

Telefon is a personal FOSS **default phone app** (ROLE_DIALER) for Android 15+ (minSdk 35), part of the app suite in sibling folders (`../Nachrichten`, `../Silberling`, …). It is a standalone Gradle project. Plan, phases, decisions and test cards: [PLAN.md](PLAN.md), the source of truth. SIP/VoIP (Linphone/Asterisk) is deliberately out of scope for now.

## Working rules

- **UI only, no call logic.** The app implements `InCallService`; the system's Telephony ConnectionService does the calls. Place calls only via `TelecomManager.placeCall()`. Never block, filter, reroute or delay emergency calls.
- **No `INTERNET`.** It is removed in the manifest with `tools:node="remove"`. Check after dependency changes: `aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk`.
- **Logging is verbose, and redacted.** Log every telecom callback, state change and command through `TLog`. Numbers and names always go through `Redact.number/name/uri`. Never log `Call.toString()`, `Call.Details` or extras bundles raw. `Redact.freeText` runs on every line only as a safety net.
- **Caller-supplied text is untrusted.** Display names, CNAP names and numbers go through `CallerTextSanitizer` before display.
- **The user tests on-device.** End each step with a test card (action → expected → log lines). Cable adb is available here, but every feature must also be diagnosable from the exported in-app logs.
- UI strings are German, in `res/values/strings.xml`. Code comments follow the suite style (German).

## Build & test

- `./gradlew :app:assembleDebug`, then `:app:installDebug`.
- `./gradlew :app:testDebugUnitTest`. JVM tests are in `app/src/test`; keep pure logic (`Redact`, `CallerTextSanitizer`, parsers) Android-free so it stays testable.
- `./gradlew :app:lintDebug`. The only accepted warnings are the AGP/Gradle version hints, which stay in line with the suite.
- Release builds need signing secrets (`TELEFON_KEYSTORE_PATH/_PASSWORD`, `TELEFON_KEY_ALIAS/_PASSWORD` or `app/keystore.properties`); `checkReleaseSigning` fails without them on purpose.
- material3 is pinned to a 1.5.0 alpha for `MaterialExpressiveTheme`; bump it deliberately, never via the BOM.
