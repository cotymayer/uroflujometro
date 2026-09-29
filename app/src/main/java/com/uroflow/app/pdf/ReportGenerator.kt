package com.uroflow.app.pdf

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import com.uroflow.app.utils.Formatters
import com.uroflow.app.utils.IcsReference
import java.io.File

/**
 * Genera el PDF de un estudio (encabezado del paciente, gráfico Q(t), tabla de parámetros,
 * referencias ICS y disclaimer) y lo guarda en Descargas. Usa la API nativa PdfDocument,
 * sin dependencias externas.
 */
object ReportGenerator {

    private const val PAGE_WIDTH = 595 // A4 a 72dpi aprox.
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 40f

    /**
     * Genera el PDF y lo guarda en Descargas. Devuelve un Uri compartible (content://)
     * listo para usar en un Intent.ACTION_SEND, o null si falló.
     */
    fun generatePdf(context: Context, user: User, study: Study, chartBitmap: Bitmap?): Uri? {
        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page = document.startPage(pageInfo)
        val canvas = page.canvas

        val titlePaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 18f
            isFakeBoldText = true
        }
        val sectionPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 14f
            isFakeBoldText = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 12f
        }
        val labelPaint = Paint().apply {
            color = Color.parseColor("#64748B")
            textSize = 10f
        }
        val disclaimerPaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            textSize = 9f
        }

        var y = MARGIN

        canvas.drawText("UroFlow — Reporte de uroflujometría", MARGIN, y, titlePaint)
        y += 26f

        canvas.drawText("Paciente: ${user.nombre} ${user.apellido}", MARGIN, y, bodyPaint)
        y += 16f
        val edad = Formatters.calculateAge(user.fechaNacimiento)
        val sexoTexto = if (user.sexo == Sexo.FEMENINO) "Femenino" else "Masculino"
        canvas.drawText("Edad: $edad años   Sexo: $sexoTexto", MARGIN, y, bodyPaint)
        y += 16f
        canvas.drawText("Fecha del estudio: ${Formatters.formatDateLong(study.fechaHora)}", MARGIN, y, bodyPaint)
        y += 24f

        if (chartBitmap != null) {
            val chartWidth = PAGE_WIDTH - 2 * MARGIN
            val scale = chartWidth / chartBitmap.width
            val chartHeight = chartBitmap.height * scale
            val destRect = RectF(MARGIN, y, MARGIN + chartWidth, y + chartHeight)
            canvas.drawBitmap(chartBitmap, null, destRect, null)
            y += chartHeight + 24f
        }

        canvas.drawText("Parámetros clínicos", MARGIN, y, sectionPaint)
        y += 20f

        val rows = listOf(
            "Qmax" to "%.1f ml/s".format(study.qmax),
            "Qavg" to "%.1f ml/s".format(study.qavg),
            "Tvoid" to Formatters.formatSeconds(study.tvoid),
            "TQmax" to Formatters.formatSeconds(study.tqmax),
            "Volumen total" to Formatters.formatMl(study.volumenTotal),
            "QR (Qavg/Qmax)" to "%.2f".format(study.qr)
        )
        rows.forEach { (label, value) ->
            canvas.drawText(label, MARGIN, y, labelPaint)
            canvas.drawText(value, MARGIN + 180f, y, bodyPaint)
            y += 16f
        }

        y += 8f
        val clasificacionTexto = if (study.clasificacion == Clasificacion.NORMAL) "Normal" else "Bajo"
        canvas.drawText("Clasificación: $clasificacionTexto", MARGIN, y, bodyPaint)
        y += 28f

        canvas.drawText("Referencia ICS", MARGIN, y, sectionPaint)
        y += 20f
        canvas.drawText(
            "Qmax mínimo esperado ($sexoTexto): ${IcsReference.getQmaxReference(user.sexo)} ml/s",
            MARGIN,
            y,
            bodyPaint
        )

        canvas.drawText(
            "Estos resultados no constituyen un diagnóstico clínico.",
            MARGIN,
            PAGE_HEIGHT - MARGIN,
            disclaimerPaint
        )

        document.finishPage(page)

        val fileName = "UroFlow_${user.apellido}_${study.id}.pdf"
        val uri = savePdf(context, document, fileName)
        document.close()
        return uri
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
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { output -> document.writeTo(output) }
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
                    ?: return null
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val file = File(downloadsDir, fileName)
                file.outputStream().use { output -> document.writeTo(output) }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        } catch (e: Exception) {
            null
        }
    }
}
