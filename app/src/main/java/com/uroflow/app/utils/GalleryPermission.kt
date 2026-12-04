package com.uroflow.app.utils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Guardar una imagen en la carpeta PÚBLICA de Fotos (para que aparezca en la Galería real)
 * necesita el permiso `WRITE_EXTERNAL_STORAGE` en Android 9 o anterior. En Android 10+
 * (scoped storage) no hace falta pedir nada: se inserta directo por `MediaStore` — ver
 * [com.uroflow.app.pdf.ReportGenerator.saveImage].
 */
object GalleryPermission {

    /** false en Android 10+: ahí no hay nada que pedir. */
    fun isNeeded(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    fun isGranted(context: Context): Boolean =
        !isNeeded() || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
}
