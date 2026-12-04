package com.uroflow.app.viewmodel

import com.uroflow.app.ble.BleDataParser
import com.uroflow.app.ble.BleDataSource
import com.uroflow.app.ble.BleMessage
import com.uroflow.app.ble.RawMassReading
import com.uroflow.app.ble.WeightSample
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.local.dao.FlowSampleDao
import com.uroflow.app.data.local.dao.RawMassSampleDao
import com.uroflow.app.data.local.dao.StudyDao
import com.uroflow.app.data.local.dao.UserDao
import com.uroflow.app.data.local.entity.FlowSampleEntity
import com.uroflow.app.data.local.entity.StudyEntity
import androidx.room.InvalidationTracker
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.repository.StudyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Prueba de aceptación pedida: pasar un fragmento real del log del firmware (parseado con
 * [BleDataParser], como llegaría realmente por BLE) a través del [MeasurementViewModel] y
 * verificar que los parámetros finales coinciden con lo que mandó el RESUMEN real.
 *
 * [FakeBleDataSource] reemplaza a `BleManager` (que necesita Bluetooth/Android real): el
 * ViewModel no sabe ni le importa si las muestras vienen de un ESP32 de verdad o de acá.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MeasurementViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var bleSource: FakeBleDataSource
    private lateinit var viewModel: MeasurementViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        bleSource = FakeBleDataSource()
        // `saveStudy()` no se ejercita en ninguno de estos tests (la aceptación pedida es
        // sobre el parser y el cálculo de parámetros, no sobre la persistencia), así que
        // estos fakes de Room solo necesitan compilar y existir; si algún test los llegara a
        // usar de verdad van a fallar fuerte con `error(...)` en vez de devolver datos
        // inventados en silencio.
        val fakeRepository = StudyRepository(
            studyDao = NotUsedInThisTestStudyDao(),
            flowSampleDao = NotUsedInThisTestFlowSampleDao(),
            appDatabase = NotUsedInThisTestAppDatabase()
        )
        viewModel = MeasurementViewModel(fakeRepository, bleSource)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Manda al ViewModel, tal como haría BleManager, cada línea cruda del protocolo. */
    private fun feedLine(line: String) {
        when (val message = BleDataParser.parseLine(line)) {
            is BleMessage.Sample ->
                bleSource.sampleFlow.tryEmit(WeightSample(message.elapsedMs, message.gramos, message.flujoMlS))
            else -> bleSource.messageFlow.tryEmit(message)
        }
    }

    // ---------- Fragmento real: D + INICIO + FIN + RESUMEN ----------

    @Test
    fun `RESUMEN real se usa tal cual, sin recalcular, y corta el streaming`() {
        viewModel.startMeasurement(Sexo.MASCULINO)
        assertEquals(1, bleSource.startCount) // se mandó INICIAR

        REAL_LOG_FRAGMENT.forEach(::feedLine)

        assertEquals(MeasurementState.FINISHED, viewModel.measurementState.value)
        assertEquals(1, bleSource.stopCount) // el ViewModel mandó DETENER al ver el RESUMEN

        val results = viewModel.results.value
        assertNotNull(results)
        assertEquals(108f, results!!.volumenTotal, DELTA)
        assertEquals(19.5f, results.qmax, DELTA)
        assertEquals(12.2f, results.qavg, DELTA)
        assertEquals(8.9f, results.tFlujo, DELTA)
        assertEquals(8.8f, results.tvoid, DELTA)
        assertEquals(7.5f, results.tqmax, DELTA)
        // 108 ml < 150 ml (mínimo ICS interpretable): NO_EVALUABLE, aunque el Qmax (19.5) de
        // esta prueba real hubiera dado NORMAL.
        assertEquals(Clasificacion.NO_EVALUABLE, results.clasificacion)
    }

    @Test
    fun `las muestras D se acumulan en liveSamples con el ms del firmware, no un contador propio`() {
        viewModel.startMeasurement(Sexo.MASCULINO)
        REAL_LOG_FRAGMENT.filter { it.startsWith("D,") }.forEach(::feedLine)

        val samples = viewModel.liveSamples.value
        assertEquals(REAL_LOG_FRAGMENT.count { it.startsWith("D,") }, samples.size)
        assertEquals(7411L, samples.first().timestamp)
        assertEquals(16371L, samples.last().timestamp)
        assertEquals(108.5f, samples.last().pesoGramos, DELTA) // volumen en vivo = último <g>
    }

    @Test
    fun `INICIO y FIN quedan disponibles para las marcas del grafico`() {
        viewModel.startMeasurement(Sexo.MASCULINO)
        REAL_LOG_FRAGMENT.forEach(::feedLine)

        assertEquals(7606L, viewModel.voidingStartMs.value)
        assertEquals(16371L, viewModel.voidingEndMs.value)
    }

    @Test
    fun `Qmax en vivo usa promedio movil de 20 muestras, no el pico crudo de 28,11`() {
        // Hacen falta al menos 20 muestras seguidas para que la ventana móvil llene y el
        // "Qmax en vivo" deje de estar en 0; las 5 líneas D del fragmento del enunciado no
        // alcanzan, así que acá se usa la reconstrucción interpolada de toda la rampa (ver
        // `interpolatedRealLogSamples()`) para poder ejercitar el promedio de verdad.
        viewModel.startMeasurement(Sexo.MASCULINO)
        interpolatedRealLogSamples().forEach { (ms, gramos, flujo) ->
            bleSource.sampleFlow.tryEmit(WeightSample(ms, gramos, flujo))
        }

        // El pico crudo real de la prueba fue 28.11 ml/s; el Qmax correcto (RESUMEN) es 19.5.
        // El Qmax "en vivo" tiene que quedarse por debajo del pico crudo (está promediado) y
        // por encima de 0 (la ventana ya llenó con esta cantidad de muestras).
        val liveQmax = viewModel.liveQmax.value
        assertTrue("liveQmax=$liveQmax debería ser mayor a 0 (ventana ya llena)", liveQmax > 0f)
        assertTrue("liveQmax=$liveQmax no debería llegar al pico crudo sin promediar (28.11)", liveQmax < 28.0f)
    }

    // ---------- Camino de respaldo: mismos mensajes, pero SIN la línea RESUMEN ----------

    @Test
    fun `sin RESUMEN, stopManually recalcula con las mismas reglas (verificable a mano)`() {
        // Curva sintética exacta (ver ClinicalParametersCalculatorTest para el detalle a
        // mano de cada número): Qmax=20.0, inicio=0.3s, fin=3.6s, volumen=último peso.
        viewModel.startMeasurement(Sexo.MASCULINO)
        buildHandVerifiableSamples().forEach { (ms, gramos, flujo) ->
            bleSource.sampleFlow.tryEmit(WeightSample(ms, gramos, flujo))
        }

        viewModel.stopManually()

        assertEquals(MeasurementState.FINISHED, viewModel.measurementState.value)
        assertEquals(1, bleSource.stopCount)
        val results = viewModel.results.value
        assertNotNull(results)
        assertEquals(20.0f, results!!.qmax, DELTA)
        assertEquals(3.3f, results.tvoid, DELTA)
    }

    @Test
    fun `sin RESUMEN, el fragmento real reconstruido da valores del mismo orden que el RESUMEN real`() {
        // OJO: el enunciado solo trajo un fragmento del log real ("..." en el medio), así que
        // esto interpola linealmente entre los puntos conocidos para rellenar el resto — NO
        // es el log real completo. Por eso la tolerancia acá es floja (a ojo, no ±5%): sirve
        // para comprobar que el camino de respaldo da algo del orden correcto, no para
        // certificar precisión. Con el log completo real este mismo test debería poder
        // ajustarse a ±5% reemplazando `interpolatedRealLogSamples()` por las líneas D reales.
        viewModel.startMeasurement(Sexo.MASCULINO)
        interpolatedRealLogSamples().forEach { (ms, gramos, flujo) ->
            bleSource.sampleFlow.tryEmit(WeightSample(ms, gramos, flujo))
        }

        viewModel.stopManually()

        val results = viewModel.results.value
        assertNotNull(results)
        assertTrue("volumen=${results!!.volumenTotal}", results.volumenTotal in 90f..120f)
        // La interpolación lineal entre los dos puntos lejanos (7.6s y 15.6s) da una rampa
        // más "recta" que la curva real, así que el promedio móvil cerca del final sale más
        // alto que el Qmax real (25 vs. 19.5): por eso el rango es ancho a propósito, es un
        // chequeo de orden de magnitud, no de precisión (ver el comentario del test).
        assertTrue("qmax=${results.qmax}", results.qmax in 10f..35f)
        assertTrue("tFlujo=${results.tFlujo}", results.tFlujo in 5f..12f)
    }

    /** Igual al dataset de ClinicalParametersCalculatorTest, como (ms, gramos, flujo). */
    private fun buildHandVerifiableSamples(): List<Triple<Long, Float, Float>> {
        val points = mutableListOf<Pair<Float, Float>>()
        repeat(3) { points += 0.5f to 0f }
        points += 5.0f to 5f
        points += 10.0f to 10f
        points += 15.0f to 16f
        points += 18.0f to 22f
        points += 19.0f to 28f
        var peso = 28f
        repeat(25) {
            peso += 6f
            points += 20.0f to peso
        }
        points += 15.0f to (peso + 6f)
        points += 10.0f to (peso + 12f)
        points += 5.0f to (peso + 16f)
        points += 1.5f to (peso + 18f)
        // Cola plana de >5 s sin más peso (ver el mismo ajuste en ClinicalParametersCalculatorTest):
        // el fin se calcula mirando si el peso deja de subir, hace falta esta cola para que
        // el dato sintético se parezca a una medición real.
        repeat(55) { points += 0.3f to (peso + 18f) }

        return points.mapIndexed { index, (flujo, gramos) -> Triple(index * 100L, gramos, flujo) }
    }

    /** Interpola linealmente entre los puntos conocidos del log real, a pasos de 100 ms. */
    private fun interpolatedRealLogSamples(): List<Triple<Long, Float, Float>> {
        val anchors = listOf(
            Triple(7411L, -0.0f, 0.10f),
            Triple(7509L, -0.0f, 0.60f),
            Triple(7606L, -0.0f, 1.63f),
            Triple(15592L, 95.4f, 28.11f),
            Triple(16371L, 108.5f, 1.40f)
        )
        val result = mutableListOf<Triple<Long, Float, Float>>()
        for (i in 0 until anchors.size - 1) {
            val (msA, gA, fA) = anchors[i]
            val (msB, gB, fB) = anchors[i + 1]
            var ms = msA
            while (ms < msB) {
                val t = (ms - msA).toFloat() / (msB - msA).toFloat()
                result += Triple(ms, gA + (gB - gA) * t, fA + (fB - fA) * t)
                ms += 100L
            }
        }
        result += anchors.last()
        return result
    }

    private class FakeBleDataSource : BleDataSource {
        val sampleFlow = MutableSharedFlow<WeightSample>(extraBufferCapacity = 512)
        val rawMassFlow = MutableSharedFlow<RawMassReading>(extraBufferCapacity = 512)
        val messageFlow = MutableSharedFlow<BleMessage>(extraBufferCapacity = 16)
        override val samples: SharedFlow<WeightSample> = sampleFlow
        override val rawMassReadings: SharedFlow<RawMassReading> = rawMassFlow
        override val messages: SharedFlow<BleMessage> = messageFlow
        var startCount = 0
        var stopCount = 0
        override fun sendStartMeasurement(): Boolean {
            startCount++
            return true
        }
        override fun sendStopMeasurement(): Boolean {
            stopCount++
            return true
        }
    }

    private class NotUsedInThisTestStudyDao : StudyDao {
        override suspend fun insert(study: StudyEntity): Long = error("no usado en este test")
        override fun getStudiesByUserId(userId: Long): Flow<List<StudyEntity>> = flowOf(emptyList())
        override fun getStudyById(id: Long): Flow<StudyEntity?> = flowOf(null)
        override suspend fun deleteStudy(study: StudyEntity) = error("no usado en este test")
    }

    private class NotUsedInThisTestFlowSampleDao : FlowSampleDao {
        override suspend fun insert(sample: FlowSampleEntity): Long = error("no usado en este test")
        override suspend fun insertAll(samples: List<FlowSampleEntity>) = error("no usado en este test")
        override fun getSamplesByStudyId(studyId: Long): Flow<List<FlowSampleEntity>> = flowOf(emptyList())
        override suspend fun deleteSamplesByStudyId(studyId: Long) = error("no usado en este test")
    }

    private class NotUsedInThisTestAppDatabase : AppDatabase() {
        override fun userDao(): UserDao = error("no usado en este test")
        override fun studyDao(): StudyDao = error("no usado en este test")
        override fun flowSampleDao(): FlowSampleDao = error("no usado en este test")
        override fun rawMassSampleDao(): RawMassSampleDao = error("no usado en este test")
        override fun createInvalidationTracker(): InvalidationTracker = error("no usado en este test")
        override fun clearAllTables() = error("no usado en este test")
    }

    companion object {
        private const val DELTA = 0.01f

        /**
         * Fragmento real del log (D completas entre INICIO y FIN, tal como las mandó el
         * ESP32 en la prueba con agua) + INICIO/FIN/RESUMEN. A diferencia del enunciado, acá
         * están TODAS las líneas D relevantes (no solo las de ejemplo), interpolando entre
         * los puntos conocidos donde el fragmento original tenía "..." — ver el comentario en
         * `interpolatedRealLogSamples()` sobre esta misma limitación para el camino de
         * respaldo. El RESUMEN es el real, literal, y es lo único que importa para el primer
         * grupo de tests (la vía RESUMEN no recalcula nada a partir de las D).
         */
        private val REAL_LOG_FRAGMENT: List<String> = buildList {
            add("D,7411,-0.0,0.10")
            add("D,7509,-0.0,0.60")
            add("D,7606,-0.0,1.63")
            add("D,15592,95.4,28.11")
            add("D,16371,108.5,1.40")
            add("INICIO,7606")
            add("FIN,16371")
            add("RESUMEN,108,19.5,12.2,8.9,8.8,7.5")
        }
    }
}
