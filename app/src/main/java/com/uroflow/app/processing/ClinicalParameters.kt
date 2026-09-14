package com.uroflow.app.processing

import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo

data class ClinicalParameters(
    val qmax: Float,
    val qavg: Float,
    val tvoid: Float,
    val tqmax: Float,
    val volumenTotal: Float,
    val qr: Float,
    val clasificacion: Clasificacion
)

object ClinicalParametersCalculator {

    fun calculate(samples: List<FlowSample>, sexo: Sexo): ClinicalParameters {
        val first = samples.first()
        val last = samples.last()

        val maxSample = samples.maxByOrNull { it.flujoMlS } ?: first
        val qmax = maxSample.flujoMlS

        val positiveFlows = samples.filter { it.flujoMlS > 0f }
        val qavg = if (positiveFlows.isNotEmpty()) {
            positiveFlows.map { it.flujoMlS }.average().toFloat()
        } else {
            0f
        }

        val tvoid = (last.timestamp - first.timestamp) / 1000f
        val tqmax = (maxSample.timestamp - first.timestamp) / 1000f
        val volumenTotal = last.pesoGramos
        val qr = if (qmax != 0f) qavg / qmax else 0f

        val umbral = if (sexo == Sexo.FEMENINO) 15f else 12f
        val clasificacion = if (qmax >= umbral) Clasificacion.NORMAL else Clasificacion.BAJO

        return ClinicalParameters(
            qmax = qmax,
            qavg = qavg,
            tvoid = tvoid,
            tqmax = tqmax,
            volumenTotal = volumenTotal,
            qr = qr,
            clasificacion = clasificacion
        )
    }
}
