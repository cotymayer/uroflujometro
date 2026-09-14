package com.uroflow.app.ui.home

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
import android.annotation.SuppressLint
import androidx.core.content.ContextCompat
import com.uroflow.app.ble.BleManager
import com.uroflow.app.ble.BleState
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.Study
import com.uroflow.app.databinding.FragmentHomeBinding
import com.uroflow.app.utils.ChipUtils
import com.uroflow.app.utils.Formatters
import com.uroflow.app.viewmodel.HistoryViewModel
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var bleManager: BleManager

    private val historyViewModel: HistoryViewModel by activityViewModels {
        HistoryViewModel.provideFactory(requireActivity().application)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        bleManager = BleManager.getInstance(requireContext())

        binding.buttonBluetoothIcon.setOnClickListener { goToBleConnection() }
        binding.buttonConnect.setOnClickListener { goToBleConnection() }
        binding.buttonViewHistory.setOnClickListener {
            findNavController().navigate(R.id.action_homeFragment_to_historyFragment)
        }
        binding.buttonStartStudy.setOnClickListener {
            if (bleManager.bleState.value == BleState.CONNECTED) {
                findNavController().navigate(R.id.action_homeFragment_to_preMeasurementFragment)
            }
        }

        observeBleState()
        observeLastStudy()
    }

    private fun goToBleConnection() {
        findNavController().navigate(R.id.action_homeFragment_to_bleConnectionFragment)
    }

    private fun observeBleState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    bleManager.bleState.collect { state -> updateDeviceCard(state) }
                }
                launch {
                    bleManager.batteryLevel.collect { level -> updateBatteryLevel(level) }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateDeviceCard(state: BleState) {
        val isConnected = state == BleState.CONNECTED
        val deviceName = bleManager.connectedDevice.value?.let { device ->
            runCatching { device.name }.getOrNull()
        }

        binding.textDeviceStatus.text = when {
            isConnected && deviceName != null -> getString(R.string.device_connected_named, deviceName)
            isConnected -> getString(R.string.device_connected)
            else -> getString(R.string.device_disconnected)
        }

        binding.iconDeviceStatus.setColorFilter(
            ContextCompat.getColor(
                requireContext(),
                if (isConnected) R.color.color_accent else R.color.color_text_muted
            )
        )
        binding.buttonConnect.text = if (isConnected) {
            getString(R.string.btn_reconnect)
        } else {
            getString(R.string.btn_connect)
        }

        binding.buttonStartStudy.isEnabled = isConnected
        binding.buttonStartStudy.alpha = if (isConnected) 1f else 0.5f

        if (!isConnected) {
            binding.textBatteryLevel.visibility = View.GONE
        }
    }

    private fun updateBatteryLevel(level: Int) {
        if (bleManager.bleState.value == BleState.CONNECTED && level >= 0) {
            binding.textBatteryLevel.visibility = View.VISIBLE
            binding.textBatteryLevel.text = getString(R.string.battery_level, level)
        } else {
            binding.textBatteryLevel.visibility = View.GONE
        }
    }

    private fun observeLastStudy() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                historyViewModel.studies.collect { studies -> updateLastStudyCard(studies.firstOrNull()) }
            }
        }
    }

    private fun updateLastStudyCard(study: Study?) {
        if (study == null) {
            binding.textNoStudies.visibility = View.VISIBLE
            binding.groupLastStudy.visibility = View.GONE
            return
        }

        binding.textNoStudies.visibility = View.GONE
        binding.groupLastStudy.visibility = View.VISIBLE
        binding.textLastStudyDate.text = Formatters.formatDateShort(study.fechaHora)
        binding.textLastStudyVolume.text = getString(
            R.string.label_volume_value,
            Formatters.formatMl(study.volumenTotal)
        )

        val qmaxText = getString(R.string.label_qmax_value, "%.1f".format(study.qmax))
        val colorRes = if (study.clasificacion == Clasificacion.NORMAL) {
            R.color.color_accent
        } else {
            R.color.color_warning
        }
        ChipUtils.styleChip(binding.chipLastStudyClasificacion, qmaxText, colorRes)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
