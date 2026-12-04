package com.uroflow.app.utils

import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.Sexo

/**
 * Valores de referencia de la ICS (International Continence Society) y la regla de
 * clasificación, usada por [com.uroflow.app.processing.ClinicalParametersCalculator] (sus dos
 * caminos, RESUMEN y de respaldo, llaman a [clasificar] en vez de repetir el umbral cada uno
 * por su lado).
 *
 * IMPORTANTE — esto es una simplificación, no un nomograma real: la ICS compara Qmax contra
 * una curva de referencia que depende de sexo, EDAD y volumen evacuado (p. ej. los nomogramas
 * de Siroky o Haylen), no contra un número único por sexo. Acá se usa un umbral fijo
 * (12 ml/s en hombres, 15 ml/s en mujeres) hasta que se cargue una tabla/curva de un
 * nomograma publicado con los datos reales.
 */
object IcsReference {

    /** Por debajo de este volumen evacuado, la ICS considera que el estudio no es interpretable. */
    const val MIN_VOLUME_ML = 150f

    fun getQmaxReference(sexo: Sexo): Float = when (sexo) {
        Sexo.FEMENINO -> 15f
        Sexo.MASCULINO -> 12f
    }

    /**
     * Clasifica un estudio. Devuelve [Clasificacion.NO_EVALUABLE] si el volumen evacuado no
     * llega al mínimo interpretable; si no, compara Qmax contra el umbral fijo de
     * [getQmaxReference] (ver el aviso de la clase sobre por qué esto no es un nomograma).
     */
    fun clasificar(qmax: Float, volumenMl: Float, sexo: Sexo): Clasificacion {
        if (volumenMl < MIN_VOLUME_ML) return Clasificacion.NO_EVALUABLE
        return if (qmax >= getQmaxReference(sexo)) Clasificacion.NORMAL else Clasificacion.BAJO
    }
}
