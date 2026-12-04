package com.uroflow.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.uroflow.app.data.local.entity.RawMassSampleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RawMassSampleDao {

    @Insert
    suspend fun insertAll(samples: List<RawMassSampleEntity>)

    @Query("SELECT * FROM raw_mass_samples WHERE studyId = :studyId ORDER BY timestamp ASC")
    fun getSamplesByStudyId(studyId: Long): Flow<List<RawMassSampleEntity>>

    @Query("DELETE FROM raw_mass_samples WHERE studyId = :studyId")
    suspend fun deleteSamplesByStudyId(studyId: Long)
}
