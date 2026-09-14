package com.uroflow.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.Study
import com.uroflow.app.processing.ClinicalParameters
import com.uroflow.app.processing.ClinicalParametersCalculator
import com.uroflow.app.processing.FlowCalculator
import com.uroflow.app.repository.StudyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MeasurementState {
    IDLE,
    TARING,
    READY,
    MEASURING,
    FINISHED,
    ERROR
}

class MeasurementViewModel(
    private val studyRepository: StudyRepository
) : ViewModel() {

    private val _liveSamples = MutableStateFlow<List<FlowSample>>(emptyList())
    val liveSamples: StateFlow<List<FlowSample>> = _liveSamples.asStateFlow()

    private val _measurementState = MutableStateFlow(MeasurementState.IDLE)
    val measurementState: StateFlow<MeasurementState> = _measurementState.asStateFlow()

    private val _results = MutableStateFlow<ClinicalParameters?>(null)
    val results: StateFlow<ClinicalParameters?> = _results.asStateFlow()

    private var rawSamples: List<FlowSample> = emptyList()

    fun addSample(pesoGramos: Float, timestamp: Long) {
        val sample = FlowSample(
            id = 0,
            studyId = 0,
            timestamp = timestamp,
            pesoGramos = pesoGramos,
            flujoMlS = 0f
        )
        rawSamples = rawSamples + sample
        _liveSamples.value = FlowCalculator.calculate(rawSamples)
    }

    fun startTare() {
        _measurementState.value = MeasurementState.TARING
    }

    fun tareCompleted() {
        _measurementState.value = MeasurementState.READY
    }

    fun tareFailed() {
        _measurementState.value = MeasurementState.ERROR
    }

    fun startMeasurement() {
        _measurementState.value = MeasurementState.MEASURING
    }

    fun stopMeasurement(sexo: Sexo) {
        val samples = _liveSamples.value
        if (samples.isEmpty()) {
            _measurementState.value = MeasurementState.ERROR
            return
        }
        _results.value = ClinicalParametersCalculator.calculate(samples, sexo)
        _measurementState.value = MeasurementState.FINISHED
    }

    suspend fun saveStudy(userId: Long, sexo: Sexo): Long {
        val samples = _liveSamples.value
        val parameters = _results.value ?: ClinicalParametersCalculator.calculate(samples, sexo)

        val study = Study(
            id = 0,
            userId = userId,
            fechaHora = System.currentTimeMillis(),
            qmax = parameters.qmax,
            qavg = parameters.qavg,
            tvoid = parameters.tvoid,
            tqmax = parameters.tqmax,
            volumenTotal = parameters.volumenTotal,
            qr = parameters.qr,
            clasificacion = parameters.clasificacion,
            notas = null
        )

        return studyRepository.saveStudy(study, samples)
    }

    fun reset() {
        rawSamples = emptyList()
        _liveSamples.value = emptyList()
        _results.value = null
        _measurementState.value = MeasurementState.IDLE
    }

    companion object {
        fun provideFactory(studyRepository: StudyRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MeasurementViewModel(studyRepository) as T
                }
            }
    }
}
