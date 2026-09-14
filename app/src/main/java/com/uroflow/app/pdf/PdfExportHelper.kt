package com.uroflow.app.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import com.uroflow.app.R
import com.uroflow.app.data.model.Study
import com.uroflow.app.data.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Genera el PDF (en un hilo de IO) y arma el Intent de mail. Lo usan tanto ResultsFragment
 * como StudyDetailFragment, que necesitan exactamente el mismo flujo de exportación.
 */
object PdfExportHelper {

    suspend fun generate(context: Context, user: User, study: Study, chartBitmap: Bitmap?): Uri? =
        withContext(Dispatchers.IO) {
            ReportGenerator.generatePdf(context, user, study, chartBitmap)
        }

    fun buildEmailIntent(context: Context, uri: Uri, recipientEmail: String?): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!recipientEmail.isNullOrBlank()) {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(recipientEmail))
            }
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.export_email_subject))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
