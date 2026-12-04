package com.uroflow.app.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import com.uroflow.app.utils.Formatters
import com.uroflow.app.utils.IcsReference
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Genera el reporte de un estudio, como PDF (en Descargas) o como imagen (en la galería). Las
 * dos variantes comparten el mismo dibujo ([drawReport]) sobre un `Canvas` — una lo manda a
 * una página de `PdfDocument`, la otra a un `Bitmap` — así nunca se desalinean entre sí. Usa
 * la API nativa de Android, sin dependencias externas. Orden de una sola columna (de arriba
 * a abajo): encabezado, gráfico de flujo Q(t), gráfico de volumen V(t), tabla de resultados
 * numéricos y evaluación del registro. Sin sección de comentarios: no agrega información al
 * informe automático.
 *
 * Los dos gráficos NO son una captura de pantalla del gráfico interactivo (que se autoajusta
 * al tamaño de cada estudio): se dibujan acá, directo sobre el `Canvas`, a la escala física
 * que recomienda la ICS para que los registros sean comparables entre equipos — ver
 * [drawScaledChart].
 */
object ReportGenerator {

    private const val TAG = "ReportGenerator"

    private const val PAGE_WIDTH = 595 // A4 a 72dpi aprox.
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CORNER_RADIUS = 6f

    /** Puntos PDF (72/pulgada) por milímetro: la base de la escala "física" de [drawScaledChart]. */
    private const val MM_TO_PT = 72f / 25.4f

    private val colorPrimaryDark = Color.parseColor("#1A4971")
    private val colorPrimary = Color.parseColor("#2D6A9F")
    private val colorTextPrimary = Color.parseColor("#1E293B")
    private val colorTextSecondary = Color.parseColor("#64748B")
    private val colorTextMuted = Color.parseColor("#94A3B8")
    private val colorBorder = Color.parseColor("#E2E8F0")
    private val colorSurfaceVariant = Color.parseColor("#F1F5F9")
    private val colorAccent = Color.parseColor("#4CAF82")
    private val colorWarning = Color.parseColor("#F59E0B")
    private val colorError = Color.parseColor("#E24B4A")
    private val colorWhite = Color.parseColor("#FFFFFF")

    /**
     * Genera el PDF y lo guarda en Descargas. Devuelve un Uri compartible (content://)
     * listo para usar en un Intent.ACTION_SEND, o null si falló (sin tirar excepción: todo
     * este método corre en una coroutine de IO sin manejador de excepciones propio).
     *
     * @param voidingStartMs / [voidingEndMs] instantes de INICIO/FIN de micción (mismo reloj
     *   que [samples]), si se tienen (estudio recién terminado); un estudio viejo del
     *   historial, guardado antes de que existiera este dato, los pasa en null.
     */
    fun generatePdf(
        context: Context,
        user: User,
        study: Study,
        samples: List<FlowSample>,
        voidingStartMs: Long? = null,
        voidingEndMs: Long? = null
    ): Uri? {
        return try {
            val document = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
            val page = document.startPage(pageInfo)
            drawReport(page.canvas, user, study, samples, voidingStartMs, voidingEndMs)
            document.finishPage(page)

            val fileName = buildFileName(user, study, "pdf")
            val uri = savePdf(context, document, fileName)
            document.close()
            uri
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo generar el PDF del estudio ${study.id}", e)
            null
        }
    }

