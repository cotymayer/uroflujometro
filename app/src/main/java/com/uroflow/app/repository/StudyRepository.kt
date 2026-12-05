package com.uroflow.app.repository

import androidx.room.withTransaction
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.local.dao.FlowSampleDao
import com.uroflow.app.data.local.dao.RawMassSampleDao
import com.uroflow.app.data.local.dao.StudyDao
import com.uroflow.app.data.local.entity.toEntity
import com.uroflow.app.data.local.entity.toModel
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.RawMassSample
import com.uroflow.app.data.model.Study
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class StudyRepository(
    private val studyDao: StudyDao,
    private val flowSampleDao: FlowSampleDao,
    private val appDatabase: AppDatabase,
    private val rawMassSampleDao: RawMassSampleDao? = null
) {

    /**
     * @param rawMassSamples masas crudas de la medición (mensajes "M,..."), para poder
     *   reprocesarlas en el futuro. Vacía con el firmware definitivo, que no las envía
     *   (solo las mandaba uno de desarrollo): no inserta nada en ese caso.
     */
    suspend fun saveStudy(
        study: Study,
        samples: List<FlowSample>,
        rawMassSamples: List<RawMassSample> = emptyList()
    ): Long = withContext(Dispatchers.IO) {
        appDatabase.withTransaction {
            val studyId = studyDao.insert(study.toEntity())
            val sampleEntities = samples.map { it.copy(studyId = studyId).toEntity() }
            flowSampleDao.insertAll(sampleEntities)
            if (rawMassSamples.isNotEmpty() && rawMassSampleDao != null) {
                val rawEntities = rawMassSamples.map { it.copy(studyId = studyId).toEntity() }
                rawMassSampleDao.insertAll(rawEntities)
            }
            studyId
        }
    }

    fun getStudiesForUser(userId: Long): Flow<List<Study>> =
        studyDao.getStudiesByUserId(userId).map { list -> list.map { it.toModel() } }

    fun getStudyById(id: Long): Flow<Study?> = studyDao.getStudyById(id).map { it?.toModel() }

    suspend fun deleteStudy(study: Study) = withContext(Dispatchers.IO) {
        studyDao.deleteStudy(study.toEntity())
    }

    fun getSamplesByStudyId(studyId: Long): Flow<List<FlowSample>> =
        flowSampleDao.getSamplesByStudyId(studyId).map { list -> list.map { it.toModel() } }

    /** Vacío para estudios guardados con un firmware viejo que no mandaba "M,...". */
    fun getRawMassSamplesByStudyId(studyId: Long): Flow<List<RawMassSample>> =
        rawMassSampleDao?.getSamplesByStudyId(studyId)?.map { list -> list.map { it.toModel() } }
            ?: flowOf(emptyList())
}
