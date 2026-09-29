package com.uroflow.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.local.SessionManager
import com.uroflow.app.data.model.User
import com.uroflow.app.repository.UserRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * El dispositivo es portátil y varios pacientes pueden usarlo en distintos momentos, así
 * que la app maneja una sesión activa (guardada en [SessionManager]) además de la lista de
 * perfiles registrados. login()/logout() cambian la sesión; registerAndLogin() crea un
 * perfil nuevo y lo deja logueado.
 */
class AuthViewModel(
    application: Application,
    private val userRepository: UserRepository,
    private val sessionManager: SessionManager
) : AndroidViewModel(application) {

    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    val allUsers: StateFlow<List<User>> = userRepository.getAllUsers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var observeUserJob: Job? = null

    init {
        val sessionUserId = sessionManager.getSessionUserId()
        if (sessionUserId != SessionManager.NO_SESSION) {
            observeUser(sessionUserId)
        }
    }

    private fun observeUser(userId: Long) {
        observeUserJob?.cancel()
        observeUserJob = viewModelScope.launch {
            userRepository.getUserById(userId).collect { user ->
                _currentUser.value = user
                // El perfil pudo haber sido borrado desde otra sesión: no dejamos una sesión colgada.
                if (user == null) sessionManager.clearSession()
            }
        }
    }

    /** Inicia sesión con un paciente ya registrado. */
    fun login(user: User) {
        sessionManager.setSessionUserId(user.id)
        observeUser(user.id)
    }

    /** Crea un perfil nuevo y lo deja logueado. Devuelve el id generado. */
    suspend fun registerAndLogin(user: User): Long {
        val id = userRepository.saveUser(user)
        login(user.copy(id = id))
        return id
    }

    fun updateUser(user: User) {
        viewModelScope.launch {
            userRepository.updateUser(user)
        }
    }

    /** Cierra la sesión actual para que otro paciente pueda usar el dispositivo. */
    fun logout() {
        sessionManager.clearSession()
        observeUserJob?.cancel()
        _currentUser.value = null
    }

    companion object {
        fun provideFactory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val userDao = AppDatabase.getInstance(application).userDao()
                    return AuthViewModel(
                        application,
                        UserRepository(userDao),
                        SessionManager(application)
                    ) as T
                }
            }
    }
}
