package com.uroflow.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.uroflow.app.data.local.dao.FlowSampleDao
import com.uroflow.app.data.local.dao.RawMassSampleDao
import com.uroflow.app.data.local.dao.StudyDao
import com.uroflow.app.data.local.dao.UserDao
import com.uroflow.app.data.local.entity.FlowSampleEntity
import com.uroflow.app.data.local.entity.RawMassSampleEntity
import com.uroflow.app.data.local.entity.StudyEntity
import com.uroflow.app.data.local.entity.UserEntity

@Database(
    entities = [UserEntity::class, StudyEntity::class, FlowSampleEntity::class, RawMassSampleEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun userDao(): UserDao
    abstract fun studyDao(): StudyDao
    abstract fun flowSampleDao(): FlowSampleDao
    abstract fun rawMassSampleDao(): RawMassSampleDao

    companion object {
        private const val DATABASE_NAME = "uroflow_database.db"

        /** Tabla nueva para las masas crudas por lectura (ver [RawMassSampleEntity]); no toca nada existente. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `raw_mass_samples` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `studyId` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `masa_g` REAL NOT NULL,
                        FOREIGN KEY(`studyId`) REFERENCES `studies`(`id`) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_raw_mass_samples_studyId` ON `raw_mass_samples` (`studyId`)")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
