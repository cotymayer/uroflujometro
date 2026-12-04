package com.uroflow.app.pdf

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import com.uroflow.app.utils.Formatters
import java.io.File
import java.util.Locale

/**
 * Exporta los datos crudos de un estudio (RF-20): un bloque de metadatos/parámetros clínicos
 * y, debajo, la curva completa muestra por muestra (la misma serie "D" que ya se persiste en
 * `flow_samples`). Mismo lugar de guardado que [ReportGenerator] (Descargas), mismo motivo:
 * así las tres exportaciones (PDF, imagen, CSV) se comportan igual para el usuario.
 *
 * Todos los números van con '.' como separador decimal (`Locale.US`), sin importar el idioma
 * del teléfono: una "," decimal rompería el formato CSV, que ya usa "," como separador de
 * columna (mismo cuidado de locale que [com.uroflow.app.ble.BleDataParser]).
 */
object CsvExportHelper {

    private const val TAG = "CsvExportHelper"

    fun generate(context: Context, user: User, study: Study, samples: List<FlowSample>): Uri? {
        return try {
            val csv = buildCsv(user, study, samples)
            val fileName = buildFileName(user, study)
            saveCsv(context, csv, fileName)
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo generar el CSV del estudio ${study.id}", e)
            null
        }
    }

    private fun buildCsv(user: User, study: Study, samples: List<FlowSample>): String {
        val sexoTexto = if (user.sexo == Sexo.FEMENINO) "Femenino" else "Masculino"
        val sb = StringBuilder()

        sb.appendLine("Paciente,${user.nombre} ${user.apellido}")
        sb.appendLine("Sexo,$sexoTexto")
        sb.appendLine("Edad,${Formatters.calculateAge(user.fechaNacimiento)}")
        sb.appendLine("Fecha del estudio,${Formatters.formatDateLong(study.fechaHora)}")
        sb.appendLine()
        sb.appendLine("Qmax_ml_s,${num(study.qmax)}")
        sb.appendLine("Qavg_ml_s,${num(study.qavg)}")
        sb.appendLine("Volumen_evacuado_ml,${num(study.volumenTotal)}")
        sb.appendLine("Tiempo_flujo_s,${num(study.tFlujo)}")
        sb.appendLine("Tiempo_vaciado_s,${num(study.tvoid)}")
        sb.appendLine("Tiempo_a_Qmax_s,${num(study.tqmax)}")
        sb.appendLine("QR_Qavg_Qmax,${num(study.qr)}")
        sb.appendLine("Clasificacion,${study.clasificacion}")
        sb.appendLine()

        sb.appendLine("timestamp_ms,peso_g,flujo_ml_s")
        samples.sortedBy { it.timestamp }.forEach { sample ->
            sb.appendLine("${sample.timestamp},${num(sample.pesoGramos)},${num(sample.flujoMlS)}")
        }

        return sb.toString()
    }

    private fun num(value: Float): String = "%.2f".format(Locale.US, value)

    /** "<Nombre Apellido> - <fecha> - UroFlow.csv", igual criterio que [ReportGenerator.buildFileName]. */
    private fun buildFileName(user: User, study: Study): String {
        val nombreSeguro = "${user.nombre} ${user.apellido}".replace(Regex("[^A-Za-z0-9ÁÉÍÓÚÑáéíóúñ _-]"), "_")
        val fecha = Formatters.formatDateForFileName(study.fechaHora)
        return "$nombreSeguro - $fecha - UroFlow.csv"
    }

    /** Mismo criterio de almacenamiento que [ReportGenerator.savePdf]: ver sus comentarios. */
    private fun saveCsv(context: Context, content: String, fileName: String): Uri? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri == null) {
                    Log.e(TAG, "resolver.insert() devolvió null para $fileName")
                    return null
                }
                resolver.openOutputStream(uri)?.use { output -> output.write(content.toByteArray()) }
                    ?: Log.e(TAG, "openOutputStream() devolvió null para $uri")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } else {
                val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                if (downloadsDir == null) {
                    Log.e(TAG, "getExternalFilesDir(DIRECTORY_DOWNLOADS) devolvió null")
                    return null
                }
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val file = File(downloadsDir, fileName)
                file.writeText(content)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo guardar el CSV \"$fileName\"", e)
            null
        }
    }
}
