package com.uroflow.app.processing

import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import org.junit.Assert.assertEquals
import org.junit.Test

class ClinicalParametersCalculatorTest {

    // ---------- Vía preferida: RESUMEN del firmware, sin recalcular nada ----------

    @Test
    fun `fromFirmwareSummary usa los 6 valores del RESUMEN tal cual`() {
        // Línea real de la prueba con agua: RESUMEN,108,19.5,12.2,8.9,8.8,7.5
        val result = ClinicalParametersCalculator.fromFirmwareSummary(
            volumenMl = 108f,
            qmax = 19.5f,
            qavg = 12.2f,
            tFlujoS = 8.9f,
            tMiccionS = 8.8f,
            tAQmaxS = 7.5f,
            sexo = Sexo.MASCULINO
        )

        assertEquals(108f, result.volumenTotal, DELTA)
        assertEquals(19.5f, result.qmax, DELTA)
        assertEquals(12.2f, result.qavg, DELTA)
        assertEquals(8.9f, result.tFlujo, DELTA)
        assertEquals(8.8f, result.tvoid, DELTA)
        assertEquals(7.5f, result.tqmax, DELTA)
        // 108 ml < 150 ml (mínimo ICS para que el estudio sea interpretable): NO_EVALUABLE,
        // aunque el Qmax (19.5) hubiera dado NORMAL. Esta prueba real quedaría hoy marcada
        // así, no por el Qmax sino por el volumen.
        assertEquals(Clasificacion.NO_EVALUABLE, result.clasificacion)
    }

    @Test
    fun `fromFirmwareSummary clasifica BAJO si el qmax no llega al umbral`() {
        val masculino = ClinicalParametersCalculator.fromFirmwareSummary(
            volumenMl = 200f, qmax = 10f, qavg = 8f, tFlujoS = 5f, tMiccionS = 5f, tAQmaxS = 2f,
            sexo = Sexo.MASCULINO
        )
        assertEquals(Clasificacion.BAJO, masculino.clasificacion) // 10 < 12

        val femenino = ClinicalParametersCalculator.fromFirmwareSummary(
            volumenMl = 200f, qmax = 13f, qavg = 8f, tFlujoS = 5f, tMiccionS = 5f, tAQmaxS = 2f,
            sexo = Sexo.FEMENINO
        )
        assertEquals(Clasificacion.BAJO, femenino.clasificacion) // 13 < 15
    }

    @Test
    fun `fromFirmwareSummary clasifica NO_EVALUABLE si el volumen no llega al minimo de la ICS`() {
        // Qmax de sobra (30 >= 12), pero volumen por debajo de los 150 ml mínimos: no es
        // interpretable según la ICS, sin importar qué tan bueno sea el Qmax.
        val result = ClinicalParametersCalculator.fromFirmwareSummary(
            volumenMl = 149f, qmax = 30f, qavg = 20f, tFlujoS = 5f, tMiccionS = 5f, tAQmaxS = 2f,
            sexo = Sexo.MASCULINO
        )
        assertEquals(Clasificacion.NO_EVALUABLE, result.clasificacion)
    }

    // ---------- Camino de respaldo: sin RESUMEN, se recalcula sobre las muestras D ----------

    /**
     * Curva sintética armada a mano, calculable a ojo, para poder verificar CADA número que
     * devuelve `calculate()` (no solo que "de algo parecido"). Simula 10 SPS (100 ms entre
     * muestras), igual que el firmware real:
     *
     *  - t=0.0-0.2s: reposo, flujo 0.5 ml/s (ruido, por debajo del umbral de 1 ml/s).
     *  - t=0.3-0.5s: sube y confirma el inicio (3 muestras seguidas con flujo>1 y peso>3g):
     *    el inicio queda fijado en t=0.3s (la PRIMERA de esa racha de 3).
     *  - t=0.6-0.7s: sigue subiendo (18, 19 ml/s).
     *  - t=0.8-3.2s: meseta de exactamente 20.0 ml/s durante 25 muestras (2.5 s) — sobra para
     *    que una ventana completa de 20 muestras (2 s, N_QMAX del firmware) quede totalmente
     *    adentro y el promedio móvil dé exactamente 20.0, así Qmax es exacto y no aproximado.
     *  - t=3.3-3.6s: baja (15, 10, 5, 1.5 ml/s), con saltos de peso bien por encima de 1 g en
     *    cada paso. La última muestra con flujo>1 es t=3.6s: ahí queda el fin, porque el peso
     *    no vuelve a subir más de 1 g en los 5 s siguientes (ver [END_PLATEAU_MASS_G] /
     *    [END_PAUSE_MS] en `ClinicalParametersCalculator`).
     *  - t=3.7s en adelante (55 muestras): cola plana, sin flujo ni peso nuevo — representa
     *    los 5 s que el firmware real sigue grabando después del vaciado antes de mandar FIN.
     *
     * Con eso: inicio=0.3s, fin=3.6s → Tmicción=3.3s. Volumen = peso de la última muestra
     * (igual al de t=3.6s, porque la cola plana no agrega peso). Qmax = 20.0 (la meseta).
     * Qavg = volumen / tiempoDeFlujo (ICS), NO el promedio de las muestras positivas.
     */
    private fun buildSyntheticSamples(): List<FlowSample> {
        val points = mutableListOf<Pair<Float, Float>>() // flujo to peso

        // Reposo: 3 muestras por debajo del umbral.
        repeat(3) { points += 0.5f to 0f }

        // Confirmación del inicio: 3 muestras seguidas con flujo>1 y peso>3.
        points += 5.0f to 5f
        points += 10.0f to 10f
        points += 15.0f to 16f

        // Sigue subiendo hacia la meseta.
        points += 18.0f to 22f
        points += 19.0f to 28f

        // Meseta de 20.0 ml/s durante 25 muestras (2.5 s), peso subiendo 6 g cada 100 ms
        // (el valor exacto del peso acá no importa para el cálculo de Qmax/inicio/fin: solo
        // se usa el peso de la ÚLTIMA muestra de toda la lista como volumen).
        var peso = 28f
        repeat(25) {
            peso += 6f
            points += 20.0f to peso
        }

        // Baja, con saltos de peso bien por encima de 1 g (para que el fin quede marcado
        // claramente en la última muestra con flujo real, no antes).
        points += 15.0f to (peso + 6f)
        points += 10.0f to (peso + 12f)
        points += 5.0f to (peso + 16f)
        points += 1.5f to (peso + 18f) // última muestra con flujo > 1 ml/s -> acá es el fin

        // Cola plana de >5 s sin más peso: así como queda siempre una medición real (el
        // firmware sigue grabando 5 s más antes de mandar FIN), para que el fin se calcule
        // mirando si el peso deja de subir, no si el firmware ya cortó la grabación.
        val pesoFinal = peso + 18f
        repeat(55) { points += 0.3f to pesoFinal }

        return points.mapIndexed { index, (flujo, pesoGramos) ->
            FlowSample(
                id = 0,
                studyId = 0,
                timestamp = index * 100L,
                pesoGramos = pesoGramos,
                flujoMlS = flujo
            )
        }
    }

