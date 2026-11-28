package com.dukansaathi.app.data.remote

import kotlinx.serialization.Serializable

/*
 * Contract proposed to the backend team. Field names are snake_case on the wire.
 * Keep these DTOs separate from Room entities and domain models.
 */

@Serializable
data class LineItemDto(
    val product_id: Long? = null,
    val name: String,
    val quantity: Double,
    val unit: String,
    val unit_price: Long,
)

@Serializable
data class TransactionDto(
    val client_id: String,
    val type: String,
    val customer_id: Long? = null,
    val customer_name: String? = null,
    val product_id: Long? = null,
    val product_name: String? = null,
    val amount: Long,
    val quantity: Double = 0.0,
    val method: String? = null,
    val source: String,
    val created_at: Long,
    val epoch_day: Long,
    val items: List<LineItemDto> = emptyList(),
)

@Serializable
data class TransactionBatchDto(val shop_id: String, val transactions: List<TransactionDto>)

@Serializable
data class BatchResultDto(val accepted: List<String> = emptyList(), val rejected: List<RejectedDto> = emptyList())

@Serializable
data class RejectedDto(val client_id: String, val reason: String = "")

@Serializable
data class InsightDto(val text: String, val basis: String = "")

@Serializable
data class AgentRunRequestDto(val shop_id: String, val epoch_day: Long)

@Serializable
data class RecommendationDto(
    val key: String,
    val type: String,
    val title: String = "",
    val product_name: String = "",
    val customer_id: Long? = null,
    val product_id: Long? = null,
    val suggested_qty: Double = 0.0,
    val amount: Long = 0,
    val reason: String = "",
)

@Serializable
data class TranscriptDto(val text: String, val language: String = "ur")
