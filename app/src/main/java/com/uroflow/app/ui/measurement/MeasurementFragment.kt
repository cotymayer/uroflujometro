package com.uroflow.app.ui.measurement

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.uroflow.app.R
import com.uroflow.app.ble.BleManager
import com.uroflow.app.ble.BleState
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.databinding.FragmentMeasurementBinding
import com.uroflow.app.repository.StudyRepository
import com.uroflow.app.utils.ChartUtils
import com.uroflow.app.utils.Formatters
import com.uroflow.app.utils.IcsReference
import com.uroflow.app.viewmodel.AuthViewModel
import com.uroflow.app.viewmodel.MeasurementState
import com.uroflow.app.viewmodel.MeasurementViewModel
import kotlinx.coroutines.launch

class MeasurementFragment : Fragment() {

    private var _binding: FragmentMeasurementBinding? = null
    private val binding get() = _binding!!

    private lateinit var bleManager: BleManager

    private val measurementViewModel: MeasurementViewModel by activityViewModels {
        val db = AppDatabase.getInstance(requireActivity().application)
        MeasurementViewModel.provideFactory(
            StudyRepository(db.studyDao(), db.flowSampleDao(), db, db.rawMassSampleDao()),
            BleManager.getInstance(requireContext())
        )
    }

    private val authViewModel: AuthViewModel by activityViewModels {
        AuthViewModel.provideFactory(requireActivity().application)
    }

    private var hasHandledFinish = false
    private var hasShownConnectionLostDialog = false
    private var hasWarnedBatteryLow = false

    /** Throttle del redibujo del gráfico: las muestras llegan a 10 Hz, no hace falta más de esto. */
    private var lastChartRedrawAtMs = 0L

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMeasurementBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        bleManager = BleManager.getInstance(requireContext())

        binding.statFlowActual.textStatLabel.text = getString(R.string.stat_flow_actual)
        binding.statElapsedTime.textStatLabel.text = getString(R.string.stat_elapsed_time)
        binding.statVolume.textStatLabel.text = getString(R.string.stat_volume)
        binding.statQmaxParcial.textStatLabel.text = getString(R.string.stat_qmax_parcial)

        binding.buttonStopManually.setOnClickListener { stopManually() }

        val sexo = currentSexo()
        if (sexo == null) {
            findNavController().popBackStack()
            return
        }
        // El ViewModel se suscribe a las muestras/mensajes del dispositivo y RECIÉN
        // DESPUÉS manda "INICIAR" (ver MeasurementViewModel.startMeasurement): así no se
        // pierde ninguna muestra por una carrera entre el comando y la suscripción.
        measurementViewModel.startMeasurement(sexo)

