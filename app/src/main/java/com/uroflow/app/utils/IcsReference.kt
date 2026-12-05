package com.uroflow.app.utils

/**
 * Criterio de calidad de la ICS (International Continence Society). La app no compara los
 * parámetros con valores de referencia ni los clasifica: la interpretación queda a criterio
 * del profesional. Solo se avisa cuando el volumen evacuado no alcanza el mínimo para que el
 * estudio sea interpretable.
 */
object IcsReference {

    /** Por debajo de este volumen evacuado, la ICS considera que el estudio no es interpretable. */
    const val MIN_VOLUME_ML = 150f
}
