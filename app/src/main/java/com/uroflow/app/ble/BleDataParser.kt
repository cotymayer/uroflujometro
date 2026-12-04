package com.uroflow.app.ble

import android.util.Log

/**
 * Mensajes del protocolo UART de texto plano que expone el firmware del ESP32 (ver enviar()
 * en el sketch): TARA_EN_CURSO | TARA_OK | TARA_INESTABLE,<rango> | MEDICION_INICIADA |
 * MEDICION_DETENIDA | D,<ms>,<g>,<q_ml_s> | M,<ms>,<masa_g> | INICIO,<ms> | FIN,<ms> |
 * RESUMEN,<vol_ml>,<qmax>,<qavg>,<t_flujo_s>,<t_miccion_s>,<t_a_qmax_s> |
 * BAT,<vbat> | BAT_BAJA | BAT_OK | HX_ERR,<a>,<b>,<c> | CAL_OK,<cuentas_por_gramo> |
 * ERR:<motivo>
 *
 * El flujo (q) y el fin de la micción ya los calcula el firmware (pendiente por mínimos
 * cuadrados sobre el peso filtrado + detección por umbral de Q): la app solo muestra esos
 * valores, no los vuelve a derivar a partir del peso crudo.
 *
 * "M,<ms>,<masa_g>" es la masa neta tareada y calibrada de CADA lectura del HX711, sin
 * promediar ni derivar (a diferencia de "D"): lo manda el firmware nuevo (ver
 * `uroflujometro_esp32_validacionDoc.ino`) solo para que la app la guarde con el estudio por
 * trazabilidad (sección 8.1.1); no se usa para calcular ningún parámetro ni la curva en vivo
 * (se probó recalcular con un filtro Butterworth sobre esta serie y las curvas salían peor
 * que con el camino de "D" de siempre, ver [com.uroflow.app.viewmodel.MeasurementViewModel]).
 * Un firmware viejo que no manda "M" no rompe nada: ese estudio simplemente no guarda masas
 * crudas.
 */
sealed class BleMessage {
    object TareStarted : BleMessage()
    object TareOk : BleMessage()
    data class TareUnstable(val rangoGramos: Float?) : BleMessage()
    object MeasurementStarted : BleMessage()
    object MeasurementStopped : BleMessage()
    data class Sample(val elapsedMs: Long, val gramos: Float, val flujoMlS: Float) : BleMessage()
    data class MassSample(val elapsedMs: Long, val masaG: Float) : BleMessage()
    data class VoidingStarted(val elapsedMs: Long) : BleMessage()
    data class VoidingEnded(val elapsedMs: Long) : BleMessage()
    data class Summary(
        val volumenMl: Float,
        val qmax: Float,
        val qavg: Float,
        val tFlujoS: Float,
        val tMiccionS: Float,
        val tAQmaxS: Float
    ) : BleMessage()
    data class Battery(val volts: Float) : BleMessage()
    object BatteryLow : BleMessage()
    object BatteryOk : BleMessage()
    data class CalibrationOk(val cuentasPorGramo: Float) : BleMessage()
    data class DeviceError(val reason: String) : BleMessage()
    object Unknown : BleMessage()
}

/**
 * Parser tolerante a propósito: una notificación BLE mal formada o un mensaje nuevo que la
 * app todavía no conoce NUNCA puede tirar una excepción ni cortar la medición en curso —
 * en el peor caso se ignora (y se loguea) como [BleMessage.Unknown].
 *
 * Nota sobre locale: `toFloatOrNull()`/`toLongOrNull()` de Kotlin llaman a
 * `Float.parseFloat`/`Long.parseLong` de Java, que son SIEMPRE locale-independientes (piden
 * '.' como separador decimal pase lo que pase con el idioma del teléfono). El firmware manda
 * los números con punto, así que este parseo ya es seguro sin tocar nada; el riesgo real de
 * locale estaba del otro lado, al ARMAR comandos de salida como "CAL:<gramos>" con
 * `String.format` (ver [BleManager.sendCalibration], que ahora fuerza `Locale.US`).
 */
object BleDataParser {

    private const val TAG = "BleDataParser"