    /**
     * Genera el mismo reporte como una imagen PNG y la guarda en la galería (carpeta
     * "Pictures/UroFlow"), para poder verla directo en la app de Fotos sin pasar por un lector
     * de PDF. En Android 10+ no hace falta ningún permiso (se inserta por MediaStore, como ya
     * hace [savePdf] con Descargas); en versiones anteriores queda en el almacenamiento propio
     * de la app — visible para compartir, pero no en la galería — porque pedir el permiso de
     * almacenamiento de versiones viejas excede lo que hace falta hoy.
     */
    fun generateImage(
        context: Context,
        user: User,
        study: Study,
        samples: List<FlowSample>,
        voidingStartMs: Long? = null,
        voidingEndMs: Long? = null
    ): Uri? {
        return try {
            val bitmap = Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(colorWhite) // el bitmap arranca transparente; el PDF ya es blanco de por sí
            drawReport(canvas, user, study, samples, voidingStartMs, voidingEndMs)

            val fileName = buildFileName(user, study, "png")
            val uri = saveImage(context, bitmap, fileName)
            bitmap.recycle()
            uri
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo generar la imagen del estudio ${study.id}", e)
            null
        }
    }

    /** "<Nombre Apellido> - <fecha del estudio> - UroFlow.<pdf|png>" */
    private fun buildFileName(user: User, study: Study, extension: String): String {
        // DISPLAY_NAME de MediaStore rechaza algunos caracteres ("/" sobre todo); por las
        // dudas sanitizamos el nombre completo en vez de confiar en que nunca va a traer uno
        // raro. Los espacios y guiones quedan bien, son parte del formato pedido.
        val nombreSeguro = "${user.nombre} ${user.apellido}".replace(Regex("[^A-Za-z0-9ÁÉÍÓÚÑáéíóúñ _-]"), "_")
        val fecha = Formatters.formatDateForFileName(study.fechaHora)
        return "$nombreSeguro - $fecha - UroFlow.$extension"
    }

