package com.uroflow.app.ui.measurement

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.uroflow.app.R
import com.uroflow.app.ble.BleManager
import com.uroflow.app.ble.BleMessage
import com.uroflow.app.ble.BleState
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.databinding.FragmentPreMeasurementBinding
import com.uroflow.app.repository.StudyRepository
import com.uroflow.app.viewmodel.MeasurementState
import com.uroflow.app.viewmodel.MeasurementViewModel
import kotlinx.coroutines.launch

/**
 * La tara la calcula el propio firmware del ESP32 (promedia N muestras y valida estabilidad):
 * esta pantalla solo dispara el comando "TARA" por BLE y refleja el resultado que llega
 * como TARA_OK / TARA_INESTABLE. No hay peso en vivo para mostrar antes de iniciar la
 * medición porque el firmware no transmite datos fuera de una tara o una medición.
 */
class PreMeasurementFragment : Fragment() {

    private var _binding: FragmentPreMeasurementBinding? = null
    private val binding get() = _binding!!

    private lateinit var bleManager: BleManager

    private val measurementViewModel: MeasurementViewModel by activityViewModels {
        val db = AppDatabase.getInstance(requireActivity().application)
        MeasurementViewModel.provideFactory(
            StudyRepository(db.studyDao(), db.flowSampleDao(), db, db.rawMassSampleDao()),
            BleManager.getInstance(requireContext())
        )
    }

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

        observeBleMessages()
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
        if (bleManager.bleState.value != BleState.CONNECTED) {
            Toast.makeText(requireContext(), R.string.tare_error_not_connected, Toast.LENGTH_SHORT).show()
            return
        }
        measurementViewModel.startTare()
        bleManager.sendTare()
    }

    private fun observeBleMessages() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleManager.messages.collect { message -> handleBleMessage(message) }
            }
        }
    }

    private fun handleBleMessage(message: BleMessage) {
        when (message) {
            BleMessage.TareOk -> measurementViewModel.tareCompleted()
            is BleMessage.TareUnstable -> {
                binding.textTareErrorMessage.text = if (message.rangoGramos != null) {
                    getString(R.string.tare_unstable_message_format, message.rangoGramos)
                } else {
                    getString(R.string.tare_unstable_message)
                }
                measurementViewModel.tareFailed()
            }
            is BleMessage.DeviceError -> {
                if (measurementViewModel.measurementState.value == MeasurementState.TARING) {
                    binding.textTareErrorMessage.text = getString(R.string.device_error_format, message.reason)
                    measurementViewModel.tareFailed()
                }
            }
            else -> Unit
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
}
