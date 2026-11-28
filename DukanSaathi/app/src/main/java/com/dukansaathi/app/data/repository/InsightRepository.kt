package com.dukansaathi.app.data.repository

import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.InsightEntity
import com.dukansaathi.app.data.prefs.AppPreferences
import com.dukansaathi.app.data.remote.DukanApi
import kotlinx.coroutines.flow.Flow

sealed class RefreshResult {
    data object Ok : RefreshResult()
    data object NotConfigured : RefreshResult()
    data class Failed(val message: String) : RefreshResult()
}

/** Server-generated business insights, cached so the Dashboard can show them (dimmed) offline. */
class InsightRepository(private val db: AppDatabase, private val prefs: AppPreferences, private val api: DukanApi?) {
    val insights: Flow<List<InsightEntity>> = db.insightDao().observeAll()

    suspend fun refresh(): RefreshResult {
        val a = api ?: return RefreshResult.NotConfigured
        return try {
            val shopId = db.shopDao().get()?.phone ?: "local"
            val list = a.insights(shopId)
            val now = System.currentTimeMillis()
            db.insightDao().clear()
            db.insightDao().insertAll(list.map { InsightEntity(text = it.text, basis = it.basis, fetchedAt = now) })
            prefs.insightsFetchedAt = now
            RefreshResult.Ok
        } catch (e: Exception) {
            RefreshResult.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
}