        observeSamples()
        observeLiveQmax()
        observeMeasurementState()
        observeBleConnection()
        observeDeviceErrors()
        observeBattery()
    }

    private fun currentSexo(): Sexo? = authViewModel.currentUser.value?.sexo

    private fun stopManually() {
        measurementViewModel.stopManually()
    }

    private fun observeDeviceErrors() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                measurementViewModel.deviceErrors.collect { reason ->
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.device_error_format, reason),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun observeBattery() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleManager.batteryLow.collect { low ->
                    if (low && !hasWarnedBatteryLow) {
                        hasWarnedBatteryLow = true
                        Toast.makeText(
                            requireContext(),
                            R.string.toast_battery_low_during_measurement,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    private fun observeLiveQmax() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                measurementViewModel.liveQmax.collect { qmax ->
                    binding.statQmaxParcial.textStatValue.text = Formatters.formatMlS(qmax)
                }
            }
        }
    }

    private fun observeSamples() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                measurementViewModel.liveSamples.collect { samples ->
                    updateStats(samples)
                    // El gráfico entero se redibuja acá (MPAndroidChart no soporta agregar un
                    // punto incremental de forma simple sobre este mismo LineData compartido
                    // entre 3 pantallas), así que limitamos la frecuencia real de redibujo a
                    // ~5 Hz en vez de las 10 Hz a las que llegan las muestras: a esa velocidad
                    // ya no se nota visualmente y se ahorra layout/measure innecesario.
                    val now = System.currentTimeMillis()
                    if (now - lastChartRedrawAtMs >= CHART_REDRAW_INTERVAL_MS) {
                        lastChartRedrawAtMs = now
                        redrawChart(samples)
                    }
                }
            }
        }
    }

    private fun updateStats(samples: List<FlowSample>) {
        val currentFlow = samples.lastOrNull()?.flujoMlS?.coerceAtLeast(0f) ?: 0f
        val elapsedSeconds = if (samples.size >= 2) {
            (samples.last().timestamp - samples.first().timestamp) / 1000f
        } else {
            0f
        }
        // Volumen en vivo = gramos de la ÚLTIMA muestra, no flujo integrado en el tiempo:
        // una sola muestra perdida en el camino subestimaría un volumen integrado.
        val accumulatedVolume = samples.lastOrNull()?.pesoGramos ?: 0f

        binding.statFlowActual.textStatValue.text = Formatters.formatMlS(currentFlow)
        binding.statElapsedTime.textStatValue.text = Formatters.formatSeconds(elapsedSeconds)
        binding.statVolume.textStatValue.text = Formatters.formatMl(accumulatedVolume)
    }

    private fun redrawChart(samples: List<FlowSample>) {
        val results = measurementViewModel.results.value
        ChartUtils.renderFlowChart(
            chart = binding.chartFlow,
            samples = samples,
            qmax = results?.qmax,
            tQmaxSeconds = results?.tqmax,
            voidingStartMs = measurementViewModel.voidingStartMs.value,
            voidingEndMs = measurementViewModel.voidingEndMs.value
        )
    }

    private fun observeMeasurementState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                measurementViewModel.measurementState.collect { state ->
                    binding.chipRec.visibility = if (state == MeasurementState.MEASURING) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }

                    if (state != MeasurementState.MEASURING) {
                        // Redibujo final sin throttle: que la curva mostrada acá coincida
                        // exacto con la que se va a ver en Resultados, sin puntos de más
                        // que se hayan perdido por el límite de ~5 Hz de arriba.
                        redrawChart(measurementViewModel.liveSamples.value)
                    }

                    if (state == MeasurementState.FINISHED && !hasHandledFinish) {
                        hasHandledFinish = true
                        handleFinished()
                    }
                }
            }
        }
    }

    private fun handleFinished() {
        val volume = measurementViewModel.results.value?.volumenTotal ?: 0f
        if (volume < IcsReference.MIN_VOLUME_ML) {
            showInsufficientVolumeDialog(volume)
        } else {
            navigateToResults()
        }
    }

    private fun navigateToResults(notas: String? = null) {
        val userId = authViewModel.currentUser.value?.id
        val sexo = currentSexo()
        if (userId == null || sexo == null) {
            findNavController().navigate(R.id.action_measurementFragment_to_resultsFragment)
            return
        }
        // Persistimos el estudio antes de mostrar Resultados: es lo que hace que después
        // aparezca en Home ("último estudio") y en Historial.
        viewLifecycleOwner.lifecycleScope.launch {
            measurementViewModel.saveStudy(userId, sexo, notas)
            findNavController().navigate(R.id.action_measurementFragment_to_resultsFragment)
        }
    }

    private fun showInsufficientVolumeDialog(volume: Float) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dialog_insufficient_volume_title)
            .setMessage(getString(R.string.dialog_insufficient_volume_message, volume.toInt()))
            .setCancelable(false)
            .setPositiveButton(R.string.btn_save_anyway) { _, _ ->
                navigateToResults(getString(R.string.study_invalid_reason_low_volume))
            }
            .setNegativeButton(R.string.btn_discard_and_repeat) { _, _ ->
                measurementViewModel.reset()
                findNavController().popBackStack(R.id.preMeasurementFragment, false)
            }
            .show()
    }

    private fun observeBleConnection() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleManager.bleState.collect { state ->
                    val stillMeasuring = measurementViewModel.measurementState.value == MeasurementState.MEASURING
                    val lost = state == BleState.DISCONNECTED || state == BleState.ERROR
                    if (stillMeasuring && lost && !hasShownConnectionLostDialog) {
                        hasShownConnectionLostDialog = true
                        showConnectionLostDialog()
                    }
                }
            }
        }
    }

    private fun showConnectionLostDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dialog_connection_lost_title)
            .setMessage(R.string.dialog_connection_lost_message)
            .setCancelable(false)
            .setPositiveButton(R.string.btn_view_partial_data) { _, _ -> stopManually() }
            .setNegativeButton(R.string.btn_discard_study) { _, _ ->
                measurementViewModel.reset()
                findNavController().navigate(R.id.action_measurementFragment_to_homeFragment)
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val CHART_REDRAW_INTERVAL_MS = 200L // ~5 Hz
    }
}
