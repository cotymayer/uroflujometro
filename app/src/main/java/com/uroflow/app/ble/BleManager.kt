package com.uroflow.app.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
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

/** Muestra de peso neto y flujo (ya tarados/calculados por el firmware) durante una medición. */
data class WeightSample(
    val elapsedMs: Long,
    val gramos: Float,
    val flujoMlS: Float
)

/** Masa neta tareada de UNA lectura del HX711, sin promediar ni derivar (mensaje "M,..."). */
data class RawMassReading(
    val elapsedMs: Long,
    val masaG: Float
)

/**
 * Maneja la conexión BLE con el uroflujómetro (protocolo UART estilo Nordic, texto plano).
 * Es un singleton de proceso: la conexión se establece en BleConnectionFragment pero se
 * sigue usando desde Home, PreMedición y Medición, así que todas las pantallas tienen que
 * ver la misma instancia y el mismo estado.
 */
class BleManager private constructor(context: Context) : BleDataSource {

    private val appContext = context.applicationContext

    private val _bleState = MutableStateFlow(BleState.DISCONNECTED)
    val bleState: StateFlow<BleState> = _bleState.asStateFlow()

    /**
     * Muestras "D,<ms>,<g>,<q>" a 10 Hz. Es un SharedFlow con buffer, NO un StateFlow: un
     * StateFlow solo guarda el último valor, así que si llegan varias notificaciones BLE en
     * ráfaga (falta de aire del scheduler, GC, lo que sea) antes de que el colector procese
     * la anterior, las intermedias se pisan y se pierden muestras reales del vaciado. Con
     * replay=0 y buffer de 512, tryEmit() nunca bloquea y ningún colector activo se queda
     * sin ver una muestra por backpressure momentáneo.
     */
    private val _samples = MutableSharedFlow<WeightSample>(extraBufferCapacity = 512)
    override val samples: SharedFlow<WeightSample> = _samples.asSharedFlow()

    /** Muestras "M,<ms>,<masa_g>" (solo firmware de desarrollo; el definitivo no las envía). Mismo motivo de buffer que [_samples]. */
    private val _rawMassReadings = MutableSharedFlow<RawMassReading>(extraBufferCapacity = 512)
    override val rawMassReadings: SharedFlow<RawMassReading> = _rawMassReadings.asSharedFlow()

    private val _batteryVoltage = MutableStateFlow<Float?>(null)
    val batteryVoltage: StateFlow<Float?> = _batteryVoltage.asStateFlow()

    private val _batteryLow = MutableStateFlow(false)
    val batteryLow: StateFlow<Boolean> = _batteryLow.asStateFlow()

