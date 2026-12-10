package com.vikash.vaultcalls

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, NEED_PERMISSION, READY }

/** Small observable holder the UI reads and the services write. */
object AppState {
    var monitoring by mutableStateOf(false)
    var recording by mutableStateOf(false)
    var serviceBound by mutableStateOf(false)
    var shizuku by mutableStateOf(ShizukuState.NOT_RUNNING)
    var last by mutableStateOf("")
}
