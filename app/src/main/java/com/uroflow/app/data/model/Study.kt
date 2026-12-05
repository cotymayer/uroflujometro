package com.uroflow.app.data.model

import com.uroflow.app.utils.IcsReference

data class Study(
    val id: Long,
    val userId: Long,
    val fechaHora: Long,
    val qmax: Float,
    val qavg: Float,
    val tvoid: Float,
    val tqmax: Float,
    val volumenTotal: Float,
    val qr: Float,
    val notas: String?,
    /** Tiempo de flujo (ICS): solo la parte del tiempo de micción con flujo > umbral. */
    val tFlujo: Float = 0f
) {
    /** Aviso de calidad, no una clasificación clínica: volumen menor que el mínimo interpretable. */
    val volumenInsuficiente: Boolean get() = volumenTotal < IcsReference.MIN_VOLUME_ML
}

