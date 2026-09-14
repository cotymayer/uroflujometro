package com.uroflow.app.repository

import androidx.room.withTransaction
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.local.dao.FlowSampleDao
import com.uroflow.app.data.local.dao.StudyDao
import com.uroflow.app.data.local.entity.toEntity
import com.uroflow.app.data.local.entity.toModel
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Study
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class StudyRepository(
    private val studyDao: StudyDao,
    private val flowSampleDao: FlowSampleDao,
    private val appDatabase: AppDatabase
) {

    suspend fun saveStudy(study: Study, samples: List<FlowSample>): Long = withContext(Dispatchers.IO) {
        appDatabase.withTransaction {
            val studyId = studyDao.insert(study.toEntity())
            val sampleEntities = samples.map { it.copy(studyId = studyId).toEntity() }
            flowSampleDao.insertAll(sampleEntities)
            studyId
        }
    }

    fun getAllStudies(): Flow<List<Study>> =
        studyDao.getAllStudies().map { list -> list.map { it.toModel() } }

    fun getStudyById(id: Long): Flow<Study?> = studyDao.getStudyById(id).map { it?.toModel() }

    fun getLastStudy(): Flow<Study?> = studyDao.getLastStudy().map { it?.toModel() }

    suspend fun deleteStudy(study: Study) = withContext(Dispatchers.IO) {
        studyDao.deleteStudy(study.toEntity())
    }

    fun getSamplesByStudyId(studyId: Long): Flow<List<FlowSample>> =
        flowSampleDao.getSamplesByStudyId(studyId).map { list -> list.map { it.toModel() } }
}
