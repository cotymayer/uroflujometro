package com.uroflow.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import com.uroflow.app.data.local.entity.StudyEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StudyDao {

    @Insert
    suspend fun insert(study: StudyEntity): Long

    @Query("SELECT * FROM studies ORDER BY fecha_hora DESC")
    fun getAllStudies(): Flow<List<StudyEntity>>

    @Query("SELECT * FROM studies WHERE id = :id")
    fun getStudyById(id: Long): Flow<StudyEntity?>

    @Query("SELECT * FROM studies ORDER BY fecha_hora DESC LIMIT 1")
    fun getLastStudy(): Flow<StudyEntity?>

    @Delete
    suspend fun deleteStudy(study: StudyEntity)
}
