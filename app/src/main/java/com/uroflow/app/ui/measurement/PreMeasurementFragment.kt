package com.uroflow.app.ui.measurement

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.uroflow.app.R
import com.uroflow.app.ble.BleManager
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.databinding.FragmentPreMeasurementBinding
import com.uroflow.app.repository.StudyRepository
import com.uroflow.app.viewmodel.MeasurementState
import com.uroflow.app.viewmodel.MeasurementViewModel
import kotlinx.coroutines.launch

class PreMeasurementFragment : Fragment() {

    private var _binding: FragmentPreMeasurementBinding? = null
    private val binding get() = _binding!!

    private lateinit var bleManager: BleManager

    private val measurementViewModel: MeasurementViewModel by activityViewModels {
        val db = AppDatabase.getInstance(requireActivity().application)
        MeasurementViewModel.provideFactory(StudyRepository(db.studyDao(), db.flowSampleDao(), db))
    }

    /** Lecturas de peso acumuladas durante la tara actual, para evaluar estabilidad. */
    private val tareReadings = mutableListOf<Float>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPreMeasurementBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        bleManager = BleManager.getInstance(requireContext())

        setupSteps()

        binding.buttonBack.setOnClickListener { findNavController().popBackStack() }
        binding.buttonTare.setOnClickListener { startTare() }
        binding.buttonRetryTare.setOnClickListener { startTare() }
        binding.buttonStartMeasurement.setOnClickListener {
            if (measurementViewModel.measurementState.value == MeasurementState.READY) {
                findNavController().navigate(R.id.action_preMeasurementFragment_to_measurementFragment)
            }
        }

        observeWeight()
        observeMeasurementState()
    }

    private fun setupSteps() {
        binding.step1.textStepNumber.text = "1"
        binding.step1.textStepDescription.text = getString(R.string.step1_description)
        binding.step2.textStepNumber.text = "2"
        binding.step2.textStepDescription.text = getString(R.string.step2_description)
        binding.step3.textStepNumber.text = "3"
        binding.step3.textStepDescription.text = getString(R.string.step3_description)
        binding.step4.textStepNumber.text = "4"
        binding.step4.textStepDescription.text = getString(R.string.step4_description)
    }

    private fun startTare() {
        tareReadings.clear()
        binding.textTareProgress.text = getString(R.string.tare_progress_format, 0, TARE_SAMPLE_COUNT)
        measurementViewModel.startTare()
    }

    private fun observeWeight() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleManager.latestWeight.collect { weight ->
                    if (weight == null) return@collect

                    binding.textCurrentWeight.text = getString(R.string.weight_grams_format, weight)

                    if (measurementViewModel.measurementState.value == MeasurementState.TARING) {
                        onTareReading(weight)
                    }
                }
            }
        }
    }

    private fun onTareReading(weight: Float) {
        tareReadings.add(weight)
        binding.textTareProgress.text =
            getString(R.string.tare_progress_format, tareReadings.size, TARE_SAMPLE_COUNT)

        if (tareReadings.size >= TARE_SAMPLE_COUNT) {
            val variation = (tareReadings.max() - tareReadings.min())
            if (variation <= TARE_STABILITY_THRESHOLD_GRAMS) {
                measurementViewModel.tareCompleted()
            } else {
                measurementViewModel.tareFailed()
            }
            tareReadings.clear()
        }
    }

    private fun observeMeasurementState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                measurementViewModel.measurementState.collect { state -> updateUiForState(state) }
            }
        }
    }

    private fun updateUiForState(state: MeasurementState) {
        binding.groupTaring.visibility = if (state == MeasurementState.TARING) View.VISIBLE else View.GONE
        binding.textTareReady.visibility = if (state == MeasurementState.READY) View.VISIBLE else View.GONE
        binding.cardTareError.visibility = if (state == MeasurementState.ERROR) View.VISIBLE else View.GONE

        binding.buttonTare.isEnabled = state != MeasurementState.TARING
        binding.buttonTare.alpha = if (state == MeasurementState.TARING) 0.5f else 1f

        val ready = state == MeasurementState.READY
        binding.buttonStartMeasurement.isEnabled = ready
        binding.buttonStartMeasurement.alpha = if (ready) 1f else 0.5f
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TARE_SAMPLE_COUNT = 10
        private const val TARE_STABILITY_THRESHOLD_GRAMS = 3f
    }
}
