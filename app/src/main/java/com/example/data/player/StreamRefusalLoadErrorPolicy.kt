package com.example.data.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

@UnstableApi
internal class StreamRefusalLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val responseCode = (loadErrorInfo.exception as? InvalidResponseCodeException)?.responseCode
        if (isStreamRefusal(responseCode)) return C.TIME_UNSET
        if (deadLoadExhausted(
                errorCount = loadErrorInfo.errorCount,
                bytesLoaded = loadErrorInfo.loadEventInfo.bytesLoaded
            )
        ) {
            return C.TIME_UNSET
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo
    ): LoadErrorHandlingPolicy.FallbackSelection? {
        val responseCode = (loadErrorInfo.exception as? InvalidResponseCodeException)?.responseCode
        val hasOtherServer =
            fallbackOptions.isFallbackAvailable(LoadErrorHandlingPolicy.FALLBACK_TYPE_LOCATION)
        if (refusalEndsStream(responseCode, hasOtherServer)) return null
        return super.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
    }
}

internal fun isStreamRefusal(responseCode: Int?): Boolean =
    responseCode == 401 || responseCode == 403

internal fun refusalEndsStream(responseCode: Int?, hasOtherServer: Boolean): Boolean =
    isStreamRefusal(responseCode) && !hasOtherServer

internal fun deadLoadExhausted(errorCount: Int, bytesLoaded: Long): Boolean =
    bytesLoaded == 0L && errorCount >= 2