    private fun drawReport(
        canvas: Canvas,
        user: User,
        study: Study,
        samples: List<FlowSample>,
        voidingStartMs: Long?,
        voidingEndMs: Long?
    ) {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorWhite
            textSize = 16f
            isFakeBoldText = true
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextPrimary
            textSize = 11f
            isFakeBoldText = true
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextPrimary
            textSize = 11f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextSecondary
            textSize = 10.5f
        }
        val smallMutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextMuted
            textSize = 8.5f
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorBorder
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }

        val contentWidth = PAGE_WIDTH - 2 * MARGIN

        // --- Encabezado ---
        val headerHeight = 32f
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), headerHeight, Paint().apply { color = colorPrimaryDark })
        canvas.drawText(
            "UroFlow — Reporte de uroflujometría",
            MARGIN,
            headerHeight / 2f + 5f,
            titlePaint
        )

        // --- Franja de datos del paciente ---
        val sexoTexto = if (user.sexo == Sexo.FEMENINO) "Femenino" else "Masculino"
        val edad = Formatters.calculateAge(user.fechaNacimiento)
        val infoBarTop = headerHeight
        val infoBarHeight = 44f
        canvas.drawRect(
            0f,
            infoBarTop,
            PAGE_WIDTH.toFloat(),
            infoBarTop + infoBarHeight,
            Paint().apply { color = colorSurfaceVariant }
        )
        canvas.drawText(
            "Paciente: ${user.nombre} ${user.apellido}   ·   Edad: $edad años   ·   Sexo: $sexoTexto",
            MARGIN,
            infoBarTop + 18f,
            bodyPaint
        )
        canvas.drawText(
            "Fecha del estudio: ${Formatters.formatDateLong(study.fechaHora)}",
            MARGIN,
            infoBarTop + 34f,
            labelPaint
        )
        canvas.drawLine(
            0f,
            infoBarTop + infoBarHeight,
            PAGE_WIDTH.toFloat(),
            infoBarTop + infoBarHeight,
            borderPaint
        )

        // --- Cuerpo: una sola columna, de arriba a abajo ---
        val bodyTop = infoBarTop + infoBarHeight + 20f
        val gap = 14f

        // 1. Gráfico de flujo Q(t) y 2. gráfico de volumen V(t), a la escala estándar de la
        // ICS (ver [drawScaledChart]): sus alturas dependen de los datos del estudio, así que
        // se calculan antes de ubicar el resto de las secciones.
        val layout = ChartsLayout.from(samples, study, voidingStartMs, voidingEndMs, contentWidth)

        val flowChartRect = RectF(MARGIN, bodyTop, MARGIN + contentWidth, bodyTop + layout.flowBoxHeight)
        drawScaledChart(canvas, flowChartRect, layout.flow, sectionPaint, borderPaint, smallMutedPaint)

        val volumeChartTop = flowChartRect.bottom + gap
        val volumeChartRect = RectF(MARGIN, volumeChartTop, MARGIN + contentWidth, volumeChartTop + layout.volumeBoxHeight)
        drawScaledChart(canvas, volumeChartRect, layout.volume, sectionPaint, borderPaint, smallMutedPaint)

        // 3. Resultados numéricos: grilla de 2 columnas (usa mejor el ancho completo).
        val resultRows = listOf(
            "Flujo máximo (Qmax)" to Formatters.formatMlSRounded(study.qmax),
            "Flujo medio (Qavg)" to Formatters.formatMlS(study.qavg),
            "Volumen evacuado" to Formatters.formatMlRounded10(study.volumenTotal),
            "Tiempo de flujo" to Formatters.formatSeconds(study.tFlujo),
            "Tiempo de vaciado" to Formatters.formatSeconds(study.tvoid),
            "Tiempo al Qmax" to Formatters.formatSeconds(study.tqmax),
            "QR (Qavg/Qmax)" to "%.2f".format(Locale.US, study.qr)
        )
        val resultsTop = volumeChartRect.bottom + gap
        val resultsRect = RectF(MARGIN, resultsTop, MARGIN + contentWidth, resultsTop + resultsBoxHeight(resultRows.size))
        drawResultsGrid(canvas, resultsRect, resultRows, sectionPaint, labelPaint, bodyPaint, borderPaint)

        // 4. Evaluación del registro: clasificación + línea VOID + referencia ICS, al final.
        val evalTop = resultsRect.bottom + gap
        val evalRect = RectF(MARGIN, evalTop, MARGIN + contentWidth, evalTop + EVAL_BOX_HEIGHT)
        drawEvaluationBox(
            canvas = canvas,
            rect = evalRect,
            study = study,
            sexoTexto = sexoTexto,
            edad = edad,
            sexo = user.sexo,
            sectionPaint = sectionPaint,
            bodyPaint = bodyPaint,
            mutedPaint = smallMutedPaint,
            borderPaint = borderPaint
        )

        // --- Pie de página ---
        canvas.drawText(
            "Estos resultados no constituyen un diagnóstico clínico.",
            MARGIN,
            PAGE_HEIGHT - MARGIN,
            smallMutedPaint
        )
        val generatedLabel = "UroFlow — generado el ${Formatters.formatDateLong(System.currentTimeMillis())}"
        canvas.drawText(
            generatedLabel,
            PAGE_WIDTH - MARGIN - smallMutedPaint.measureText(generatedLabel),
            PAGE_HEIGHT - MARGIN,
            smallMutedPaint
        )
    }

    private fun resultsBoxHeight(rowCount: Int): Float {
        val rowsPerColumn = ceil(rowCount / 2f).toInt()
        return RESULTS_TITLE_HEIGHT + rowsPerColumn * RESULTS_ROW_HEIGHT + 10f
    }

    /** Tabla de resultados en grilla de 2 columnas: usa mejor el ancho completo de la página. */
    private fun drawResultsGrid(
        canvas: Canvas,
        rect: RectF,
        rows: List<Pair<String, String>>,
        sectionPaint: Paint,
        labelPaint: Paint,
        bodyPaint: Paint,
        borderPaint: Paint
    ) {
        canvas.drawRoundRect(rect, CORNER_RADIUS, CORNER_RADIUS, borderPaint)
        val padding = 12f
        canvas.drawText("Resultados", rect.left + padding, rect.top + 18f, sectionPaint)

        val columns = 2
        val rowsPerColumn = ceil(rows.size / columns.toFloat()).toInt()
        val colWidth = (rect.width() - 2 * padding) / columns
        val gridTop = rect.top + RESULTS_TITLE_HEIGHT + 14f

        rows.forEachIndexed { index, (label, value) ->
            val col = index / rowsPerColumn
            val rowInCol = index % rowsPerColumn
            val colLeft = rect.left + padding + col * colWidth
            val y = gridTop + rowInCol * RESULTS_ROW_HEIGHT
            canvas.drawText(label, colLeft, y, labelPaint)
            canvas.drawText(value, colLeft + colWidth - 12f - bodyPaint.measureText(value), y, bodyPaint)
        }
    }

    /**
     * Clasificación + línea VOID (ICS: Qmax/Volumen evacuado/Volumen residual — este último
     * siempre en guion, no se mide) + referencia ICS. El aviso de que la comparación es
     * simplificada (no un nomograma real ajustado por edad y volumen) va siempre, para que
     * quien lea el PDF no lo confunda con una lectura clínica validada — ver [IcsReference].
     */
    private fun drawEvaluationBox(
        canvas: Canvas,
        rect: RectF,
        study: Study,
        sexoTexto: String,
        edad: Int,
        sexo: Sexo,
        sectionPaint: Paint,
        bodyPaint: Paint,
        mutedPaint: Paint,
        borderPaint: Paint
    ) {
        canvas.drawRoundRect(rect, CORNER_RADIUS, CORNER_RADIUS, borderPaint)
        val padding = 12f
        canvas.drawText("Evaluación del registro", rect.left + padding, rect.top + 18f, sectionPaint)

        val (chipColor, chipText) = when (study.clasificacion) {
            Clasificacion.NORMAL -> colorAccent to "Dentro del rango de referencia"
            Clasificacion.BAJO -> colorWarning to "Por debajo del rango de referencia"
            Clasificacion.NO_EVALUABLE -> colorTextMuted to "No evaluable"
        }
        val chipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = chipColor
            textSize = 11f
            isFakeBoldText = true
        }
        val chipTop = rect.top + 24f + 8f
        val chipRect = RectF(
            rect.left + padding,
            chipTop,
            rect.left + padding + chipTextPaint.measureText(chipText) + 24f,
            chipTop + 20f
        )
        val chipBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chipColor; alpha = 30 }
        canvas.drawRoundRect(chipRect, 10f, 10f, chipBgPaint)
        canvas.drawText(chipText, chipRect.left + 12f, chipRect.top + 14f, chipTextPaint)

        val voidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextPrimary
            textSize = 11f
            isFakeBoldText = true
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val voidTop = chipRect.bottom + 16f
        canvas.drawText(Formatters.formatVoidLine(study.qmax, study.volumenTotal), rect.left + padding, voidTop, voidPaint)

        val noteTop = voidTop + 16f
        canvas.drawText(
            "Qmax mínimo esperado ($sexoTexto, $edad años): ${IcsReference.getQmaxReference(sexo)} ml/s",
            rect.left + padding,
            noteTop,
            bodyPaint
        )
        drawWrappedText(
            canvas = canvas,
            text = "Comparación simplificada: umbral único de Qmax por sexo. No es un nomograma " +
                "ajustado por edad y volumen evacuado. Volumen residual postmicción no medido (sin " +
                "ecografía post-miccional).",
            x = rect.left + padding,
            startY = noteTop + 14f,
            maxWidth = rect.width() - 2 * padding,
            paint = mutedPaint
        )
    }

    /** Word-wrap simple: corta por espacios para que el texto no se salga de [maxWidth]. */
    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        paint: Paint
    ) {
        var y = startY
        val words = text.split(" ")
        var line = StringBuilder()
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                canvas.drawText(line.toString(), x, y, paint)
                y += 11f
                line = StringBuilder(word)
            } else {
                line = StringBuilder(candidate)
            }
        }
        if (line.isNotEmpty()) {
            canvas.drawText(line.toString(), x, y, paint)
        }
    }

    // ===================== Gráficos a escala física (ICS) =====================

    /** Mitad del margen interno del gráfico, lugar reservado para los números del eje Y. */
    private const val CHART_LEFT_LABEL_SPACE = 30f
    private const val CHART_RIGHT_PAD = 10f
    private const val CHART_TOP_PAD = 36f // título + nota de escala
    private const val CHART_BOTTOM_LABEL_SPACE = 16f // números del eje X
    private const val CHART_BOTTOM_PAD = 8f

    /** Tope de alto de cada gráfico: así los dos (flujo + volumen) siempre entran en la página. */
    private const val MAX_PLOT_HEIGHT_PT = 110f

    /**
     * Un eje "a escala real": cuántos puntos PDF representan una unidad de dato (segundos, o
     * ml/s, o decenas de ml). Arranca siempre en la escala estándar de la ICS — [MM_TO_PT] por
     * unidad, es decir 1 mm por unidad — y solo se achica si para este estudio en particular
     * (una micción muy larga, o un pico de flujo/volumen muy alto) no entraría en la página.
     */
    private data class AxisScale(val span: Float, val ptPerUnit: Float) {
        val plotSizePt: Float get() = span * ptPerUnit
        val scaled: Boolean get() = abs(ptPerUnit - MM_TO_PT) > 0.001f
    }

    private fun computeAxis(span: Float, maxPlotPt: Float): AxisScale {
        val safeSpan = max(span, 0.001f)
        val idealPt = safeSpan * MM_TO_PT
        return if (idealPt > maxPlotPt) AxisScale(safeSpan, maxPlotPt / safeSpan) else AxisScale(safeSpan, MM_TO_PT)
    }

    /** Qué dibujar en un gráfico: ya resuelto (ejes, serie, marcadores), para no repetir cálculos. */
    private class ChartSpec(
        val title: String,
        val samples: List<FlowSample>,
        val originMs: Long,
        val timeScale: AxisScale,
        val valueScale: AxisScale,
        val valueOf: (FlowSample) -> Float,
        val valueLabelOf: (Float) -> String,
        val scaleNote: String,
        val qmaxMarker: Pair<Float, Float>?,
        val voidingStartS: Float?,
        val voidingEndS: Float?
    ) {
        val boxHeight: Float
            get() = if (samples.isEmpty()) {
                CHART_TOP_PAD + 40f + CHART_BOTTOM_PAD
            } else {
                CHART_TOP_PAD + valueScale.plotSizePt + CHART_BOTTOM_LABEL_SPACE + CHART_BOTTOM_PAD
            }
    }

    private class ChartsLayout(val flow: ChartSpec, val volume: ChartSpec) {
        val flowBoxHeight get() = flow.boxHeight
        val volumeBoxHeight get() = volume.boxHeight

        companion object {
            fun from(
                samples: List<FlowSample>,
                study: Study,
                voidingStartMs: Long?,
                voidingEndMs: Long?,
                contentWidth: Float
            ): ChartsLayout {
                val maxPlotWidth = contentWidth - CHART_LEFT_LABEL_SPACE - CHART_RIGHT_PAD
                val ordered = samples.sortedBy { it.timestamp }
                val originMs = ordered.firstOrNull()?.timestamp ?: 0L
                val durationS = if (ordered.size >= 2) {
                    max(1f, (ordered.last().timestamp - originMs) / 1000f)
                } else {
                    1f
                }
                val timeScale = computeAxis(durationS, maxPlotWidth)

                val peakFlow = (ordered.maxOfOrNull { it.flujoMlS } ?: 0f).coerceAtLeast(0f)
                val flowScale = computeAxis(max(5f, ceil(peakFlow)), MAX_PLOT_HEIGHT_PT)

                val peakVolume = (ordered.maxOfOrNull { it.pesoGramos } ?: 0f).coerceAtLeast(0f)
                val volumeAxisUnits = max(5f, ceil(peakVolume / 10f)) // unidades de 10 ml
                val volumeScale = computeAxis(volumeAxisUnits, MAX_PLOT_HEIGHT_PT)

                val timeLabel = scaleLabel("s", 1f, MM_TO_PT / timeScale.ptPerUnit)
                val flowLabel = scaleLabel("ml/s", 1f, MM_TO_PT / flowScale.ptPerUnit)
                val volumeLabel = scaleLabel("ml", 10f, 10f * MM_TO_PT / volumeScale.ptPerUnit)

                val voidingStartS = voidingStartMs?.let { (it - originMs) / 1000f }
                val voidingEndS = voidingEndMs?.let { (it - originMs) / 1000f }
                val qmaxX = if (voidingStartS != null) voidingStartS + study.tqmax else study.tqmax

                val flowSpec = ChartSpec(
                    title = "Flujo urinario Q(t)",
                    samples = ordered,
                    originMs = originMs,
                    timeScale = timeScale,
                    valueScale = flowScale,
                    valueOf = { it.flujoMlS.coerceAtLeast(0f) },
                    valueLabelOf = { "${it.roundToInt()}" },
                    scaleNote = "Eje X: Tiempo ($timeLabel)   ·   Eje Y: Flujo ($flowLabel)",
                    qmaxMarker = study.qmax.takeIf { it > 0f }?.let { qmaxX to it.coerceAtLeast(0f) },
                    voidingStartS = voidingStartS,
                    voidingEndS = voidingEndS
                )
                val volumeSpec = ChartSpec(
                    title = "Volumen acumulado V(t)",
                    samples = ordered,
                    originMs = originMs,
                    timeScale = timeScale,
                    valueScale = volumeScale,
                    valueOf = { it.pesoGramos.coerceAtLeast(0f) / 10f },
                    valueLabelOf = { "${(it * 10f).roundToInt()}" },
                    scaleNote = "Eje X: Tiempo ($timeLabel)   ·   Eje Y: Volumen ($volumeLabel)",
                    qmaxMarker = null,
                    voidingStartS = null,
                    voidingEndS = null
                )
                return ChartsLayout(flowSpec, volumeSpec)
            }

            /** "1 mm = 1 s" si coincide con el estándar de la ICS, o "1 mm ≈ X s" si se tuvo que reducir. */
            private fun scaleLabel(unit: String, nominalPerMm: Float, actualPerMm: Float): String {
                val reduced = abs(actualPerMm - nominalPerMm) > 0.01f
                val valueStr = if (reduced) "%.2f".format(Locale.US, actualPerMm) else nominalPerMm.toInt().toString()
                val symbol = if (reduced) "≈" else "="
                return "1 mm $symbol $valueStr $unit"
            }
        }
    }

    /**
     * Dibuja una caja con título, nota de escala y un gráfico de líneas donde el tamaño del
     * área de trazado está fijado en puntos PDF según [ChartSpec.timeScale]/[ChartSpec.valueScale]
     * — no se estira para "usar bien el espacio": esa es justamente la recomendación de la ICS
     * (sección 4 de las recomendaciones de uroflujometría) para que dos registros de distintos
     * equipos, impresos a tamaño real, se puedan superponer y comparar directamente con una
     * regla. Si el estudio es tan largo o tiene un pico tan alto que esa escala no entraría en
     * la página, se reduce (ver [computeAxis]) y la nota de escala lo deja explícito en vez de
     * mostrar un número "1 mm = 1 unidad" que no sería cierto.
     */
    private fun drawScaledChart(
        canvas: Canvas,
        boxRect: RectF,
        spec: ChartSpec,
        sectionPaint: Paint,
        borderPaint: Paint,
        captionPaint: Paint
    ) {
        canvas.drawRoundRect(boxRect, CORNER_RADIUS, CORNER_RADIUS, borderPaint)
        canvas.drawText(spec.title, boxRect.left + 8f, boxRect.top + 16f, sectionPaint)
        canvas.drawText(spec.scaleNote, boxRect.left + 8f, boxRect.top + 28f, captionPaint)

        if (spec.samples.isEmpty()) {
            canvas.drawText("Sin datos para graficar", boxRect.left + 8f, boxRect.top + 50f, captionPaint)
            return
        }

        val plotLeft = boxRect.left + CHART_LEFT_LABEL_SPACE
        val plotTop = boxRect.top + CHART_TOP_PAD
        val plotWidth = spec.timeScale.plotSizePt
        val plotHeight = spec.valueScale.plotSizePt
        val plotRight = plotLeft + plotWidth
        val plotBottom = plotTop + plotHeight

        fun toX(tSeconds: Float) = plotLeft + tSeconds * spec.timeScale.ptPerUnit
        fun toY(value: Float) = plotBottom - value.coerceIn(0f, spec.valueScale.span) * spec.valueScale.ptPerUnit

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorBorder
            strokeWidth = 0.5f
        }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextSecondary
            textSize = 7.5f
        }
        val axisLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorTextSecondary
            strokeWidth = 1f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorPrimary
            strokeWidth = 1.2f
            style = Paint.Style.STROKE
        }
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorError
            strokeWidth = 0.8f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
        }
        val markerLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorError
            textSize = 7.5f
        }

        canvas.save()
        canvas.clipRect(plotLeft, plotTop, plotRight, plotBottom)

        val valueStep = niceStep(spec.valueScale.span)
        var v = 0f
        while (v <= spec.valueScale.span + 0.0001f) {
            val y = toY(v)
            canvas.drawLine(plotLeft, y, plotRight, y, gridPaint)
            v += valueStep
        }
        val timeStep = niceStep(spec.timeScale.span)
        var t = 0f
        while (t <= spec.timeScale.span + 0.0001f) {
            val x = toX(t)
            canvas.drawLine(x, plotTop, x, plotBottom, gridPaint)
            t += timeStep
        }

        val path = Path()
        spec.samples.forEachIndexed { index, sample ->
            val x = toX((sample.timestamp - spec.originMs) / 1000f)
            val y = toY(spec.valueOf(sample))
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)

        if (spec.qmaxMarker != null) {
            val (tS, value) = spec.qmaxMarker
            val y = toY(value)
            canvas.drawLine(plotLeft, y, plotRight, y, markerPaint)
            canvas.drawCircle(toX(tS), y, 2f, Paint(markerLabelPaint).apply { style = Paint.Style.FILL })
        }
        spec.voidingStartS?.let { canvas.drawLine(toX(it), plotTop, toX(it), plotBottom, markerPaint) }
        spec.voidingEndS?.let { canvas.drawLine(toX(it), plotTop, toX(it), plotBottom, markerPaint) }

        canvas.restore()

        if (spec.qmaxMarker != null) {
            val label = "Qmax ${spec.qmaxMarker.second.roundToInt()} ml/s"
            canvas.drawText(label, plotLeft + 2f, toY(spec.qmaxMarker.second) - 3f, markerLabelPaint)
        }

        // Ejes (fuera del clip, para que la línea de abajo/izquierda no tape la grilla).
        canvas.drawLine(plotLeft, plotTop, plotLeft, plotBottom, axisLinePaint)
        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, axisLinePaint)

        v = 0f
        while (v <= spec.valueScale.span + 0.0001f) {
            val y = toY(v)
            val label = spec.valueLabelOf(v)
            canvas.drawText(label, plotLeft - 4f - axisPaint.measureText(label), y + 3f, axisPaint)
            v += valueStep
        }
        t = 0f
        while (t <= spec.timeScale.span + 0.0001f) {
            val x = toX(t)
            val label = t.roundToInt().toString()
            canvas.drawText(label, x - axisPaint.measureText(label) / 2f, plotBottom + 11f, axisPaint)
            t += timeStep
        }
    }

    /** Paso "lindo" de grilla (1/2/5 × potencia de 10) para que el eje no muestre ~5-6 líneas con números feos. */
    private fun niceStep(axisMax: Float, targetLines: Int = 5): Float {
        if (axisMax <= 0f) return 1f
        val rough = axisMax.toDouble() / targetLines
        val magnitude = Math.pow(10.0, Math.floor(Math.log10(rough)))
        val residual = rough / magnitude
        val niceResidual = when {
            residual < 1.5 -> 1.0
            residual < 3.0 -> 2.0
            residual < 7.0 -> 5.0
            else -> 10.0
        }
        return (niceResidual * magnitude).toFloat()
    }

    private fun savePdf(context: Context, document: PdfDocument, fileName: String): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri == null) {
                    Log.e(TAG, "resolver.insert() devolvió null para $fileName")
                    return null
                }
                resolver.openOutputStream(uri)?.use { output -> document.writeTo(output) }
                    ?: Log.e(TAG, "openOutputStream() devolvió null para $uri")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                // Pre-Android 10: NO usamos la carpeta pública de Descargas. Escribir ahí
                // requiere el permiso en tiempo de ejecución WRITE_EXTERNAL_STORAGE (obligatorio
                // desde Android 6, sin importar minSdk), que esta app nunca pide con un diálogo;
                // sin ese permiso, File.outputStream() tira SecurityException y quedaba
                // silenciada acá, mostrando "no se pudo exportar". La carpeta específica de la
                // app en almacenamiento externo (Android/data/<paquete>/files/Download) no
                // necesita ningún permiso en ninguna versión y alcanza para compartir el PDF.
                val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                if (downloadsDir == null) {
                    Log.e(TAG, "getExternalFilesDir(DIRECTORY_DOWNLOADS) devolvió null")
                    return null
                }
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val file = File(downloadsDir, fileName)
                file.outputStream().use { output -> document.writeTo(output) }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo guardar el PDF \"$fileName\"", e)
            null
        }
    }

    /**
     * Guarda [bitmap] como PNG en la galería (Android 10+, sin pedir permisos: inserta por
     * MediaStore en "Pictures/UroFlow", igual que [savePdf] hace con Descargas) o en el
     * almacenamiento propio de la app en versiones anteriores (mismo límite documentado ahí:
     * no aparece en la galería, pero sí se puede compartir).
     */
    private fun saveImage(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/UroFlow")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri == null) {
                    Log.e(TAG, "resolver.insert() devolvió null para $fileName")
                    return null
                }
                resolver.openOutputStream(uri)?.use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
                    ?: Log.e(TAG, "openOutputStream() devolvió null para $uri")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                // Carpeta PÚBLICA de Fotos (no getExternalFilesDir, que es privada de la app y
                // no la ve la Galería): requiere WRITE_EXTERNAL_STORAGE, que acá se asume ya
                // concedido — el pedido del permiso en tiempo de ejecución lo hace la UI antes
                // de llamar a generateImage() (ver ResultsFragment/StudyDetailFragment).
                @Suppress("DEPRECATION")
                val picturesRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val picturesDir = File(picturesRoot, "UroFlow")
                if (!picturesDir.exists()) picturesDir.mkdirs()
                val file = File(picturesDir, fileName)
                file.outputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
                // Escribir el archivo no alcanza para que aparezca en la Galería al toque: hay
                // que avisarle al escáner de medios, si no, el usuario capaz tiene que esperar
                // a que el sistema lo encuentre solo (a veces tarda, a veces nunca).
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo guardar la imagen \"$fileName\"", e)
            null
        }
    }

    private const val RESULTS_TITLE_HEIGHT = 24f
    private const val RESULTS_ROW_HEIGHT = 19f
    private const val EVAL_BOX_HEIGHT = 136f
}
