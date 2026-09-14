package com.uroflow.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.uroflow.app.data.local.entity.FlowSampleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FlowSampleDao {

    @Insert
    suspend fun insert(sample: FlowSampleEntity): Long

    @Insert
    suspend fun insertAll(samples: List<FlowSampleEntity>)

    @Query("SELECT * FROM flow_samples WHERE studyId = :studyId ORDER BY timestamp ASC")
    fun getSamplesByStudyId(studyId: Long): Flow<List<FlowSampleEntity>>

    @Query("DELETE FROM flow_samples WHERE studyId = :studyId")
    suspend fun deleteSamplesByStudyId(studyId: Long)
}
