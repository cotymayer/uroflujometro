package com.uroflow.app.ui.measurement

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
        MeasurementViewModel.provideFactory(StudyRepository(db.studyDao(), db.flowSampleDao(), db))
    }

    private val authViewModel: AuthViewModel by activityViewModels {
        AuthViewModel.provideFactory(requireActivity().application)
    }

    private var hasHandledFinish = false
    private var hasShownConnectionLostDialog = false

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

        measurementViewModel.startMeasurement()

        observeWeight()
        observeSamples()
        observeMeasurementState()
        observeBleConnection()
    }

    private fun currentSexo(): Sexo? = authViewModel.currentUser.value?.sexo

    private fun stopManually() {
        val sexo = currentSexo() ?: return
        measurementViewModel.stopMeasurement(sexo)
    }

    private fun observeWeight() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleManager.latestWeight.collect { weight ->
                    if (weight == null) return@collect
                    if (measurementViewModel.measurementState.value != MeasurementState.MEASURING) return@collect
                    measurementViewModel.addSample(weight, System.currentTimeMillis())
                }
            }
        }
    }

    private fun observeSamples() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                measurementViewModel.liveSamples.collect { samples ->
                    updateChartAndStats(samples)
                    checkAutoStop(samples)
                }
            }
        }
    }

    private fun updateChartAndStats(samples: List<FlowSample>) {
        val qmaxParcial = samples.maxOfOrNull { it.flujoMlS } ?: 0f
        val currentFlow = samples.lastOrNull()?.flujoMlS ?: 0f
        val elapsedSeconds = if (samples.size >= 2) {
            (samples.last().timestamp - samples.first().timestamp) / 1000f
        } else {
            0f
        }
        val accumulatedVolume = samples.lastOrNull()?.pesoGramos ?: 0f

        binding.statFlowActual.textStatValue.text = Formatters.formatMlS(currentFlow)
        binding.statElapsedTime.textStatValue.text = Formatters.formatSeconds(elapsedSeconds)
        binding.statVolume.textStatValue.text = Formatters.formatMl(accumulatedVolume)
        binding.statQmaxParcial.textStatValue.text = Formatters.formatMlS(qmaxParcial)

        ChartUtils.renderFlowChart(binding.chartFlow, samples)
    }

    private fun checkAutoStop(samples: List<FlowSample>) {
        if (measurementViewModel.measurementState.value != MeasurementState.MEASURING) return
        if (samples.isEmpty()) return

        val lastTimestamp = samples.last().timestamp
        val window = samples.filter { lastTimestamp - it.timestamp <= PLATEAU_WINDOW_MS }
        val windowSpanMs = lastTimestamp - (window.firstOrNull()?.timestamp ?: lastTimestamp)
        if (windowSpanMs < PLATEAU_WINDOW_MS) return

        val variation = window.maxOf { it.pesoGramos } - window.minOf { it.pesoGramos }
        if (variation <= PLATEAU_THRESHOLD_GRAMS) {
            val sexo = currentSexo() ?: return
            measurementViewModel.stopMeasurement(sexo)
        }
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
        if (volume < MIN_VOLUME_ML) {
            showInsufficientVolumeDialog(volume)
        } else {
            navigateToResults()
        }
    }

    private fun navigateToResults() {
        val userId = authViewModel.currentUser.value?.id
        val sexo = currentSexo()
        if (userId == null || sexo == null) {
            findNavController().navigate(R.id.action_measurementFragment_to_resultsFragment)
            return
        }
        // Persistimos el estudio antes de mostrar Resultados: es lo que hace que después
        // aparezca en Home ("último estudio") y en Historial.
        viewLifecycleOwner.lifecycleScope.launch {
            measurementViewModel.saveStudy(userId, sexo)
            findNavController().navigate(R.id.action_measurementFragment_to_resultsFragment)
        }
    }

    private fun showInsufficientVolumeDialog(volume: Float) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dialog_insufficient_volume_title)
            .setMessage(getString(R.string.dialog_insufficient_volume_message, volume.toInt()))
            .setCancelable(false)
            .setPositiveButton(R.string.btn_save_anyway) { _, _ -> navigateToResults() }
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
        private const val PLATEAU_WINDOW_MS = 5000L
        private const val PLATEAU_THRESHOLD_GRAMS = 2f
        private const val MIN_VOLUME_ML = 150f
    }
}
