package de.ble1st.telefon.data

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import de.ble1st.telefon.log.TLog
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Passphrase der SQLCipher-Datenbank – Muster aus Nachrichten (`DatabaseKeyStore`), ohne die dortige
 * Legacy-Übernahme: Die Passphrase liegt nie im Klartext auf der Platte, sondern mit einem nicht
 * exportierbaren AES-256-GCM-Schlüssel aus dem Android Keystore verschlüsselt ("IV || Chiffrat",
 * Base64) in app-privaten SharedPreferences.
 *
 * Bewusst **ohne** `setUnlockedDeviceRequired`/Nutzer-Authentifizierung: Der Anruf-Filter liest die
 * Regeln auch bei gesperrtem Gerät. Schreiben mit `commit()`, damit eine neu angelegte Datenbank
 * nie mit einem verlorenen Schlüssel dasteht.
 */
class DatabaseKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /**
     * Passphrase für [databaseFile]. Ist sie für eine vorhandene Datenbank nicht mehr lesbar
     * (Keystore-Schlüssel verloren), wird die Datenbank beiseitegelegt und neu begonnen – sie enthält
     * nur Einstellungen (Regeln, Vorlagen, SIM je Kontakt), ein Absturz bei jedem Start wäre schlimmer.
     */
    fun getOrCreatePassphrase(databaseFile: File): ByteArray {
        loadCurrent()?.let { return it }
        if (databaseFile.exists()) {
            TLog.e(TAG, "Datenbank vorhanden, aber keine Passphrase mehr lesbar – lege sie beiseite und beginne neu")
            quarantine(databaseFile)
        }
        val generated = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        store(generated)
        TLog.i(TAG, "Neue Datenbank-Passphrase erzeugt")
        return generated
    }

    private fun loadCurrent(): ByteArray? {
        val encoded = prefs.getString(KEY_PASSPHRASE_ENCRYPTED, null) ?: return null
        return try {
            decrypt(encoded)
        } catch (e: GeneralSecurityException) {
            TLog.e(TAG, "Gespeicherte Passphrase nicht entschlüsselbar (${e.javaClass.simpleName})", e)
            null
        } catch (e: IllegalStateException) {
            TLog.e(TAG, "Keystore-Schlüssel nicht nutzbar (${e.javaClass.simpleName})", e)
            null
        } catch (e: IllegalArgumentException) {
            TLog.e(TAG, "Gespeicherte Passphrase ist beschädigt (${e.javaClass.simpleName})", e)
            null
        }
    }

    /** Synchron schreiben und per Rückweg prüfen, bevor die Datenbank damit angelegt wird. */
    @SuppressLint("UseKtx") // edit(commit = true) {} liefert das Ergebnis von commit() nicht zurück
    private fun store(passphrase: ByteArray) {
        val encoded = encrypt(passphrase)
        check(decrypt(encoded).contentEquals(passphrase)) { "Passphrase-Rückweg fehlgeschlagen" }
        check(prefs.edit().putString(KEY_PASSPHRASE_ENCRYPTED, encoded).commit()) { "Passphrase konnte nicht gespeichert werden" }
    }

    private fun quarantine(databaseFile: File) {
        val suffix = ".unreadable-${System.currentTimeMillis()}"
        for (name in listOf(databaseFile.name, "${databaseFile.name}-wal", "${databaseFile.name}-shm", "${databaseFile.name}-journal")) {
            val file = File(databaseFile.parentFile, name)
            if (file.exists() && !file.renameTo(File(file.path + suffix))) {
                TLog.e(TAG, "Konnte $name nicht beiseitelegen – lösche sie")
                file.delete()
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): ByteArray {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_BYTES) { "Chiffrat zu kurz" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Kein wiederverwendeter IV: encrypt() laesst sich den IV vom Cipher erzeugen und stellt ihn
        // dem Chiffrat voran, decrypt() liest genau diesen IV hier wieder aus.
        // nosemgrep: kotlin.lang.security.gcm-detection.gcm-detection
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, combined, 0, IV_BYTES))
        return cipher.doFinal(combined, IV_BYTES, combined.size - IV_BYTES)
    }

    private companion object {
        const val TAG = "DbKeyStore"
        const val PREFS_FILE = "telefon_db_key"
        const val KEY_PASSPHRASE_ENCRYPTED = "db_passphrase_encrypted"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "telefon_db_passphrase"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val IV_BYTES = 12
        const val PASSPHRASE_BYTES = 32
    }
}
