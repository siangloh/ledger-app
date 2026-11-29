package com.siangloh.ledger.platform

import android.util.Log

var androidFilePickerLauncher: (((String?) -> Unit) -> Unit)? = null

actual fun pickPlatformTextFile(onResult: (String?) -> Unit) {
    val launcher = androidFilePickerLauncher
    if (launcher == null) {
        Log.w("PlatformFilePicker", "androidFilePickerLauncher is not initialized")
        onResult(null)
        return
    }
    try {
        launcher.invoke(onResult)
    } catch (e: Throwable) {
        Log.w("PlatformFilePicker", "Failed to launch platform file picker", e)
        onResult(null)
    }
}
