package de.ble1st.telefon.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import de.ble1st.telefon.log.TLog
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Einfache Einstellungen als Schlüssel/Wert (z. B. Filter-Regeln). */
@Entity(tableName = "config")
data class ConfigEntry(@PrimaryKey val key: String, val value: String)

/** Vorwahl-Regel des Anruf-Filters: Nummern, die mit [prefix] beginnen, bekommen [action]. */
@Entity(tableName = "prefix_rules")
data class PrefixRuleEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val prefix: String, val action: Int)

@Entity(tableName = "sms_templates")
data class SmsTemplateEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val text: String, val position: Int)

/** Standard-SIM für eine Nummer (Schlüssel: letzte 8 Ziffern, siehe CallLogGrouping.numberKey). */
@Entity(tableName = "contact_sim")
data class ContactSimEntity(@PrimaryKey val numberKey: String, val component: String, val accountId: String)

@Dao
interface ConfigDao {
    @Query("SELECT * FROM config")
    fun observeAll(): Flow<List<ConfigEntry>>

    @Query("SELECT * FROM config")
    suspend fun all(): List<ConfigEntry>

    @Upsert
    suspend fun put(entry: ConfigEntry)
}

@Dao
interface PrefixRuleDao {
    @Query("SELECT * FROM prefix_rules ORDER BY prefix")
    fun observeAll(): Flow<List<PrefixRuleEntity>>

    @Query("SELECT * FROM prefix_rules")
    suspend fun all(): List<PrefixRuleEntity>

    @Insert
    suspend fun insert(rule: PrefixRuleEntity): Long

    @Query("DELETE FROM prefix_rules WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SmsTemplateDao {
    @Query("SELECT * FROM sms_templates ORDER BY position, id")
    fun observeAll(): Flow<List<SmsTemplateEntity>>

    @Query("SELECT COUNT(*) FROM sms_templates")
    suspend fun count(): Int

    @Insert
    suspend fun insert(template: SmsTemplateEntity): Long

    @Query("UPDATE sms_templates SET text = :text WHERE id = :id")
    suspend fun update(id: Long, text: String)

    @Query("DELETE FROM sms_templates WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface ContactSimDao {
    @Query("SELECT * FROM contact_sim")
    fun observeAll(): Flow<List<ContactSimEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAll(entries: List<ContactSimEntity>)

    @Query("DELETE FROM contact_sim WHERE numberKey IN (:keys)")
    suspend fun deleteAll(keys: List<String>)
}

/**
 * Eigene, mit SQLCipher verschlüsselte Datenbank für Zusatzdaten, die es im System nicht gibt:
 * Filter-Regeln, SMS-Vorlagen, Standard-SIM je Kontakt. Anrufliste, Kontakte und Sperrliste bleiben
 * im System. Backups sind in der App ohnehin aus.
 */
@Database(
    entities = [ConfigEntry::class, PrefixRuleEntity::class, SmsTemplateEntity::class, ContactSimEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class TelefonDatabase : RoomDatabase() {
    abstract fun config(): ConfigDao
    abstract fun prefixRules(): PrefixRuleDao
    abstract fun smsTemplates(): SmsTemplateDao
    abstract fun contactSim(): ContactSimDao

    companion object {
        private const val TAG = "Database"
        private const val DATABASE_NAME = "telefon.db"

        @Volatile
        private var instance: TelefonDatabase? = null

        /** Öffnen ist teuer (Keystore + SQLCipher-KDF) – erster Zugriff daher nie auf dem Main-Thread. */
        fun get(context: Context): TelefonDatabase = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(context: Context): TelefonDatabase {
            val started = System.nanoTime()
            System.loadLibrary("sqlcipher")
            val passphrase = DatabaseKeyStore(context).getOrCreatePassphrase(context.getDatabasePath(DATABASE_NAME))
            // Die Factory hält das Array für jede neue Verbindung – nicht nachträglich überschreiben.
            return Room.databaseBuilder(context, TelefonDatabase::class.java, DATABASE_NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
                .also { TLog.i(TAG, "Datenbank bereit in ${(System.nanoTime() - started) / 1_000_000} ms") }
        }
    }
}
