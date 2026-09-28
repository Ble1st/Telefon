# InCallService/CallScreeningService werden über das Manifest referenziert und von R8 dadurch
# automatisch behalten.

# sqlcipher-android registriert seine JNI-Methoden über Klassen-/Methodennamen. Die AAR bringt diese
# Regeln als consumer-rules mit; hier zusätzlich festgehalten (wie in Nachrichten), damit ein Update
# der Lib ohne Consumer-Regeln nicht still zu einem Absturz beim Öffnen der Datenbank im Release führt.
-keep,includedescriptorclasses class net.zetetic.database.** { *; }
-keep,includedescriptorclasses interface net.zetetic.database.** { *; }
-keepclasseswithmembernames class net.zetetic.database.** { native <methods>; }
-dontwarn net.zetetic.database.**
