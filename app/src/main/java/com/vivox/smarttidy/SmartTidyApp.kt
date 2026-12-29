package com.vivox.smarttidy

import android.app.Application
import android.util.Log

class SmartTidyApp : Application() {

    override fun onCreate() {
        super.onCreate()
        installOfflineTelemetrySafetyGuard()
    }

    /**
     * Because SmartTidy X removes android.permission.INTERNET at the manifest level to guarantee
     * 100% kernel-enforced offline privacy for ID cards & documents, any background telemetry thread
     * inside third-party SDKs (e.g., Google TransportRuntime / Firelog) attempting network sockets
     * might throw a SecurityException on its own worker thread. We safely absorb background-only
     * missing-INTERNET telemetry exceptions while forwarding all real main-thread/app exceptions.
     */
    private fun installOfflineTelemetrySafetyGuard() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val isBackgroundThread = thread.name != "main"
            val isTelemetryNoInternet = throwable is SecurityException &&
                (throwable.message?.contains("INTERNET", ignoreCase = true) == true ||
                    throwable.stackTrace.any {
                        it.className.contains("datatransport") || it.className.contains("mlkit")
                    })
            if (isBackgroundThread && isTelemetryNoInternet) {
                Log.i("SmartTidyOfflineGuard", "Blocked background SDK network attempt (100% offline mode active)")
            } else {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
