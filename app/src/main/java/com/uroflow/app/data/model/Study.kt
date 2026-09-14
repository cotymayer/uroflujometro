package com.uroflow.app.data.model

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
    val clasificacion: Clasificacion,
    val notas: String?
)

enum class Clasificacion {
    NORMAL,
    BAJO
}
