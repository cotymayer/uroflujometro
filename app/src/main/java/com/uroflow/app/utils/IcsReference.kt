package com.uroflow.app.utils

import com.uroflow.app.data.model.Sexo

/**
 * Valores de referencia de la ICS (International Continence Society) para Qmax.
 * Son los mismos umbrales usados por [com.uroflow.app.processing.ClinicalParametersCalculator]
 * para clasificar un estudio como NORMAL o BAJO.
 */
object IcsReference {

    fun getQmaxReference(sexo: Sexo): Float = when (sexo) {
        Sexo.FEMENINO -> 15f
        Sexo.MASCULINO -> 12f
    }

    fun isNormal(qmax: Float, sexo: Sexo): Boolean = qmax >= getQmaxReference(sexo)
}
