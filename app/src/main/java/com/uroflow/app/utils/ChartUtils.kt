package com.uroflow.app.utils

import androidx.core.content.ContextCompat
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.LimitLine
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.github.mikephil.charting.interfaces.datasets.ILineDataSet
import com.uroflow.app.R
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Study
import kotlin.math.roundToInt

/**
 * Configuración compartida de MPAndroidChart. La necesitan MeasurementFragment (en vivo),
 * ResultsFragment y StudyDetailFragment (estático) para el gráfico Q(t), y HistoryFragment
 * para el gráfico de evolución — repetir esta configuración cuatro veces sería puro
 * copy-paste, así que quedó centralizada acá.
 */
object ChartUtils {

    /** Piso del eje Y en ml/s: aunque el vaciado sea chico, no queremos un gráfico "estirado". */
    private const val MIN_Y_AXIS_MAX_ML_S = 30f

    /**
     * Dibuja/actualiza el gráfico Q(t) a partir de las muestras. El eje X es siempre
     * `<ms>/1000` del firmware (nunca la hora de llegada al teléfono, que con BLE llega en
     * ráfagas y desordenaría los puntos), normalizado para que arranque en 0 en la primera
     * muestra de la lista.
     *
     * @param qmax valor de Qmax (el de la ICS: promedio de 2 s, no el pico crudo). Si se
     *   pasa junto con [tQmaxSeconds], se marca con un punto y una línea horizontal con el
     *   valor exacto — así no parece un error que el número sea menor que el pico VISIBLE de
     *   la curva cruda (que sí puede ser mayor, es ruido de una sola muestra).
     * @param tQmaxSeconds tiempo a Qmax (t_a_qmax_s), relativo al INICIO de la micción según
     *   lo manda el RESUMEN. Si se pasa [voidingStartMs] se reubica en el mismo eje que la
     *   curva (que arranca en la primera muestra, no en el inicio real de la micción); si no
     *   se tiene ese dato (p. ej. un estudio viejo del historial sin guardarlo) se dibuja tal
     *   cual, como antes.
     * @param voidingStartMs / [voidingEndMs] instantes de INICIO/FIN de micción (mismo reloj
     *   que las muestras): si se pasan, se dibujan como líneas verticales de referencia.
     */
    fun renderFlowChart(
        chart: LineChart,
        samples: List<FlowSample>,
        qmax: Float? = null,
        tQmaxSeconds: Float? = null,
        voidingStartMs: Long? = null,
        voidingEndMs: Long? = null
    ) {
        if (samples.isEmpty()) {
            chart.clear()
            return
        }

        val originMs = samples.first().timestamp
        fun toX(ms: Long) = (ms - originMs) / 1000f

        // Para mostrar, los flujos negativos (ruido de reposo: en la prueba real oscila
        // ±0.07 ml/s, es normal) se muestran como 0. El valor original no se toca acá: sigue
        // intacto en `samples`, que es lo que se persiste en la base.
        val entries = samples.map { sample -> Entry(toX(sample.timestamp), sample.flujoMlS.coerceAtLeast(0f)) }

        val dataSet = LineDataSet(entries, "Q(t)").apply {
            color = ContextCompat.getColor(chart.context, R.color.color_primary)
            lineWidth = 2.5f
            setDrawCircles(false)
            setDrawValues(false)
            // Lineal, sin suavizado cúbico/bezier: el suavizado inventa picos y valles que
            // no están en los datos reales del firmware.
            mode = LineDataSet.Mode.LINEAR
            setDrawFilled(true)
            fillColor = ContextCompat.getColor(chart.context, R.color.color_primary_light)
            fillAlpha = 200
            setDrawHighlightIndicators(false)
        }

        val dataSets = mutableListOf<ILineDataSet>(dataSet)

        // Punto único en (tQmax, Qmax): un dataset de una sola entrada, sin línea, solo el
        // círculo — es la forma más simple en MPAndroidChart de marcar UN punto puntual.
        if (qmax != null && tQmaxSeconds != null) {
            val qmaxX = if (voidingStartMs != null) toX(voidingStartMs) + tQmaxSeconds else tQmaxSeconds
            val qmaxPointDataSet = LineDataSet(listOf(Entry(qmaxX, qmax.coerceAtLeast(0f))), "Qmax").apply {
                color = android.graphics.Color.TRANSPARENT
                setDrawCircles(true)
                circleRadius = 4f
                setCircleColor(ContextCompat.getColor(chart.context, R.color.color_error))
                setDrawCircleHole(false)
                setDrawValues(false)
                setDrawHighlightIndicators(false)
            }
            dataSets += qmaxPointDataSet
        }

        chart.data = LineData(dataSets)
        chart.description.isEnabled = false
        chart.legend.isEnabled = false
        chart.axisRight.isEnabled = false
        chart.setTouchEnabled(false)

        chart.xAxis.position = XAxis.XAxisPosition.BOTTOM
        chart.xAxis.setDrawGridLines(false)
        chart.xAxis.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)
        chart.xAxis.removeAllLimitLines()

