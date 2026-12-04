package com.uroflow.app.utils

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Formateo de fecha/edad/duración compartido entre Home, Historial, Resultados y Detalle
 * de estudio, para no repetir los mismos SimpleDateFormat en cada pantalla.
 */
object Formatters {

    private val shortDateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
    private val longDateFormat = SimpleDateFormat("d 'de' MMMM 'de' yyyy", Locale("es", "AR"))
    // Con guiones, no barras: "/" rompe nombres de archivo/rutas (ver ReportGenerator.buildFileName).
    private val fileNameDateFormat = SimpleDateFormat("dd-MM-yyyy", Locale.getDefault())

    fun formatDateShort(millis: Long): String = shortDateFormat.format(Date(millis))

    fun formatDateLong(millis: Long): String = longDateFormat.format(Date(millis))

    fun formatDateForFileName(millis: Long): String = fileNameDateFormat.format(Date(millis))

    fun formatSeconds(seconds: Float): String = "${seconds.roundToInt()} s"

    fun formatMlS(value: Float): String = "%.1f ml/s".format(Locale.getDefault(), value)

    fun formatMl(value: Float): String = "${value.roundToInt()} ml"

    /**
     * Qmax final de un estudio ya terminado, redondeado al entero más cercano (p. ej. 10,25
     * ml/s -> "10 ml/s"), como recomienda la ICS para informar el flujo máximo. Separada de
     * [formatMlS] (que mantiene 1 decimal) porque esa sigue usándose para Qavg y para el flujo
     * en vivo durante la medición, que no son el valor "informado" del estudio.
     */
    fun formatMlSRounded(value: Float): String = "${value.roundToInt()} ml/s"

    /**
     * Volumen evacuado de un estudio ya terminado, redondeado al múltiplo de 10 ml más cercano
     * (p. ej. 342 ml -> "340 ml"), como recomienda la ICS para informar el volumen.
     */
    fun formatMlRounded10(value: Float): String = "${(value / 10f).roundToInt() * 10} ml"

    /**
     * Línea VOID de la ICS: Qmax / volumen evacuado / volumen residual postmicción, con los
     * dos primeros redondeados igual que [formatMlSRounded]/[formatMlRounded10]. No medimos
     * volumen residual (no hay ecografía post-miccional en este dispositivo), así que ese
     * campo va siempre con guion, tal como indica la ICS para un dato no disponible (su
     * ejemplo: "VOID: 10/ /90" cuando falta el volumen evacuado).
     */
    fun formatVoidLine(qmax: Float, volumenMl: Float): String =
        "VOID: ${qmax.roundToInt()}/${(volumenMl / 10f).roundToInt() * 10}/–"

    fun calculateAge(fechaNacimientoMillis: Long): Int {
        val birth = Calendar.getInstance().apply { timeInMillis = fechaNacimientoMillis }
        val today = Calendar.getInstance()
        var age = today.get(Calendar.YEAR) - birth.get(Calendar.YEAR)
        if (today.get(Calendar.DAY_OF_YEAR) < birth.get(Calendar.DAY_OF_YEAR)) {
            age--
        }
        return age
    }
}
