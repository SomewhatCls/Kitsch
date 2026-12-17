package com.example.kitsch.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kitsch.data.api.ItchUserDto
import com.example.kitsch.data.auth.AuthRepository
import com.example.kitsch.data.settings.UserPreferencesStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AuthUiState(
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val user: ItchUserDto? = null,
    val enableGamePageRecoloring: Boolean = true,
    val errorMessage: String? = null
)

sealed interface AuthUiEvent {
    data object SignInWithOAuth : AuthUiEvent
    data class SignInWithApiKey(val apiKey: String) : AuthUiEvent
    data object RefreshProfile : AuthUiEvent
    data object SignOut : AuthUiEvent
    data object DismissError : AuthUiEvent
    data class SetGamePageRecoloring(val enabled: Boolean) : AuthUiEvent
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val userPreferencesStore: UserPreferencesStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _launchAuthUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val launchAuthUrl: SharedFlow<String> = _launchAuthUrl.asSharedFlow()

    init {
        viewModelScope.launch {
            combine(
                authRepository.tokensFlow,
                authRepository.lastAuthError,
                userPreferencesStore.enableGamePageRecoloring
            ) { tokens, authError, recoloringEnabled ->
                Triple(tokens.isAuthenticated, authError, recoloringEnabled)
            }.collect { (isAuthed, authError, recoloringEnabled) ->
                val wasAuthed = _uiState.value.isAuthenticated
                _uiState.update { state ->
                    state.copy(
                        isAuthenticated = isAuthed,
                        enableGamePageRecoloring = recoloringEnabled,
                        errorMessage = authError ?: state.errorMessage,
                        user = if (isAuthed) state.user else null
                    )
                }
                if (isAuthed && (!wasAuthed || _uiState.value.user == null)) {
                    refreshProfile()
                }
            }
        }
    }

    fun onEvent(event: AuthUiEvent) {
        when (event) {
            AuthUiEvent.SignInWithOAuth -> startOAuth()
            is AuthUiEvent.SignInWithApiKey -> signInWithApiKey(event.apiKey)
            AuthUiEvent.RefreshProfile -> refreshProfile()
            AuthUiEvent.SignOut -> signOut()
            AuthUiEvent.DismissError -> {
                authRepository.clearError()
                _uiState.update { it.copy(errorMessage = null) }
            }
            is AuthUiEvent.SetGamePageRecoloring -> {
                viewModelScope.launch {
                    userPreferencesStore.setGamePageRecoloring(event.enabled)
                }
            }
        }
    }

    private fun startOAuth() {
        viewModelScope.launch {
            val url = authRepository.createOAuthAuthorizationUrl()
            _launchAuthUrl.emit(url)
        }
    }

    private fun signInWithApiKey(apiKey: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            authRepository.savePersonalApiKey(apiKey)
                .onSuccess { user ->
                    _uiState.update {
                        it.copy(isLoading = false, isAuthenticated = true, user = user, errorMessage = null)
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = error.message ?: "Failed to verify API key.")
                    }
                }
        }
    }

    private fun refreshProfile() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            authRepository.fetchProfile()
                .onSuccess { user ->
                    _uiState.update { it.copy(isLoading = false, user = user, errorMessage = null) }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                }
        }
    }

    private fun signOut() {
        viewModelScope.launch {
            authRepository.signOut()
            _uiState.update { it.copy(isAuthenticated = false, user = null, errorMessage = null) }
        }
    }
}
