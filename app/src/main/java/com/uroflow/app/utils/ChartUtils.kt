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
import com.uroflow.app.R
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Study

/**
 * Configuración compartida de MPAndroidChart. La necesitan MeasurementFragment (en vivo),
 * ResultsFragment y StudyDetailFragment (estático) para el gráfico Q(t), y HistoryFragment
 * para el gráfico de evolución — repetir esta configuración cuatro veces sería puro
 * copy-paste, así que quedó centralizada acá.
 */
object ChartUtils {

    /**
     * Dibuja/actualiza el gráfico Q(t) a partir de las muestras.
     * @param tQmaxSeconds si se pasa, dibuja la línea vertical punteada roja en ese punto.
     */
    fun renderFlowChart(chart: LineChart, samples: List<FlowSample>, tQmaxSeconds: Float? = null) {
        if (samples.isEmpty()) {
            chart.clear()
            return
        }

        val firstTimestamp = samples.first().timestamp
        val entries = samples.map { sample ->
            Entry((sample.timestamp - firstTimestamp) / 1000f, sample.flujoMlS)
        }

        val dataSet = LineDataSet(entries, "Q(t)").apply {
            color = ContextCompat.getColor(chart.context, R.color.color_primary)
            lineWidth = 2.5f
            setDrawCircles(false)
            setDrawValues(false)
            mode = LineDataSet.Mode.CUBIC_BEZIER
            setDrawFilled(true)
            fillColor = ContextCompat.getColor(chart.context, R.color.color_primary_light)
            fillAlpha = 200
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

        chart.axisLeft.axisMinimum = 0f
        chart.axisLeft.setDrawGridLines(true)
        chart.axisLeft.textColor = ContextCompat.getColor(chart.context, R.color.color_text_secondary)

        if (tQmaxSeconds != null) {
            val limitLine = LimitLine(tQmaxSeconds).apply {
                lineColor = ContextCompat.getColor(chart.context, R.color.color_error)
                lineWidth = 1.5f
                enableDashedLine(10f, 8f, 0f)
            }
            chart.xAxis.addLimitLine(limitLine)
        }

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
            if (study.clasificacion == Clasificacion.NORMAL) {
                ContextCompat.getColor(chart.context, R.color.color_accent)
            } else {
                ContextCompat.getColor(chart.context, R.color.color_warning)
            }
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
