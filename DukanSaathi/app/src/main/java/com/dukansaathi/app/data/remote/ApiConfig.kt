package com.dukansaathi.app.data.remote

import com.dukansaathi.app.BuildConfig

/**
 * Backend configuration, injected at build time from local.properties / environment
 * (see local.properties.example). Never hard-code URLs or keys in UI code.
 */
data class ApiConfig(val baseUrl: String, val apiKey: String) {
    val isConfigured: Boolean get() = baseUrl.startsWith("http") && !baseUrl.contains("example.com")

    companion object {
        fun fromBuildConfig(): ApiConfig {
            val url = BuildConfig.API_BASE_URL.trim().let { if (it.isNotEmpty() && !it.endsWith("/")) "$it/" else it }
            return ApiConfig(url, BuildConfig.API_KEY.trim())
        }
    }
}