    /** Eventos puntuales del protocolo (resultado de tara, inicio/fin de medición, errores). */
    private val _messages = MutableSharedFlow<BleMessage>(extraBufferCapacity = 16)
    override val messages: SharedFlow<BleMessage> = _messages.asSharedFlow()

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
    private var rxCharacteristic: BluetoothGattCharacteristic? = null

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
                    // Pedimos el MTU que el firmware negocia (BLEDevice::setMTU(185) en el
                    // sketch) ANTES de descubrir servicios. Con el MTU por defecto (23 bytes,
                    // ~20 de payload útil) el mensaje "RESUMEN,..." (~35 caracteres) llega
                    // cortado, no parsea, nunca se manda DETENER y la app termina calculando
                    // los parámetros por su cuenta en vez de usar los del firmware.
                    if (!gatt.requestMtu(DESIRED_MTU)) {
                        gatt.discoverServices()
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    _bleState.value = BleState.DISCONNECTED
                    _connectedDevice.value = null
                    _batteryVoltage.value = null
                    _batteryLow.value = false
                    rxCharacteristic = null
                    bluetoothGatt = null
                }
                else -> Unit
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            // Sea cual sea el MTU que se haya podido negociar, seguimos con el descubrimiento
            // de servicios (si el pedido falla, igual queda el MTU mínimo de 23 y los mensajes
            // cortos como "D,..." o "TARA_OK" siguen funcionando; solo "RESUMEN" se resiente).
            gatt.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _errorMessage.value = "No se pudieron descubrir los servicios del dispositivo"
                _bleState.value = BleState.ERROR
                return
            }
            val service = gatt.getService(SERVICE_UUID)
            val txCharacteristic = service?.getCharacteristic(TX_CHARACTERISTIC_UUID)
            val rxChar = service?.getCharacteristic(RX_CHARACTERISTIC_UUID)
            if (txCharacteristic == null || rxChar == null) {
                _errorMessage.value = "El dispositivo no expone el servicio esperado"
                _bleState.value = BleState.ERROR
                return
            }
            rxCharacteristic = rxChar

            gatt.setCharacteristicNotification(txCharacteristic, true)
            val descriptor = txCharacteristic.getDescriptor(CCCD_UUID) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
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
        if (characteristic.uuid != TX_CHARACTERISTIC_UUID) return
        when (val message = BleDataParser.parse(value)) {
            is BleMessage.Sample ->
                _samples.tryEmit(WeightSample(message.elapsedMs, message.gramos, message.flujoMlS))
            is BleMessage.MassSample ->
                _rawMassReadings.tryEmit(RawMassReading(message.elapsedMs, message.masaG))
            is BleMessage.Battery -> _batteryVoltage.value = message.volts
            BleMessage.BatteryLow -> _batteryLow.value = true
            BleMessage.BatteryOk -> _batteryLow.value = false
            BleMessage.Unknown -> Unit
            else -> _messages.tryEmit(message)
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
        rxCharacteristic = null
        _connectedDevice.value = null
        _bleState.value = BleState.DISCONNECTED
    }

    @SuppressLint("MissingPermission")
    private fun sendCommand(command: String): Boolean {
        if (!hasConnectPermission()) return false
        val gatt = bluetoothGatt ?: return false
        val characteristic = rxCharacteristic ?: return false
        val bytes = command.toByteArray(Charsets.UTF_8)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            characteristic.value = bytes
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }

    /** Pide al firmware que promedie N muestras y las fije como cero. Responde TARA_OK/TARA_INESTABLE. */
    fun sendTare(): Boolean = sendCommand("TARA")

    /** Arranca el streaming de datos a 10 Hz ("D,<ms>,<g>,<q>"). Requiere tara previa (TARA_OK). */
    override fun sendStartMeasurement(): Boolean = sendCommand("INICIAR")

    /** Corta el streaming de datos. Seguro de llamar aunque ya esté detenido o desconectado. */
    override fun sendStopMeasurement(): Boolean = sendCommand("DETENER")

    /**
     * Calibración: recipiente ya tarado + peso patrón de <gramos> encima. Ojo con Locale acá:
     * `"%.1f".format(...)` usa el locale por defecto del teléfono, y en uno configurado en
     * español eso da "3,5" (coma) en vez de "3.5" (punto). El firmware (Arduino/C++) parsea
     * con punto decimal sí o sí, así que forzamos Locale.US al armar el comando de salida.
     */
    fun sendCalibration(gramos: Float): Boolean =
        sendCommand("CAL:${String.format(Locale.US, "%.1f", gramos)}")

    companion object {
        private const val DEVICE_NAME_PREFIX = "Uroflujometro"

        // El firmware pide exactamente este MTU (BLEDevice::setMTU(185) en el sketch); lo
        // pedimos igual para que la negociación converja ahí sin depender de qué techo
        // decida imponer el stack Android en cada fabricante.
        private const val DESIRED_MTU = 185

        // UART estilo Nordic (ver UUID_SERVICIO/UUID_RX/UUID_TX en el firmware del ESP32)
        val SERVICE_UUID: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        val RX_CHARACTERISTIC_UUID: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        val TX_CHARACTERISTIC_UUID: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        @Volatile
        private var INSTANCE: BleManager? = null

        fun getInstance(context: Context): BleManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: BleManager(context).also { INSTANCE = it }
            }
        }
    }
}
