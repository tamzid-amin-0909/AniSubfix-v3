package com.anilili.data

import android.content.Context
import java.io.InputStream

object MetadataOverrides {
    inline fun <T> read(context: Context, assetName: String, parse: (InputStream) -> T): T {
        return context.assets.open(assetName).use(parse)
    }
}

object ProviderBenchmark {
    fun catalogTtlOrNull(): Long? = null
    fun forceCatalogRefreshEnabled(): Boolean = false
    fun sinkholes(host: String): Boolean = false
    fun pinnedProviderOrNull(): String? = null
}
