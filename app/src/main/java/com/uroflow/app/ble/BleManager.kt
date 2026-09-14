package com.uroflow.app.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class BleState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class BleScanResult(
    val device: BluetoothDevice,
    val rssi: Int
)

/**
 * Maneja la conexión BLE con el uroflujómetro. Es un singleton de proceso: la conexión
 * se establece en BleConnectionFragment pero se sigue usando desde Home, PreMedición y
 * Medición, así que todas las pantallas tienen que ver la misma instancia y el mismo estado.
 */
class BleManager private constructor(context: Context) {

    private val appContext = context.applicationContext

    private val _bleState = MutableStateFlow(BleState.DISCONNECTED)
    val bleState: StateFlow<BleState> = _bleState.asStateFlow()

    private val _latestWeight = MutableStateFlow<Float?>(null)
    val latestWeight: StateFlow<Float?> = _latestWeight.asStateFlow()

    private val _batteryLevel = MutableStateFlow(-1)
    val batteryLevel: StateFlow<Int> = _batteryLevel.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<BleScanResult>>(emptyList())
    val scannedDevices: StateFlow<List<BleScanResult>> = _scannedDevices.asStateFlow()

    private val _connectedDevice = MutableStateFlow<BluetoothDevice?>(null)
    val connectedDevice: StateFlow<BluetoothDevice?> = _connectedDevice.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private var bluetoothGatt: BluetoothGatt? = null

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    private fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val deviceName = result.device.name ?: return
            if (deviceName.startsWith(DEVICE_NAME_PREFIX)) {
                val current = _scannedDevices.value
                val existingIndex = current.indexOfFirst { it.device.address == result.device.address }
                _scannedDevices.value = if (existingIndex >= 0) {
                    current.toMutableList().apply {
                        this[existingIndex] = BleScanResult(result.device, result.rssi)
                    }
                } else {
                    current + BleScanResult(result.device, result.rssi)
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _errorMessage.value = "No se pudo iniciar el escaneo (código $errorCode)"
            _bleState.value = BleState.ERROR
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    _bleState.value = BleState.CONNECTED
                    _connectedDevice.value = gatt.device
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    _bleState.value = BleState.DISCONNECTED
                    _connectedDevice.value = null
                    _batteryLevel.value = -1
                    bluetoothGatt = null
                }
                else -> Unit
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _errorMessage.value = "No se pudieron descubrir los servicios del dispositivo"
                _bleState.value = BleState.ERROR
                return
            }
            val characteristic = gatt.getService(SERVICE_UUID)?.getCharacteristic(CHARACTERISTIC_UUID)
            if (characteristic == null) {
                _errorMessage.value = "El dispositivo no expone el servicio esperado"
                _bleState.value = BleState.ERROR
                return
            }
            gatt.setCharacteristicNotification(characteristic, true)
        }

        // Pre-Android 13: el framework invoca esta sobrecarga y el valor viaja en characteristic.value
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                handleCharacteristicChanged(characteristic, characteristic.value)
            }
        }

        // Android 13+: sobrecarga preferida, el valor viene como parámetro
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleCharacteristicChanged(characteristic, value)
        }
    }

    private fun handleCharacteristicChanged(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        if (characteristic.uuid == CHARACTERISTIC_UUID) {
            _latestWeight.value = BleDataParser.parseWeight(value)
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        _errorMessage.value = null
        if (!hasScanPermission()) {
            _errorMessage.value = "Falta el permiso de Bluetooth para buscar dispositivos"
            _bleState.value = BleState.ERROR
            return
        }
        if (bluetoothAdapter?.isEnabled != true) {
            _errorMessage.value = "El Bluetooth está apagado"
            _bleState.value = BleState.ERROR
            return
        }
        val scanner = bluetoothAdapter.bluetoothLeScanner
        if (scanner == null) {
            _errorMessage.value = "No se pudo acceder al escáner Bluetooth"
            _bleState.value = BleState.ERROR
            return
        }
        _scannedDevices.value = emptyList()
        _bleState.value = BleState.SCANNING
        scanner.startScan(scanCallback)
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!hasScanPermission()) return
        bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        if (_bleState.value == BleState.SCANNING) {
            _bleState.value = BleState.DISCONNECTED
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        _errorMessage.value = null
        if (!hasConnectPermission()) {
            _errorMessage.value = "Falta el permiso de Bluetooth para conectar"
            _bleState.value = BleState.ERROR
            return
        }
        stopScan()
        _bleState.value = BleState.CONNECTING
        bluetoothGatt = device.connectGatt(appContext, false, gattCallback)
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        if (!hasConnectPermission()) return
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        _connectedDevice.value = null
        _bleState.value = BleState.DISCONNECTED
    }

    companion object {
        private const val DEVICE_NAME_PREFIX = "UroKin"

        // TODO: reemplazar por los UUIDs reales cuando esté definido el firmware del ESP32
        val SERVICE_UUID: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
        val CHARACTERISTIC_UUID: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")

        @Volatile
        private var INSTANCE: BleManager? = null

        fun getInstance(context: Context): BleManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: BleManager(context).also { INSTANCE = it }
            }
        }
    }
}