    fun parse(data: ByteArray): BleMessage = parseLine(String(data, Charsets.UTF_8).trim())

    fun parseLine(line: String): BleMessage = try {
        parseLineOrThrow(line)
    } catch (e: Exception) {
        Log.w(TAG, "Excepción parseando mensaje BLE: \"$line\"", e)
        BleMessage.Unknown
    }

    private fun parseLineOrThrow(line: String): BleMessage {
        val message = when {
            line == "TARA_EN_CURSO" -> BleMessage.TareStarted
            line == "TARA_OK" -> BleMessage.TareOk
            line.startsWith("TARA_INESTABLE") ->
                BleMessage.TareUnstable(line.substringAfter(",", "").toFloatOrNull())

            line == "MEDICION_INICIADA" -> BleMessage.MeasurementStarted
            line == "MEDICION_DETENIDA" -> BleMessage.MeasurementStopped

            line.startsWith("D,") -> {
                val parts = line.split(",")
                val ms = parts.getOrNull(1)?.toLongOrNull()
                val gramos = parts.getOrNull(2)?.toFloatOrNull()
                val flujo = parts.getOrNull(3)?.toFloatOrNull()
                if (ms != null && gramos != null && flujo != null) {
                    BleMessage.Sample(ms, gramos, flujo)
                } else {
                    BleMessage.Unknown
                }
            }

            line.startsWith("M,") -> {
                val parts = line.split(",")
                val ms = parts.getOrNull(1)?.toLongOrNull()
                val masa = parts.getOrNull(2)?.toFloatOrNull()
                if (ms != null && masa != null) {
                    BleMessage.MassSample(ms, masa)
                } else {
                    BleMessage.Unknown
                }
            }

            line.startsWith("INICIO,") -> {
                val ms = line.substringAfter(",").toLongOrNull()
                if (ms != null) BleMessage.VoidingStarted(ms) else BleMessage.Unknown
            }

            line.startsWith("FIN,") -> {
                val ms = line.substringAfter(",").toLongOrNull()
                if (ms != null) BleMessage.VoidingEnded(ms) else BleMessage.Unknown
            }

            line.startsWith("RESUMEN,") -> {
                val parts = line.split(",")
                val vol = parts.getOrNull(1)?.toFloatOrNull()
                val qmax = parts.getOrNull(2)?.toFloatOrNull()
                val qavg = parts.getOrNull(3)?.toFloatOrNull()
                val tFlujo = parts.getOrNull(4)?.toFloatOrNull()
                val tMiccion = parts.getOrNull(5)?.toFloatOrNull()
                val tAQmax = parts.getOrNull(6)?.toFloatOrNull()
                if (vol != null && qmax != null && qavg != null && tFlujo != null &&
                    tMiccion != null && tAQmax != null
                ) {
                    BleMessage.Summary(vol, qmax, qavg, tFlujo, tMiccion, tAQmax)
                } else {
                    BleMessage.Unknown
                }
            }

            line.startsWith("BAT,") -> {
                val volts = line.substringAfter(",").toFloatOrNull()
                if (volts != null) BleMessage.Battery(volts) else BleMessage.Unknown
            }

            line == "BAT_BAJA" -> BleMessage.BatteryLow
            line == "BAT_OK" -> BleMessage.BatteryOk

            // "HX_ERR,<a>,<b>,<c>": el HX711 dejó de responder o mandó algo raro. No tenemos
            // un tipo dedicado; lo mostramos igual que un ERR: genérico para que se vea en
            // pantalla durante las pruebas de campo en vez de perderse en silencio.
            line.startsWith("HX_ERR") -> BleMessage.DeviceError(line)

            line.startsWith("CAL_OK,") -> {
                val cpg = line.substringAfter(",").toFloatOrNull()
                if (cpg != null) BleMessage.CalibrationOk(cpg) else BleMessage.Unknown
            }

            line.startsWith("ERR:") -> BleMessage.DeviceError(line.substringAfter(":"))

            else -> BleMessage.Unknown
        }

        if (message == BleMessage.Unknown && line.isNotEmpty()) {
            Log.w(TAG, "Mensaje BLE no reconocido o mal formado: \"$line\"")
        }
        return message
    }
}
