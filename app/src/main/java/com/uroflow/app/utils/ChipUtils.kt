package com.uroflow.app.utils

import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.chip.Chip
import com.uroflow.app.R

/**
 * Estiliza los Chip de Material como "pills" de estado (No evaluable,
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

    /**
     * Mismo color para todos los estudios (chips y barras del gráfico de evolución). Sin
     * valores de referencia: solo se distingue en gris el estudio con volumen < 150 ml (RF-09).
     */
    fun colorResFor(volumenInsuficiente: Boolean): Int =
        if (volumenInsuficiente) R.color.color_text_muted else R.color.color_accent

    /** Solo se muestra el chip cuando el volumen evacuado es menor que 150 ml. */
    fun styleVolumenInsuficienteChip(chip: Chip, volumenInsuficiente: Boolean) {
        if (!volumenInsuficiente) {
            chip.visibility = android.view.View.GONE
            return
        }
        chip.visibility = android.view.View.VISIBLE
        styleChip(chip, chip.context.getString(R.string.label_no_evaluable), colorResFor(true))
    }
}
