package com.uroflow.app.processing

import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.utils.IcsReference

data class ClinicalParameters(
    val qmax: Float,
    val qavg: Float,
    /** Tiempo de micción (Tvoid ICS): desde el inicio hasta el fin del vaciado, incluye pausas. */
    val tvoid: Float,
    val tqmax: Float,
    val volumenTotal: Float,
    val qr: Float,
    val clasificacion: Clasificacion,
    /** Tiempo de flujo: solo la parte del tiempo de micción con flujo > umbral (no incluye pausas). */
    val tFlujo: Float = 0f
)

object ClinicalParametersCalculator {

    /** N_QMAX del firmware: promedio móvil de 20 muestras (2 s a 10 Hz) para suavizar Qmax. */
    private const val QMAX_WINDOW_SIZE = 20

    /** Q_UMBRAL del firmware: por debajo se considera que no hay flujo (ruido de reposo). */
    private const val FLOW_THRESHOLD_ML_S = 1.0f

    /** UMBRAL_INICIO_G equivalente para el camino de respaldo: peso mínimo para contar como inicio real. */
    private const val START_WEIGHT_THRESHOLD_G = 3.0f

    /** K_INICIO del firmware: muestras seguidas por encima del umbral para confirmar el inicio. */
    private const val START_STREAK_COUNT = 3

    /** El fin de flujo se decide mirando si la MASA deja de subir, no si Q vuelve a cruzar el
     * umbral — un montaje inestable puede oscilar en serrucho con picos separados por menos
     * de [END_PAUSE_MS], y mirar solo Q nunca llega a confirmar el fin mientras dure ese ruido. */
    private const val END_PAUSE_MS = 5000L
    private const val END_PLATEAU_MASS_G = 1.0f

    /**
     * Arma los parámetros clínicos directo desde el mensaje RESUMEN del firmware (fin de
     * micción detectado automáticamente por umbral de Q). Es la vía preferida: el ESP32 ya
     * calculó Qmax sobre Q suavizado y Qavg sobre el tiempo real de flujo, algo más preciso
     * que recalcularlo acá a partir de las muestras D recibidas. Los seis valores del
     * RESUMEN se usan tal cual, sin recalcular nada.
     */
    fun fromFirmwareSummary(
        volumenMl: Float,
        qmax: Float,
        qavg: Float,
        tFlujoS: Float,
        tMiccionS: Float,
        tAQmaxS: Float,
        sexo: Sexo
    ): ClinicalParameters {
        val qr = if (qmax != 0f) qavg / qmax else 0f
        val clasificacion = IcsReference.clasificar(qmax, volumenMl, sexo)

        return ClinicalParameters(
            qmax = qmax,
            qavg = qavg,
            tvoid = tMiccionS,
            tqmax = tAQmaxS,
            volumenTotal = volumenMl,
            qr = qr,
            clasificacion = clasificacion,
            tFlujo = tFlujoS
        )
    }

    /**
     * Camino de respaldo, para cuando se corta manualmente ("Detener") o se pierde la
     * conexión ANTES de que el firmware llegue a mandar RESUMEN. Replica, sobre las
     * muestras D (peso, flujo) recibidas hasta ese momento, las mismas reglas que usa el
     * firmware para no dar números que no coincidan con los que daría el ESP32 si hubiera
     * podido terminar:
     *  - Volumen = peso de la última muestra (no se integra flujo × tiempo: una muestra
     *    perdida subestimaría el volumen).
     *  - Qmax = máximo del promedio móvil de 20 muestras (2 s) del flujo, igual que N_QMAX
     *    del firmware. Un pico crudo de una sola muestra da un número mayor al real.
     *  - Inicio = primera muestra de una racha de 3 seguidas con flujo > 1 ml/s y peso > 3 g.
     *  - Fin = última muestra (de toda la medición) con flujo > 1 ml/s.
     *  - Tiempo de micción = fin − inicio.
     *  - Tiempo de flujo = suma de los intervalos entre muestras consecutivas cuyo flujo
     *    sea > 1 ml/s (puede diferir un poco del tiempo de micción si hay huecos sin flujo
     *    en el medio).
     *  - Qavg = volumen / tiempo de flujo (definición ICS), NO el promedio de las muestras
     *    positivas: eso arrastra el ruido de reposo (que también es "positivo") y da
     *    cualquier cosa.
     *  - Tiempo a Qmax = instante del Qmax − inicio.
     */
    fun calculate(samples: List<FlowSample>, sexo: Sexo): ClinicalParameters {
        val ordered = samples.sortedBy { it.timestamp }

        val volumenTotal = ordered.last().pesoGramos

        val (qmax, qmaxTimestamp) = movingAverageMax(ordered, QMAX_WINDOW_SIZE)

        val startIndex = findStartIndex(ordered)
        val endIndex = findEndIndex(ordered, startIndex)

        val startTimestamp = ordered[startIndex].timestamp
        val endTimestamp = ordered[endIndex].timestamp

        val tMiccion = (endTimestamp - startTimestamp).coerceAtLeast(0L) / 1000f
        val tAQmax = (qmaxTimestamp - startTimestamp).coerceAtLeast(0L) / 1000f
        val tFlujo = sumFlowTime(ordered, startIndex, endIndex)

        val qavg = if (tFlujo > 0f) volumenTotal / tFlujo else 0f
        val qr = if (qmax != 0f) qavg / qmax else 0f

        val clasificacion = IcsReference.clasificar(qmax, volumenTotal, sexo)

        return ClinicalParameters(
            qmax = qmax,
            qavg = qavg,
            tvoid = tMiccion,
            tqmax = tAQmax,
            volumenTotal = volumenTotal,
            qr = qr,
            clasificacion = clasificacion,
            tFlujo = tFlujo
        )
    }

