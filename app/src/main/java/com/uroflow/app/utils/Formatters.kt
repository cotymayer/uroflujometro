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

    fun formatDateShort(millis: Long): String = shortDateFormat.format(Date(millis))

    fun formatDateLong(millis: Long): String = longDateFormat.format(Date(millis))

    fun formatSeconds(seconds: Float): String = "${seconds.roundToInt()} s"

    fun formatMlS(value: Float): String = "%.1f ml/s".format(Locale.getDefault(), value)

    fun formatMl(value: Float): String = "${value.roundToInt()} ml"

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
