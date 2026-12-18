package com.codefathers.knot.knots

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Database(entities = [Knot::class, KnotFts::class, Activity::class, KnotVector::class], version = 5, exportSchema = false)
abstract class KnotDatabase : RoomDatabase() {
    abstract fun knots(): KnotDao
    abstract fun activity(): ActivityDao
    abstract fun vectors(): VectorDao

    companion object {
        private val V4_TO_V5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `knot_vectors` (`knotId` INTEGER NOT NULL, `model` TEXT NOT NULL, `stamp` INTEGER NOT NULL, `vector` BLOB NOT NULL, PRIMARY KEY(`knotId`))")
            }
        }

        private val V3_TO_V4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `activity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `what` TEXT NOT NULL, `knotId` INTEGER, `title` TEXT, `detail` TEXT)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_activity_at` ON `activity` (`at`)")
            }
        }

        private val V2_TO_V3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE knots ADD COLUMN attachment TEXT")
                db.execSQL("ALTER TABLE knots ADD COLUMN origin TEXT")
            }
        }

        private val V1_TO_V2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE knots ADD COLUMN place TEXT")
                db.execSQL("ALTER TABLE knots ADD COLUMN speaker TEXT")
                db.execSQL("ALTER TABLE knots ADD COLUMN chatTitle TEXT")
            }
        }

        fun open(context: Context): KnotDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = DbKey.passphrase(context)
            return Room.databaseBuilder(context, KnotDatabase::class.java, "knots.db")
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .addMigrations(V1_TO_V2, V2_TO_V3, V3_TO_V4, V4_TO_V5)
                .build()
        }
    }
}

/**
 * The database passphrase is 32 random bytes, stored only in encrypted form. The key that
 * encrypts it lives in the Android Keystore and never leaves it.
 */
private object DbKey {
    private const val ALIAS = "knot_db_key"
    private const val FILE = "db.key"

    fun passphrase(context: Context): ByteArray {
        val file = File(context.noBackupFilesDir, FILE)
        if (file.exists()) {
            val blob = Base64.decode(file.readText(), Base64.NO_WRAP)
            val iv = blob.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
            return cipher.doFinal(blob, 12, blob.size - 12)
        }
        val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val blob = cipher.iv + cipher.doFinal(pass)
        file.writeText(Base64.encodeToString(blob, Base64.NO_WRAP))
        return pass
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }
}