    @Test
    fun `calculate reproduce Qmax por promedio movil, no el pico crudo`() {
        val samples = buildSyntheticSamples()
        val result = ClinicalParametersCalculator.calculate(samples, Sexo.MASCULINO)

        // La meseta entera es de 20.0: el promedio móvil de 20 muestras da exactamente eso
        // (no hay ningún pico crudo más alto en este dataset a propósito, para que el
        // resultado sea exacto y no dependa de cuánto "recorta" el promedio un pico real).
        assertEquals(20.0f, result.qmax, DELTA)
    }

    @Test
    fun `calculate detecta inicio y fin igual que el firmware (racha de 3, ultimo sobre el umbral)`() {
        val samples = buildSyntheticSamples()
        val result = ClinicalParametersCalculator.calculate(samples, Sexo.MASCULINO)

        // inicio=0.3s (primera de la racha de 3), fin=3.6s (última muestra con flujo>1).
        assertEquals(3.3f, result.tvoid, DELTA) // tiempo de micción = fin - inicio
        assertEquals(1.5f, result.tqmax, DELTA) // tiempo a Qmax = centro de la meseta - inicio
    }

    @Test
    fun `calculate usa el peso de la ULTIMA muestra como volumen, no flujo integrado`() {
        val samples = buildSyntheticSamples()
        val result = ClinicalParametersCalculator.calculate(samples, Sexo.MASCULINO)

        assertEquals(samples.last().pesoGramos, result.volumenTotal, DELTA)
    }

    @Test
    fun `calculate usa Qavg = volumen sobre tiempo de flujo (ICS), no promedio de positivos`() {
        val samples = buildSyntheticSamples()
        val result = ClinicalParametersCalculator.calculate(samples, Sexo.MASCULINO)

        // tFlujo = suma de intervalos entre muestras consecutivas con flujo>1 ml/s.
        assertEquals(3.4f, result.tFlujo, DELTA)

        val expectedQavg = result.volumenTotal / result.tFlujo
        assertEquals(expectedQavg, result.qavg, DELTA)

        // Si en cambio se promediara el flujo de las muestras positivas (lo que hacía la
        // versión vieja), el resultado sería otro completamente distinto: lo dejamos como
        // referencia para que quede claro que NO es el cálculo que se espera acá.
        val averageOfPositives = samples.filter { it.flujoMlS > 0f }.map { it.flujoMlS }.average().toFloat()
        assertNotEqualsApprox(averageOfPositives, result.qavg)
    }

    @Test
    fun `calculate sin ninguna racha de 3 no explota (fallback a la primera muestra)`() {
        val samples = listOf(
            FlowSample(0, 0, 0L, 0f, 0.2f),
            FlowSample(0, 0, 100L, 0f, 0.3f),
            FlowSample(0, 0, 200L, 5f, 0.4f)
        )
        // No debe tirar excepción aunque no haya un vaciado real reconocible.
        val result = ClinicalParametersCalculator.calculate(samples, Sexo.MASCULINO)
        assertEquals(5f, result.volumenTotal, DELTA)
    }

    private fun assertNotEqualsApprox(a: Float, b: Float) {
        assertEquals(false, kotlin.math.abs(a - b) < DELTA)
    }

    companion object {
        private const val DELTA = 0.01f
    }
}