        val peakFlow = (samples.maxOfOrNull { it.flujoMlS } ?: 0f).coerceAtLeast(0f)
        chart.axisLeft.axisMinimum = 0f
        chart.axisLeft.axisMaximum = maxOf(MIN_Y_AXIS_MAX_ML_S, peakFlow * 1.1f)
        chart.axisLeft.setDrawGridLines(true)
        chart.axisLeft.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)
        chart.axisLeft.removeAllLimitLines()
        if (qmax != null) {
            chart.axisLeft.addLimitLine(
                LimitLine(qmax, "Qmax ${qmax.roundToInt()} ml/s").apply {
                    lineColor = ContextCompat.getColor(chart.context, R.color.color_error)
                    lineWidth = 1f
                    textColor = ContextCompat.getColor(chart.context, R.color.color_error)
                    textSize = 9f
                    enableDashedLine(6f, 6f, 0f)
                }
            )
        }

        if (voidingStartMs != null) {
            chart.xAxis.addLimitLine(
                LimitLine(toX(voidingStartMs), "Inicio").apply {
                    lineColor = ContextCompat.getColor(chart.context, R.color.color_accent)
                    lineWidth = 1.5f
                    textColor = ContextCompat.getColor(chart.context, R.color.color_accent)
                    textSize = 10f
                    enableDashedLine(10f, 8f, 0f)
                }
            )
        }
        if (voidingEndMs != null) {
            chart.xAxis.addLimitLine(
                LimitLine(toX(voidingEndMs), "Fin").apply {
                    lineColor = ContextCompat.getColor(chart.context, R.color.color_text_muted)
                    lineWidth = 1.5f
                    textColor = ContextCompat.getColor(chart.context, R.color.color_text_muted)
                    textSize = 10f
                    enableDashedLine(10f, 8f, 0f)
                }
            )
        }
        if (tQmaxSeconds != null) {
            val x = if (voidingStartMs != null) toX(voidingStartMs) + tQmaxSeconds else tQmaxSeconds
            chart.xAxis.addLimitLine(
                LimitLine(x).apply {
                    lineColor = ContextCompat.getColor(chart.context, R.color.color_error)
                    lineWidth = 1.5f
                    enableDashedLine(10f, 8f, 0f)
                }
            )
        }

        chart.invalidate()
    }

    /** Piso del eje Y en ml para el gráfico de volumen: igual criterio que el de flujo. */
    private const val MIN_Y_AXIS_MAX_ML = 50f

    /**
     * Dibuja/actualiza el gráfico Volumen(t) (curva de peso acumulado, en ml asumiendo
     * densidad ≈ 1 g/ml). Mismo eje X que [renderFlowChart] (ms del firmware normalizado a 0
     * en la primera muestra) para que, lado a lado, el pico de Q(t) se pueda leer contra el
     * tramo de mayor pendiente de esta curva.
     */
    fun renderVolumeChart(chart: LineChart, samples: List<FlowSample>) {
        if (samples.isEmpty()) {
            chart.clear()
            return
        }

        val originMs = samples.first().timestamp
        fun toX(ms: Long) = (ms - originMs) / 1000f

        // El peso puede oscilar levemente por debajo de 0 en reposo (ruido de la celda, ver
        // BleDataParser): igual que con el flujo, se recorta solo para mostrar.
        val entries = samples.map { sample -> Entry(toX(sample.timestamp), sample.pesoGramos.coerceAtLeast(0f)) }

        val dataSet = LineDataSet(entries, "Volumen(t)").apply {
            color = ContextCompat.getColor(chart.context, R.color.color_primary_dark)
            lineWidth = 2.5f
            setDrawCircles(false)
            setDrawValues(false)
            mode = LineDataSet.Mode.LINEAR
            setDrawFilled(false)
            setDrawHighlightIndicators(false)
        }

        chart.data = LineData(dataSet)
        chart.description.isEnabled = false
        chart.legend.isEnabled = false
        chart.axisRight.isEnabled = false
        chart.setTouchEnabled(false)

        chart.xAxis.position = XAxis.XAxisPosition.BOTTOM
        chart.xAxis.setDrawGridLines(false)
        chart.xAxis.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)
        chart.xAxis.removeAllLimitLines()

        val peakVolume = (samples.maxOfOrNull { it.pesoGramos } ?: 0f).coerceAtLeast(0f)
        chart.axisLeft.axisMinimum = 0f
        chart.axisLeft.axisMaximum = maxOf(MIN_Y_AXIS_MAX_ML, peakVolume * 1.1f)
        chart.axisLeft.setDrawGridLines(true)
        chart.axisLeft.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)

        chart.invalidate()
    }

    /** Gráfico de barras de evolución de Qmax por estudio, para HistoryFragment. */
    fun renderEvolutionChart(chart: BarChart, studies: List<Study>) {
        if (studies.isEmpty()) {
            chart.clear()
            return
        }

        val sorted = studies.sortedBy { it.fechaHora }
        val entries = sorted.mapIndexed { index, study -> BarEntry(index.toFloat(), study.qmax) }
        val barColors = sorted.map { study ->
            ContextCompat.getColor(chart.context, ChipUtils.colorResFor(study.clasificacion))
        }

        val dataSet = BarDataSet(entries, "Qmax").apply {
            colors = barColors
            setDrawValues(false)
        }

        chart.data = BarData(dataSet).apply { barWidth = 0.6f }
        chart.description.isEnabled = false
        chart.legend.isEnabled = false
        chart.axisRight.isEnabled = false
        chart.setTouchEnabled(false)

        chart.xAxis.position = XAxis.XAxisPosition.BOTTOM
        chart.xAxis.granularity = 1f
        chart.xAxis.setDrawGridLines(false)
        chart.xAxis.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)
        chart.xAxis.valueFormatter = IndexAxisValueFormatter(
            sorted.map { Formatters.formatDateShort(it.fechaHora) }
        )

        chart.axisLeft.axisMinimum = 0f
        chart.axisLeft.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)

        chart.animateY(300)
        chart.invalidate()
    }
}
