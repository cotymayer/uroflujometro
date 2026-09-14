package com.uroflow.app.data.model

data class FlowSample(
    val id: Long,
    val studyId: Long,
    val timestamp: Long,
    val pesoGramos: Float,
    val flujoMlS: Float
)
