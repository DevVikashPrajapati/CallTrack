package com.vikash.vaultcalls

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Small observable holder the UI reads and the services write. */
object AppState {
    var monitoring by mutableStateOf(false)
    var recording by mutableStateOf(false)
    var helperRunning by mutableStateOf(false)
    var adbStatus by mutableStateOf("")
    var last by mutableStateOf("")
}
