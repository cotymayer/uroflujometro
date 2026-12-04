package com.uroflow.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.uroflow.app.ble.BleDataSource
import com.uroflow.app.ble.BleMessage
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.RawMassSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.Study
import com.uroflow.app.processing.ClinicalParameters
import com.uroflow.app.processing.ClinicalParametersCalculator
import com.uroflow.app.repository.StudyRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class MeasurementState {
    IDLE,
    TARING,
    READY,
    MEASURING,
    FINISHED,
    ERROR
}

/**
 * Colecta las muestras y mensajes BLE en [viewModelScope] (no en el Fragment): así sobreviven
 * a que el Fragment se pause/recree (rotación, el usuario cambia de app un instante) sin
 * perder ninguna muestra de la medición en curso, cosa que si se escuchaba desde
 * `repeatOnLifecycle(STARTED)` en el Fragment sí podía pasar.
 */
class MeasurementViewModel(
    private val studyRepository: StudyRepository,
    private val bleDataSource: BleDataSource
) : ViewModel() {

    private val _liveSamples = MutableStateFlow<List<FlowSample>>(emptyList())
    val liveSamples: StateFlow<List<FlowSample>> = _liveSamples.asStateFlow()

    private val _measurementState = MutableStateFlow(MeasurementState.IDLE)
    val measurementState: StateFlow<MeasurementState> = _measurementState.asStateFlow()

    private val _results = MutableStateFlow<ClinicalParameters?>(null)
    val results: StateFlow<ClinicalParameters?> = _results.asStateFlow()

    /**
     * Qmax "en vivo" para el stat card de Medición: máximo del promedio móvil de 20 muestras
     * (2 s a 10 Hz), el mismo criterio que usa el firmware (N_QMAX) para su propio Qmax. El
     * máximo del flujo CRUDO da un número mayor al real (un pico de una sola muestra),
     * confunde al usuario y no coincide con lo que después manda el RESUMEN.
     */
    private val _liveQmax = MutableStateFlow(0f)
    val liveQmax: StateFlow<Float> = _liveQmax.asStateFlow()

    private val _voidingStartMs = MutableStateFlow<Long?>(null)
    val voidingStartMs: StateFlow<Long?> = _voidingStartMs.asStateFlow()

    private val _voidingEndMs = MutableStateFlow<Long?>(null)
    val voidingEndMs: StateFlow<Long?> = _voidingEndMs.asStateFlow()

    /** Motivo por el que este estudio quedó marcado como no interpretable, si se guardó igual. */
    private val _invalidReason = MutableStateFlow<String?>(null)
    val invalidReason: StateFlow<String?> = _invalidReason.asStateFlow()

    /** Errores puntuales del dispositivo durante la medición (HX_ERR, ERR:...), para un Toast. */
    private val _deviceErrors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val deviceErrors: SharedFlow<String> = _deviceErrors.asSharedFlow()

    private var currentSexo: Sexo? = null
    private var samplesJob: Job? = null
    private var rawSamplesJob: Job? = null
    private var messagesJob: Job? = null

    // Ventana móvil de QMAX_WINDOW_SIZE muestras para el Qmax en vivo (ver updateLiveQmax).
    private val movingWindow = ArrayDeque<Float>()
    private var movingSum = 0f

    /**
     * Masas crudas acumuladas ("M,<ms>,<masa_g>") durante la medición en curso, solo para
     * persistirlas con el estudio ([saveStudy]) por trazabilidad (sección 8.1.1): no se usan
     * para calcular ningún parámetro ni para la curva en vivo, que siempre vienen de las "D"
     * ya procesadas por el firmware (ver [addSample]). Con un firmware viejo que nunca manda
     * "M,..." queda vacío y no se guarda nada en `raw_mass_samples`.
     */
    private val rawMassBuffer = mutableListOf<RawMassSample>()

    fun startTare() {
        _measurementState.value = MeasurementState.TARING
    }

    fun tareCompleted() {
        _measurementState.value = MeasurementState.READY
    }

    fun tareFailed() {
        _measurementState.value = MeasurementState.ERROR
    }

    /**
     * Arranca la medición. El orden acá importa: primero nos suscribimos a
     * [BleDataSource.samples]/[BleDataSource.messages] y RECIÉN DESPUÉS mandamos "INICIAR".
     * Si se mandara el comando antes de suscribirse habría una ventana (chica pero real) en
     * la que el firmware ya podría estar emitiendo las primeras muestras sin que nadie las
     * escuche todavía (un `SharedFlow` con replay=0 no se las guarda para un colector tardío).
     */
    fun startMeasurement(sexo: Sexo) {
        currentSexo = sexo
        _liveSamples.value = emptyList()
        _results.value = null
        _invalidReason.value = null
        _liveQmax.value = 0f
        _voidingStartMs.value = null
        _voidingEndMs.value = null
        movingWindow.clear()
        movingSum = 0f
        rawMassBuffer.clear()
        _measurementState.value = MeasurementState.MEASURING

        samplesJob?.cancel()
        samplesJob = viewModelScope.launch {
            bleDataSource.samples.collect { sample ->
                if (_measurementState.value != MeasurementState.MEASURING) return@collect
                addSample(sample.gramos, sample.flujoMlS, sample.elapsedMs)
            }
        }
        rawSamplesJob?.cancel()
        rawSamplesJob = viewModelScope.launch {
            bleDataSource.rawMassReadings.collect { reading ->
                if (_measurementState.value != MeasurementState.MEASURING) return@collect
                // Solo se acumulan para guardarlas con el estudio (trazabilidad); no alimentan
                // ni la curva en vivo ni el cálculo de parámetros (ver [rawMassBuffer]).
                rawMassBuffer += RawMassSample(
                    id = 0,
                    studyId = 0,
                    timestamp = reading.elapsedMs,
                    masaG = reading.masaG
                )
            }
        }
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            bleDataSource.messages.collect { message -> handleMessage(message) }
        }

        bleDataSource.sendStartMeasurement()
    }

    /**
     * El firmware ya manda el flujo calculado (pendiente por mínimos cuadrados sobre el
     * peso filtrado) en cada "D,<ms>,<g>,<q>": acá solo se acumula, no se vuelve a derivar.
     * El volumen en vivo lo saca directo el Fragment del <g> de la última muestra (no se
     * integra flujo × tiempo acá tampoco).
     */
    fun addSample(pesoGramos: Float, flujoMlS: Float, timestampMs: Long) {
        val sample = FlowSample(
            id = 0,
            studyId = 0,
            timestamp = timestampMs,
            pesoGramos = pesoGramos,
            flujoMlS = flujoMlS
        )
        _liveSamples.value = _liveSamples.value + sample
        updateLiveQmax(flujoMlS)
    }

    private fun updateLiveQmax(flujoMlS: Float) {
        movingWindow.addLast(flujoMlS)
        movingSum += flujoMlS
        if (movingWindow.size > QMAX_WINDOW_SIZE) {
            movingSum -= movingWindow.removeFirst()
        }
        if (movingWindow.size == QMAX_WINDOW_SIZE) {
            val avg = movingSum / QMAX_WINDOW_SIZE
            if (avg > _liveQmax.value) _liveQmax.value = avg
        }
    }

    private fun handleMessage(message: BleMessage) {
        when (message) {
            is BleMessage.VoidingStarted -> _voidingStartMs.value = message.elapsedMs
            is BleMessage.VoidingEnded -> _voidingEndMs.value = message.elapsedMs
            is BleMessage.Summary -> {
                // El firmware sigue mandando "D,..." después del RESUMEN hasta que se le
                // pide DETENER explícitamente: si no lo hacemos acá, sigue transmitiendo
                // (y la app "escuchando") para siempre.
                bleDataSource.sendStopMeasurement()
                applyFirmwareSummary(message)
            }
            is BleMessage.DeviceError -> _deviceErrors.tryEmit(message.reason)
            else -> Unit
        }
    }

    /** Fin de micción detectado por el propio firmware: se usan los seis valores del RESUMEN tal cual. */
    private fun applyFirmwareSummary(summary: BleMessage.Summary) {
        val sexo = currentSexo ?: return
        _results.value = ClinicalParametersCalculator.fromFirmwareSummary(
            volumenMl = summary.volumenMl,
            qmax = summary.qmax,
            qavg = summary.qavg,
            tFlujoS = summary.tFlujoS,
            tMiccionS = summary.tMiccionS,
            tAQmaxS = summary.tAQmaxS,
            sexo = sexo
        )
        _measurementState.value = MeasurementState.FINISHED
        cancelJobs()
    }

    /**
     * Corte manual ("Detener manualmente") o por pérdida de conexión: no llegó (o no va a
     * llegar) el RESUMEN, así que se recalcula a partir de las muestras D acumuladas hasta
     * ahora, con las mismas reglas que usa el firmware (ver
     * [ClinicalParametersCalculator.calculate]).
     */
    fun stopManually() {
        bleDataSource.sendStopMeasurement()
        val sexo = currentSexo
        val samples = _liveSamples.value
        if (sexo == null || samples.isEmpty()) {
            _measurementState.value = MeasurementState.ERROR
            cancelJobs()
            return
        }
        _results.value = ClinicalParametersCalculator.calculate(samples, sexo)
        _measurementState.value = MeasurementState.FINISHED
        cancelJobs()
    }

    private fun cancelJobs() {
        samplesJob?.cancel()
        rawSamplesJob?.cancel()
        messagesJob?.cancel()
    }

    /** @param notas si no es null, el estudio queda marcado como no interpretable con ese motivo. */
    suspend fun saveStudy(userId: Long, sexo: Sexo, notas: String? = null): Long {
        val samples = _liveSamples.value
        val parameters = _results.value ?: ClinicalParametersCalculator.calculate(samples, sexo)
        _invalidReason.value = notas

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
            notas = notas,
            tFlujo = parameters.tFlujo
        )

        // Las masas crudas solo existen si el firmware mandó "M,...": con uno viejo queda
        // vacío y StudyRepository no inserta nada en raw_mass_samples.
        return studyRepository.saveStudy(study, samples, rawMassBuffer.toList())
    }

    fun reset() {
        cancelJobs()
        currentSexo = null
        movingWindow.clear()
        movingSum = 0f
        rawMassBuffer.clear()
        _liveSamples.value = emptyList()
        _results.value = null
        _invalidReason.value = null
        _liveQmax.value = 0f
        _voidingStartMs.value = null
        _voidingEndMs.value = null
        _measurementState.value = MeasurementState.IDLE
    }

    override fun onCleared() {
        super.onCleared()
        cancelJobs()
    }

    companion object {
        /** N_QMAX del firmware. */
        private const val QMAX_WINDOW_SIZE = 20

        fun provideFactory(
            studyRepository: StudyRepository,
            bleDataSource: BleDataSource
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MeasurementViewModel(studyRepository, bleDataSource) as T
                }
            }
    }
}
