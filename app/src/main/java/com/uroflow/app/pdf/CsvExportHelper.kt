package com.uroflow.app.pdf

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.uroflow.app.R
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
 * `flow_samples`). Se comparte con el menú de Android (ver [saveCsv]).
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

    /**
     * Guarda el CSV en la caché de la app y devuelve un Uri del FileProvider para compartirlo.
     * No se guarda en Descargas: según la versión de Android y el fabricante, el MediaStore
     * puede rechazar o renombrar un archivo .csv, y el usuario no lo encuentra. Compartirlo
     * con el menú de Android (Drive, correo, etc.) funciona igual en todas las versiones.
     */
    private fun saveCsv(context: Context, content: String, fileName: String): Uri? {
        return try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeText(content, Charsets.UTF_8)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo guardar el CSV \"$fileName\"", e)
            null
        }
    }

    /** Intent para compartir el CSV (Drive, correo, WhatsApp...). */
    fun buildShareIntent(context: Context, uri: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, context.getString(R.string.export_csv))
    }
}
