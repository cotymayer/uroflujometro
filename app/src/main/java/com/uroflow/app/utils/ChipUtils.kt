package com.uroflow.app.utils

import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.chip.Chip
import com.uroflow.app.R
import com.uroflow.app.data.model.Clasificacion

/**
 * Estiliza los Chip de Material como "pills" de estado (Normal/Bajo/No evaluable,
 * Completo/Revisar), reutilizado en Home, Resultados, Historial y Detalle de estudio.
 */
object ChipUtils {

    fun styleChip(chip: Chip, text: String, colorRes: Int) {
        val color = ContextCompat.getColor(chip.context, colorRes)
        chip.text = text
        chip.setTextColor(color)
        chip.chipBackgroundColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 38))
        chip.chipStrokeWidth = 0f
        chip.isClickable = false
        chip.isCheckable = false
        chip.isFocusable = false
    }

    /** Mismo color en todos lados (chips acá, barras del gráfico de evolución, PDF). */
    fun colorResFor(clasificacion: Clasificacion): Int = when (clasificacion) {
        Clasificacion.NORMAL -> R.color.color_accent
        Clasificacion.BAJO -> R.color.color_warning
        Clasificacion.NO_EVALUABLE -> R.color.color_text_muted
    }

    fun styleClasificacionChip(chip: Chip, clasificacion: Clasificacion) {
        val textRes = when (clasificacion) {
            Clasificacion.NORMAL -> R.string.label_normal
            Clasificacion.BAJO -> R.string.label_bajo
            Clasificacion.NO_EVALUABLE -> R.string.label_no_evaluable
        }
        styleChip(chip, chip.context.getString(textRes), colorResFor(clasificacion))
    }
}
