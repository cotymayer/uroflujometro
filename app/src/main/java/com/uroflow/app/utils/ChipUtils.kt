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
    // Sin comparación con valores de referencia (no se usa nomograma): NORMAL y BAJO se
    // muestran igual. Solo se distingue el estudio no evaluable por volumen < 150 ml (RF-09).
    fun colorResFor(clasificacion: Clasificacion): Int = when (clasificacion) {
        Clasificacion.NORMAL, Clasificacion.BAJO -> R.color.color_accent
        Clasificacion.NO_EVALUABLE -> R.color.color_text_muted
    }

    /** Solo se muestra el chip cuando el estudio no es evaluable (volumen < 150 ml). */
    fun styleClasificacionChip(chip: Chip, clasificacion: Clasificacion) {
        if (clasificacion != Clasificacion.NO_EVALUABLE) {
            chip.visibility = android.view.View.GONE
            return
        }
        chip.visibility = android.view.View.VISIBLE
        styleChip(chip, chip.context.getString(R.string.label_no_evaluable), colorResFor(clasificacion))
    }
}
