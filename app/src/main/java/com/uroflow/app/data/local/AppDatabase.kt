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
    version = 4,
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

        /**
         * Quita la columna `clasificacion` de `studies` (la app ya no clasifica los estudios)
         * conservando todos los estudios guardados. SQLite viejo no tiene DROP COLUMN, así que
         * se arma la tabla nueva, se copian los datos y se reemplaza. Durante la migración las
         * claves foráneas están desactivadas (Room las activa recién al abrir la base), por lo
         * que borrar la tabla vieja no elimina las muestras asociadas.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `studies_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `userId` INTEGER NOT NULL,
                        `fecha_hora` INTEGER NOT NULL,
                        `qmax` REAL NOT NULL,
                        `qavg` REAL NOT NULL,
                        `tvoid` REAL NOT NULL,
                        `tqmax` REAL NOT NULL,
                        `volumen_total` REAL NOT NULL,
                        `qr` REAL NOT NULL,
                        `notas` TEXT,
                        `t_flujo` REAL NOT NULL DEFAULT 0,
                        FOREIGN KEY(`userId`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `studies_new` (`id`, `userId`, `fecha_hora`, `qmax`, `qavg`, `tvoid`, `tqmax`, `volumen_total`, `qr`, `notas`, `t_flujo`)
                    SELECT `id`, `userId`, `fecha_hora`, `qmax`, `qavg`, `tvoid`, `tqmax`, `volumen_total`, `qr`, `notas`, `t_flujo` FROM `studies`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `studies`")
                db.execSQL("ALTER TABLE `studies_new` RENAME TO `studies`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_studies_userId` ON `studies` (`userId`)")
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
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
