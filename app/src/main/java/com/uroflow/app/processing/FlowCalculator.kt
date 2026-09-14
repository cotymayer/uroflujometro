package com.uroflow.app.processing

import com.uroflow.app.data.model.FlowSample

object FlowCalculator {

    fun calculate(samples: List<FlowSample>): List<FlowSample> {
        if (samples.isEmpty()) return emptyList()

        val result = mutableListOf(samples.first().copy(flujoMlS = 0f))

        for (i in 1 until samples.size) {
            val previous = samples[i - 1]
            val current = samples[i]
            val deltaT = (current.timestamp - previous.timestamp) / 1000f
            val deltaPeso = current.pesoGramos - previous.pesoGramos
            val flujo = if (deltaT > 0f) deltaPeso / deltaT else 0f
            result.add(current.copy(flujoMlS = if (flujo < 0f) 0f else flujo))
        }

        return result
    }
}
