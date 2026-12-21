package com.anilili.errors

import com.anilili.diagnostics.DiagnosticsLog

enum class AnililiError(val code: String) {
    CLOUDFLARE_CHALLENGE("NET-10"),
    ACCOUNT_RATE_LIMITED("ACC-01");

    fun report(
        throwable: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap(),
    ) {
        if (throwable != null) {
            DiagnosticsLog.throwable("[$code] $attributes", throwable)
        } else {
            DiagnosticsLog.event("error", code, attributes)
        }
    }
}

fun report(
    error: AnililiError,
    throwable: Throwable? = null,
    attributes: Map<String, Any?> = emptyMap(),
) {
    error.report(throwable, attributes)
}

fun AnililiError.reportError(
    throwable: Throwable? = null,
    attributes: Map<String, Any?> = emptyMap(),
) {
    report(throwable, attributes)
}
