package com.anilili.diagnostics

import android.util.Log
import okhttp3.Call
import okhttp3.EventListener

object DiagnosticsLog {
    private const val TAG = "Anilili"

    fun event(message: String) {
        Log.d(TAG, message)
    }

    fun event(category: String, name: String, attributes: Map<String, Any?> = emptyMap()) {
        Log.d(TAG, "[$category] $name $attributes")
    }

    fun throwable(message: String, error: Throwable) {
        Log.w(TAG, message, error)
    }
}

object ResolverDiagnostics {
    fun viewChanged(name: String, active: Boolean) {
        Log.d("AnililiResolver", "view=$name active=$active")
    }

    fun rendererGone(name: String, didCrash: Boolean?) {
        Log.w("AnililiResolver", "rendererGone=$name didCrash=$didCrash")
    }

    fun demandChanged(name: String, leases: Int) {
        Log.d("AnililiResolver", "demand=$name leases=$leases")
    }
}

object DiagnosticsHttpEventListener {
    val Factory: EventListener.Factory = EventListener.Factory { _: Call -> EventListener.NONE }
}
