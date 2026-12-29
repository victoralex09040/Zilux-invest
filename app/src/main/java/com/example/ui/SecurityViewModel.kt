package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SecurityRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class SecurityViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = SecurityRepository(application)
    private val _securityMethod = MutableStateFlow(repository.getCachedSecurityMethodFast() ?: "none")
    val securityMethod: StateFlow<String> = _securityMethod

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = repository.getSecurityMethod() ?: "none"
            _securityMethod.value = resolved
        }
    }

    fun setSecurityMethod(method: String) {
        _securityMethod.value = method
        viewModelScope.launch(Dispatchers.IO) {
            repository.setSecurityMethod(method)
        }
    }

    fun setPin(pin: String) {
        repository.setPin(pin)
    }

    fun getPin(): String? = repository.getPin()

    fun setPattern(pattern: String) {
        repository.setPattern(pattern)
    }

    fun getPattern(): String? = repository.getPattern()

    fun setFaceData(data: String) {
        repository.setFaceData(data)
    }

    fun getFaceData(): String? = repository.getFaceData()
}
