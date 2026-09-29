package com.uroflow.app.ble

import kotlinx.coroutines.flow.SharedFlow

/**
 * Lo que el [MeasurementViewModel][com.uroflow.app.viewmodel.MeasurementViewModel] necesita
 * del dispositivo BLE, aislado en una interfaz chica a propósito: así el ViewModel se puede
 * testear en una JVM test unitaria con un fake, sin arrancar Bluetooth ni Android real.
 * [BleManager] es la implementación real.
 */
interface BleDataSource {

    /** Muestras "D,<ms>,<g>,<q>" a 10 Hz. Sin replay: un nuevo colector no ve las viejas. */
    val samples: SharedFlow<WeightSample>

    /** Eventos puntuales del protocolo (RESUMEN, INICIO, FIN, errores, batería, tara...). */
    val messages: SharedFlow<BleMessage>

    /** Arranca el streaming de datos ("INICIAR"). Requiere tara previa (TARA_OK). */
    fun sendStartMeasurement(): Boolean

    /** Corta el streaming de datos ("DETENER"). Seguro de llamar aunque ya esté detenido. */
    fun sendStopMeasurement(): Boolean
}
