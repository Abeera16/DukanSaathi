package com.dukansaathi.app.data.remote

import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

interface DukanApi {
    @POST("v1/transactions/batch")
    suspend fun uploadTransactions(@Body body: TransactionBatchDto): BatchResultDto

    @GET("v1/insights")
    suspend fun insights(@Query("shop_id") shopId: String): List<InsightDto>

    @POST("v1/agents/run")
    suspend fun runAgents(@Body body: AgentRunRequestDto): List<RecommendationDto>

    @Multipart
    @POST("v1/speech/transcribe")
    suspend fun transcribe(@Part audio: MultipartBody.Part, @Part("language") language: RequestBody): TranscriptDto
}

object NetworkModule {
    val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    /** Returns null when no backend is configured — callers treat that as "offline mode". */
    fun createApi(config: ApiConfig, debug: Boolean): DukanApi? {
        if (!config.isConfigured) return null
        val auth = Interceptor { chain ->
            val req = chain.request().newBuilder().apply {
                if (config.apiKey.isNotBlank()) header("Authorization", "Bearer ${config.apiKey}")
                header("Accept", "application/json")
            }.build()
            chain.proceed(req)
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(auth)
            .apply {
                if (debug) addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
            }
            .build()
        return Retrofit.Builder()
            .baseUrl(config.baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(DukanApi::class.java)
    }
}
