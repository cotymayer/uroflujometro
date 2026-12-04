package com.uroflow.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.local.SessionManager
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Study
import com.uroflow.app.repository.StudyRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Historial de estudios del paciente con sesión activa (no mezcla estudios entre pacientes). */
class HistoryViewModel(
    application: Application,
    private val studyRepository: StudyRepository,
    private val userId: Long
) : AndroidViewModel(application) {

    private val _studies = MutableStateFlow<List<Study>>(emptyList())
    val studies: StateFlow<List<Study>> = _studies.asStateFlow()

    private val _selectedStudy = MutableStateFlow<Study?>(null)
    val selectedStudy: StateFlow<Study?> = _selectedStudy.asStateFlow()

    private val _selectedStudySamples = MutableStateFlow<List<FlowSample>>(emptyList())
    val selectedStudySamples: StateFlow<List<FlowSample>> = _selectedStudySamples.asStateFlow()

    private var selectedStudySamplesJob: Job? = null

    init {
        viewModelScope.launch {
            studyRepository.getStudiesForUser(userId).collect { list ->
                _studies.value = list
            }
        }
    }

    fun selectStudy(study: Study) {
        _selectedStudy.value = study

        selectedStudySamplesJob?.cancel()
        selectedStudySamplesJob = viewModelScope.launch {
            studyRepository.getSamplesByStudyId(study.id).collect { samples ->
                _selectedStudySamples.value = samples
            }
        }
    }

    fun deleteStudy(study: Study) {
        viewModelScope.launch {
            studyRepository.deleteStudy(study)
            if (_selectedStudy.value?.id == study.id) {
                selectedStudySamplesJob?.cancel()
                _selectedStudy.value = null
                _selectedStudySamples.value = emptyList()
            }
        }
    }

    companion object {
        fun provideFactory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val db = AppDatabase.getInstance(application)
                    val repository = StudyRepository(db.studyDao(), db.flowSampleDao(), db, db.rawMassSampleDao())
                    val userId = SessionManager(application).getSessionUserId()
                    return HistoryViewModel(application, repository, userId) as T
                }
            }
    }
}