    /**
     * Máximo del promedio móvil de [window] muestras, junto con el instante (timestamp) del
     * CENTRO de la ventana que lo alcanzó — no el final de la ventana, porque un promedio
     * móvil "mira para atrás" y su punto representativo real es el centro, igual que hace el
     * firmware al calcular tQmax sobre su propio promedio de N_QMAX muestras.
     */
    private fun movingAverageMax(samples: List<FlowSample>, window: Int): Pair<Float, Long> {
        if (samples.isEmpty()) return 0f to 0L
        if (samples.size < window) {
            // Muy pocas muestras para una ventana completa: usamos el promedio de todas.
            val avg = samples.map { it.flujoMlS }.average().toFloat()
            val center = samples[samples.size / 2].timestamp
            return avg to center
        }

        var sum = 0f
        for (i in 0 until window) sum += samples[i].flujoMlS
        var best = sum / window
        var bestEndIndex = window - 1

        for (i in window until samples.size) {
            sum += samples[i].flujoMlS - samples[i - window].flujoMlS
            val avg = sum / window
            if (avg > best) {
                best = avg
                bestEndIndex = i
            }
        }

        val centerIndex = bestEndIndex - (window - 1) / 2
        val centerTimestamp = samples[centerIndex.coerceIn(0, samples.size - 1)].timestamp
        return best to centerTimestamp
    }

    /** Primera muestra de una racha de [START_STREAK_COUNT] seguidas con flujo y peso reales. */
    private fun findStartIndex(samples: List<FlowSample>): Int {
        var streak = 0
        for (i in samples.indices) {
            val sample = samples[i]
            val qualifies = sample.flujoMlS > FLOW_THRESHOLD_ML_S && sample.pesoGramos > START_WEIGHT_THRESHOLD_G
            if (qualifies) {
                streak++
                if (streak >= START_STREAK_COUNT) return i - START_STREAK_COUNT + 1
            } else {
                streak = 0
            }
        }
        // Nunca hubo una racha clara (medición muy corta/ruidosa): usamos la primera muestra
        // para no reventar, aunque el resultado va a ser poco representativo.
        return 0
    }

    /**
     * Primer punto a partir del cual el peso no vuelve a subir más de [END_PLATEAU_MASS_G]
     * durante los [END_PAUSE_MS] siguientes.
     */
    private fun findEndIndex(samples: List<FlowSample>, startIndex: Int): Int {
        for (i in startIndex until samples.size) {
            var sigueSubiendo = false
            for (j in i + 1 until samples.size) {
                if (samples[j].timestamp - samples[i].timestamp > END_PAUSE_MS) break
                if (samples[j].pesoGramos - samples[i].pesoGramos > END_PLATEAU_MASS_G) {
                    sigueSubiendo = true
                    break
                }
            }
            if (!sigueSubiendo) return i
        }
        return samples.lastIndex
    }

    /**
     * Suma de los intervalos entre muestras consecutivas cuyo flujo supera el umbral,
     * acotada a [startIndex]..[endIndex].
     */
    private fun sumFlowTime(samples: List<FlowSample>, startIndex: Int, endIndex: Int): Float {
        var total = 0f
        // El intervalo QUE TERMINA en startIndex sí cuenta (el flujo ya está arriba del
        // umbral ahí); no hay i-1 si startIndex es 0.
        for (i in maxOf(startIndex, 1)..endIndex) {
            if (samples[i].flujoMlS > FLOW_THRESHOLD_ML_S) {
                val dt = (samples[i].timestamp - samples[i - 1].timestamp) / 1000f
                if (dt > 0f) total += dt
            }
        }
        return total
    }
}
