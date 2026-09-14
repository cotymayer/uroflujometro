package com.uroflow.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.uroflow.app.data.local.dao.FlowSampleDao
import com.uroflow.app.data.local.dao.StudyDao
import com.uroflow.app.data.local.dao.UserDao
import com.uroflow.app.data.local.entity.FlowSampleEntity
import com.uroflow.app.data.local.entity.StudyEntity
import com.uroflow.app.data.local.entity.UserEntity

@Database(
    entities = [UserEntity::class, StudyEntity::class, FlowSampleEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun userDao(): UserDao
    abstract fun studyDao(): StudyDao
    abstract fun flowSampleDao(): FlowSampleDao

    companion object {
        private const val DATABASE_NAME = "uroflow_database.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
