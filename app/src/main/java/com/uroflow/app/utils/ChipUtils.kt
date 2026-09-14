package com.uroflow.app.utils

import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.chip.Chip
import com.uroflow.app.R
import com.uroflow.app.data.model.Clasificacion

/**
 * Estiliza los Chip de Material como "pills" de estado (Normal/Bajo, Completo/Revisar),
 * reutilizado en Home, Resultados, Historial y Detalle de estudio.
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

    fun styleClasificacionChip(chip: Chip, clasificacion: Clasificacion) {
        when (clasificacion) {
            Clasificacion.NORMAL ->
                styleChip(chip, chip.context.getString(R.string.label_normal), R.color.color_accent)
            Clasificacion.BAJO ->
                styleChip(chip, chip.context.getString(R.string.label_bajo), R.color.color_warning)
        }
    }
}
