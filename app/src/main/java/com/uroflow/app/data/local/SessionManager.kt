package com.uroflow.app.data.local

import android.content.Context

/**
 * El dispositivo es portátil y lo puede usar más de un paciente: esta clase guarda solo
 * "quién está usando la app ahora" (sesión), separado de la tabla de pacientes registrados.
 * Cerrar sesión no borra al paciente, solo el puntero de sesión activa.
 */
class SessionManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSessionUserId(): Long = prefs.getLong(KEY_USER_ID, NO_SESSION)

    fun hasSession(): Boolean = getSessionUserId() != NO_SESSION

    fun setSessionUserId(userId: Long) {
        prefs.edit().putLong(KEY_USER_ID, userId).apply()
    }

    fun clearSession() {
        prefs.edit().remove(KEY_USER_ID).apply()
    }

    companion object {
        const val NO_SESSION = -1L
        private const val PREFS_NAME = "uroflow_session"
        private const val KEY_USER_ID = "session_user_id"
    }
}
