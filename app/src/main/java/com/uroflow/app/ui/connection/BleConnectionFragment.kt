package com.uroflow.app.ui.connection

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.uroflow.app.R
import com.uroflow.app.ble.BleManager
import com.uroflow.app.ble.BleScanResult
import com.uroflow.app.ble.BleState
import com.uroflow.app.databinding.FragmentBleConnectionBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BleConnectionFragment : Fragment() {

    private var _binding: FragmentBleConnectionBinding? = null
    private val binding get() = _binding!!

    private lateinit var bleManager: BleManager
    private lateinit var adapter: BleDeviceAdapter

    private var connectingAddress: String? = null
    private var navigatedHomeAfterConnect = false

    private val requiredPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            onPermissionsReady()
        } else {
            binding.textStatus.text = getString(R.string.ble_permission_denied)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBleConnectionBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        bleManager = BleManager.getInstance(requireContext())

        adapter = BleDeviceAdapter { result -> onDeviceSelected(result) }
        binding.recyclerDevices.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerDevices.adapter = adapter

        binding.buttonBack.setOnClickListener { findNavController().popBackStack() }
        binding.buttonScan.setOnClickListener { toggleScan() }
        binding.buttonRetry.setOnClickListener { checkPermissionsAndPrepare() }
        binding.buttonOpenBluetoothSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }

        observeState()
        checkPermissionsAndPrepare()
    }

    private fun checkPermissionsAndPrepare() {
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(requireContext(), it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            onPermissionsReady()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun onPermissionsReady() {
        val bluetoothOn = bleManager.isBluetoothEnabled()
        binding.groupBluetoothOff.visibility = if (bluetoothOn) View.GONE else View.VISIBLE
        binding.buttonScan.isEnabled = bluetoothOn
        binding.buttonScan.alpha = if (bluetoothOn) 1f else 0.5f
        if (bluetoothOn && bleManager.bleState.value == BleState.DISCONNECTED) {
            binding.textStatus.text = getString(R.string.ble_tap_to_scan)
        }
    }

    private fun toggleScan() {
        if (bleManager.bleState.value == BleState.SCANNING) {
            bleManager.stopScan()
        } else {
            bleManager.startScan()
        }
    }

    private fun onDeviceSelected(result: BleScanResult) {
        connectingAddress = result.device.address
        adapter.connectingAddress = connectingAddress
        bleManager.connect(result.device)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    bleManager.bleState.collect { state -> updateUiForState(state) }
                }
                launch {
                    bleManager.scannedDevices.collect { devices ->
                        adapter.submitList(devices)
                        binding.textEmptyDevices.visibility = if (devices.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    bleManager.errorMessage.collect { message ->
                        if (message != null) binding.textErrorMessage.text = message
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateUiForState(state: BleState) {
        binding.progressStatus.visibility =
            if (state == BleState.SCANNING || state == BleState.CONNECTING) View.VISIBLE else View.GONE
        binding.cardError.visibility = if (state == BleState.ERROR) View.VISIBLE else View.GONE
        binding.recyclerDevices.visibility = if (state == BleState.ERROR) View.GONE else View.VISIBLE

        binding.buttonScan.text = if (state == BleState.SCANNING) {
            getString(R.string.btn_stop_scan)
        } else {
            getString(R.string.btn_scan_devices)
        }

        binding.textStatus.text = when (state) {
            BleState.SCANNING -> getString(R.string.ble_scanning)
            BleState.CONNECTING -> {
                val name = runCatching {
                    bleManager.scannedDevices.value
                        .firstOrNull { it.device.address == connectingAddress }
                        ?.device?.name
                }.getOrNull()
                if (name != null) getString(R.string.ble_connecting_named, name) else getString(R.string.ble_connecting)
            }
            BleState.CONNECTED -> getString(R.string.ble_connected)
            BleState.ERROR -> getString(R.string.ble_error)
            BleState.DISCONNECTED -> getString(R.string.ble_tap_to_scan)
        }

        if (state == BleState.CONNECTED) {
            adapter.connectingAddress = null
            navigateHomeAfterDelay()
        } else if (state != BleState.CONNECTING) {
            connectingAddress = null
            adapter.connectingAddress = null
        }
    }

    private fun navigateHomeAfterDelay() {
        if (navigatedHomeAfterConnect) return
        navigatedHomeAfterConnect = true
        viewLifecycleOwner.lifecycleScope.launch {
            delay(1500L)
            findNavController().popBackStack()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (bleManager.bleState.value == BleState.SCANNING) {
            bleManager.stopScan()
        }
        _binding = null
    }
}
