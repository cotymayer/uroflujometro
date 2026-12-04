package com.uroflow.app.data.model

/**
 * Masa cruda (tareada, sin ningún filtro ni promedio) de UNA lectura del HX711 durante un
 * estudio, con su tiempo real. Se persiste aparte de [FlowSample] para poder reprocesar el
 * estudio en el futuro si cambia el procesamiento (otro corte de filtro, etc.) sin tener que
 * repetir la medición. Solo existe para estudios tomados con un firmware que manda "M,..."
 * (ver [com.uroflow.app.ble.BleMessage.MassSample]); un estudio viejo no tiene filas acá.
 */
data class RawMassSample(
    val id: Long,
    val studyId: Long,
    val timestamp: Long,
    val masaG: Float
)
