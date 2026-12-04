package com.uroflow.app.pdf

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.uroflow.app.R
import com.uroflow.app.data.model.FlowSample
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Genera el reporte (PDF, imagen o CSV, en un hilo de IO) y arma el Intent de mail. Lo usan
 * tanto ResultsFragment como StudyDetailFragment, que necesitan exactamente el mismo flujo de
 * exportación.
 */
object PdfExportHelper {

    private const val TAG = "PdfExportHelper"

    suspend fun generate(
        context: Context,
        user: User,
        study: Study,
        samples: List<FlowSample>,
        voidingStartMs: Long? = null,
        voidingEndMs: Long? = null
    ): Uri? =
        withContext(Dispatchers.IO) {
            try {
                ReportGenerator.generatePdf(context, user, study, samples, voidingStartMs, voidingEndMs)
            } catch (e: Exception) {
                // Red de seguridad final: ReportGenerator ya loguea y captura sus propios
                // pasos, pero si algo se escapa igual no queremos tirar abajo la pantalla
                // (esto corre en una coroutine de Fragment sin manejador de excepciones).
                Log.e(TAG, "Excepción inesperada exportando el PDF", e)
                null
            }
        }

    /** Igual a [generate], pero guarda una imagen PNG en la galería en vez de un PDF en Descargas. */
    suspend fun generateImage(
        context: Context,
        user: User,
        study: Study,
        samples: List<FlowSample>,
        voidingStartMs: Long? = null,
        voidingEndMs: Long? = null
    ): Uri? =
        withContext(Dispatchers.IO) {
            try {
                ReportGenerator.generateImage(context, user, study, samples, voidingStartMs, voidingEndMs)
            } catch (e: Exception) {
                Log.e(TAG, "Excepción inesperada exportando la imagen", e)
                null
            }
        }

    /** Exporta los datos crudos del estudio (RF-20) como CSV, guardado igual que [generate]. */
    suspend fun generateCsv(
        context: Context,
        user: User,
        study: Study,
        samples: List<FlowSample>
    ): Uri? =
        withContext(Dispatchers.IO) {
            try {
                CsvExportHelper.generate(context, user, study, samples)
            } catch (e: Exception) {
                Log.e(TAG, "Excepción inesperada exportando el CSV", e)
                null
            }
        }

    fun buildEmailIntent(context: Context, uri: Uri, recipientEmail: String?): Intent {
        // El nombre "lindo" (Nombre Apellido - fecha - UroFlow.pdf) queda guardado como
        // DISPLAY_NAME del content:// Uri (ver ReportGenerator.savePdf), y normalmente alcanza
        // con eso para que la app de mail arme el adjunto con ese nombre. Pero algunos clientes
        // de mail (Gmail entre ellos) a veces no lo leen bien desde ahí y terminan mandando el
        // adjunto con un nombre al azar tipo UUID. Agregar un ClipData con el nombre explícito
        // le da al cliente de mail una segunda forma, más directa, de encontrar el nombre real.
        val displayName = queryDisplayName(context, uri)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!recipientEmail.isNullOrBlank()) {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
            }
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.export_email_subject))
            if (displayName != null) {
                clipData = ClipData.newUri(context.contentResolver, displayName, uri)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo leer el nombre de archivo de $uri", e)
            null
        }
    }
}
