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
    val notas: String?,
    /** Tiempo de flujo (ICS): solo la parte del tiempo de micción con flujo > umbral. */
    val tFlujo: Float = 0f
)

/**
 * NORMAL/BAJO se deciden hoy con un umbral único de Qmax por sexo (ver
 * [com.uroflow.app.utils.IcsReference.clasificar]) — no es un nomograma real (que compararía
 * contra una curva de Qmax vs. volumen evacuado, ajustada por sexo y edad). Son nombres de
 * constante histéricos (coinciden con los valores guardados en Room); el texto que ve el
 * usuario es "Dentro del rango de referencia" / "Por debajo del rango de referencia".
 */
enum class Clasificacion {
    NORMAL,
    BAJO,
    /** Volumen evacuado por debajo del mínimo que exige la ICS para que el estudio sea interpretable. */
    NO_EVALUABLE
}
