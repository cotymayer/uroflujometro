package com.uroflow.app.utils

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import java.io.File

/**
 * Registro de cierres inesperados para diagnóstico sin cable USB: si la app se cierra por
 * un error, se guarda el detalle en un archivo interno y, al volver a abrirla, se muestra
 * en un diálogo para poder copiarlo o compartirlo. No modifica el funcionamiento normal.
 */
object CrashLog {

    private const val FILE_NAME = "ultimo_error.txt"
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                File(appContext.filesDir, FILE_NAME).writeText(error.stackTraceToString())
            } catch (_: Throwable) {
                // Si no se puede guardar, se sigue con el cierre normal.
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun showIfPresent(activity: Activity) {
        val file = File(activity.filesDir, FILE_NAME)
        if (!file.exists()) return
        val text = file.readText()
        file.delete()

        val view = TextView(activity).apply {
            this.text = text
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(40, 24, 40, 0)
        }
        AlertDialog.Builder(activity)
            .setTitle("La app se cerró la última vez")
            .setView(android.widget.ScrollView(activity).apply { addView(view) })
            .setPositiveButton("Copiar") { _, _ ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("error UroFlow", text))
            }
            .setNeutralButton("Compartir") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                activity.startActivity(Intent.createChooser(send, "Compartir error"))
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }
}
