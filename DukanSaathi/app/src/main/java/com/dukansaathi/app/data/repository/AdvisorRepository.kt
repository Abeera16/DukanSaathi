package com.dukansaathi.app.data.repository

import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.RecommendationEntity
import com.dukansaathi.app.data.db.toDomain
import com.dukansaathi.app.data.prefs.AppPreferences
import com.dukansaathi.app.data.remote.AgentRunRequestDto
import com.dukansaathi.app.data.remote.DukanApi
import com.dukansaathi.app.domain.agents.AdvisorEngine
import com.dukansaathi.app.domain.agents.AdvisorInput
import com.dukansaathi.app.domain.model.EvidenceGroup
import com.dukansaathi.app.domain.model.EvidenceLine
import com.dukansaathi.app.domain.model.EvidenceRecord
import com.dukansaathi.app.domain.model.RecStatus
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.model.Recommendation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class EvLine(val l: String, val v: String, val c: Boolean = false)
@Serializable
private data class EvRecord(val d: Long, val l: String, val v: String, val c: Boolean = false)
@Serializable
private data class EvGroup(val t: String, val s: String, val r: List<EvRecord>)
@Serializable
private data class EvBlob(val reason: String, val lines: List<EvLine>, val groups: List<EvGroup>, val trace: List<String>)

/** A stored recommendation, ready for the UI. */
data class StoredRecommendation(
    val id: Long,
    val type: RecType,
    val status: RecStatus,
    val declineReason: String?,
    val decidedAt: Long?,
    val rec: Recommendation,
    val fromServer: Boolean,
)

/** Runs the advisor agents (on-device; server agents when the backend is available) and stores results per day. */
class AdvisorRepository(
    private val db: AppDatabase,
    private val clock: AppClock,
    private val prefs: AppPreferences,
    private val api: DukanApi?,
) {
    private val json = Json { ignoreUnknownKeys = true }

    @OptIn(ExperimentalCoroutinesApi::class)
    val today: Flow<List<StoredRecommendation>> =
        clock.todayFlow.flatMapLatest { day -> db.recommendationDao().observeForDay(day).map { list -> list.map(::toStored) } }

    fun observe(id: Long): Flow<StoredRecommendation?> = db.recommendationDao().observe(id).map { it?.let(::toStored) }

    /** "Run Agents Now" and the daily morning job call this. Returns how many recommendations exist for today. */
    suspend fun runAgents(): Int {
        val day = clock.todayEpochDay()
        val input = AdvisorInput(
            today = day,
            products = db.productDao().getAll().map { it.toDomain() },
            customers = db.customerDao().getAll().map { it.toDomain() },
            txns = db.transactionDao().getAll().map { it.toDomain() },
            promises = db.promiseDao().getAll().map { it.toDomain() },
            reminders = db.reminderDao().getAll().map { it.toDomain() },
            leadDays = db.distributorDao().getAll().associate { it.id to it.leadDays },
            distributorNames = db.distributorDao().getAll().associate { it.id to it.name },
        )
        val recs = AdvisorEngine.run(input)
        db.recommendationDao().clearPending(day)
        db.recommendationDao().insertAll(recs.map { toEntity(it, day, "DEVICE") })
        // Server agents are additive; failures never block the on-device result.
        if (api != null) runCatching {
            val shopId = db.shopDao().get()?.phone ?: "local"
            val server = api.runAgents(AgentRunRequestDto(shopId, day))
            db.recommendationDao().insertAll(server.map { dto ->
                val rec = Recommendation(
                    type = runCatching { RecType.valueOf(dto.type) }.getOrDefault(RecType.RESTOCK),
                    key = "server:${dto.key}", priority = 4, customerId = dto.customer_id, productId = dto.product_id,
                    productName = dto.product_name.ifBlank { dto.title }, suggestedQty = dto.suggested_qty, amount = dto.amount,
                    reason = dto.reason, cardLines = emptyList(), groups = emptyList(), trace = listOf("source: server"),
                )
                toEntity(rec, day, "SERVER")
            })
        }
        prefs.lastAgentRunDay = day
        return recs.size
    }

    suspend fun accept(id: Long) = db.recommendationDao().decide(id, RecStatus.ACCEPTED.name, null, clock.nowMillis())
    suspend fun decline(id: Long, reason: String?) = db.recommendationDao().decide(id, RecStatus.DECLINED.name, reason, clock.nowMillis())
    suspend fun reopen(id: Long) = db.recommendationDao().decide(id, RecStatus.PENDING.name, null, null)

    private fun toEntity(r: Recommendation, day: Long, source: String): RecommendationEntity {
        val blob = EvBlob(
            reason = r.reason,
            lines = r.cardLines.map { EvLine(it.label, it.value, it.critical) },
            groups = r.groups.map { g -> EvGroup(g.title, g.source, g.records.map { EvRecord(it.epochDay, it.label, it.value, it.critical) }) },
            trace = r.trace,
        )
        return RecommendationEntity(
            recKey = r.key, type = r.type.name, priority = r.priority, customerId = r.customerId, productId = r.productId,
            productName = r.productName, suggestedQty = r.suggestedQty, amount = r.amount,
            evidenceJson = json.encodeToString(EvBlob.serializer(), blob), createdEpochDay = day, source = source,
        )
    }

    private fun toStored(e: RecommendationEntity): StoredRecommendation {
        val blob = runCatching { json.decodeFromString(EvBlob.serializer(), e.evidenceJson) }.getOrNull()
        val type = runCatching { RecType.valueOf(e.type) }.getOrDefault(RecType.RESTOCK)
        val rec = Recommendation(
            type = type, key = e.recKey, priority = e.priority, customerId = e.customerId, productId = e.productId,
            productName = e.productName, suggestedQty = e.suggestedQty, amount = e.amount,
            reason = blob?.reason ?: "",
            cardLines = blob?.lines?.map { EvidenceLine(it.l, it.v, it.c) } ?: emptyList(),
            groups = blob?.groups?.map { g -> EvidenceGroup(g.t, g.s, g.r.map { EvidenceRecord(it.d, it.l, it.v, it.c) }) } ?: emptyList(),
            trace = blob?.trace ?: emptyList(),
        )
        return StoredRecommendation(e.id, type, runCatching { RecStatus.valueOf(e.status) }.getOrDefault(RecStatus.PENDING), e.declineReason, e.decidedAt, rec, e.source == "SERVER")
    }
}
