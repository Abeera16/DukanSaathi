package com.dukansaathi.app.domain.agents

import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.EvidenceGroup
import com.dukansaathi.app.domain.model.EvidenceLine
import com.dukansaathi.app.domain.model.EvidenceRecord
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.Promise
import com.dukansaathi.app.domain.model.PromiseStatus
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.model.Recommendation
import com.dukansaathi.app.domain.model.Reminder
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.money.Money
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

/** Everything the on-device advisor agents look at. */
data class AdvisorInput(
    val today: Long,
    val products: List<Product>,
    val customers: List<Customer>,
    val txns: List<Txn>,
    val promises: List<Promise>,
    val reminders: List<Reminder>,
    /** Distributor lead time in days, by distributor id (default 1). */
    val leadDays: Map<Long, Int> = emptyMap(),
    val distributorNames: Map<Long, String> = emptyMap(),
)

private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
internal fun dayLabel(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayFmt)

/**
 * Restock: a stocked item that will run out before the next delivery can arrive.
 * Suggests one week of cover, rounded up to a pack of 6.
 */
object RestockAgent {
    fun run(input: AdvisorInput): List<Recommendation> = input.products.filter { it.stocked }.mapNotNull { p ->
        val daily = Ledger.dailySales(p.id, input.txns, input.today, 7)
        val sold7 = daily.sumOf { it.second }
        if (sold7 <= 0.0) return@mapNotNull null
        val avg = sold7 / 7.0
        val cover = Ledger.daysOfCover(p.quantity, avg) ?: return@mapNotNull null
        val lead = p.distributorId?.let { input.leadDays[it] } ?: 1
        if (cover > lead + 2) return@mapNotNull null
        val target = avg * 7 + avg * lead
        val need = (target - p.quantity).coerceAtLeast(avg * 2)
        val qty = (ceil(need / 6.0) * 6.0)
        val lastIn = input.txns.filter { it.type == TxnType.STOCK_IN && it.productId == p.id }.maxByOrNull { it.epochDay }
        val dist = p.distributorId?.let { input.distributorNames[it] }
        val coverText = if (cover < 1.0) "Aaj khatam" else "${ceil(cover).toInt()} din mein khatam"
        Recommendation(
            type = RecType.RESTOCK,
            key = "restock:${p.id}",
            priority = if (cover < 1.0) 0 else 1,
            productId = p.id,
            productName = p.name,
            suggestedQty = qty,
            amount = Math.round(qty * (if (p.costPrice > 0) p.costPrice else p.price)),
            reason = "${ceil(cover).toInt()} din mein stock khatam hone ka andaza hai",
            cardLines = listOf(
                EvidenceLine("Stock", "${Money.qty(p.quantity)} ${p.unit}"),
                EvidenceLine("7 din mein bikay", "${Money.qty(sold7)} ${p.unit}"),
                EvidenceLine("Andaza", coverText, critical = true),
            ),
            groups = listOf(
                EvidenceGroup("Pichle 7 din ki sale", "sale", daily.map { (d, q) -> EvidenceRecord(d, dayLabel(d), "${Money.qty(q)} ${p.unit}") }),
                EvidenceGroup("Stock record", "stock", listOfNotNull(
                    lastIn?.let { EvidenceRecord(it.epochDay, "${dayLabel(it.epochDay)} · naya maal", "+${Money.qty(it.quantity)}" + (dist?.let { d -> " · $d" } ?: "")) },
                    EvidenceRecord(input.today, "Abhi", "${Money.qty(p.quantity)} ${p.unit}"),
                )),
            ),
            trace = listOf(
                "agent: restock · day ${input.today}",
                "✓ stock ${Money.qty(p.quantity)} from product table",
                "✓ sold_7d ${Money.qty(sold7)} = sum of ${daily.count { it.second > 0 }} days",
                "✓ avg ${"%.1f".format(Locale.US, avg)}/day → cover ${"%.1f".format(Locale.US, cover)}d ≤ lead $lead + 2",
                "suggest ${Money.qty(qty)} (7d + lead, pack of 6)",
            ),
        )
    }
}

/**
 * Collection: money that is overdue — a broken promise, or credit older than 14 days with no promise.
 * Skips customers reminded in the last 5 days.
 */
object CollectionAgent {
    fun run(input: AdvisorInput): List<Recommendation> = input.customers.mapNotNull { c ->
        val txns = input.txns.filter { it.customerId == c.id }
        val balance = Ledger.balance(txns)
        if (balance <= 0) return@mapNotNull null
        val promise = Ledger.activePromise(input.promises.filter { it.customerId == c.id })
        val broken = promise != null && Ledger.isPromiseBroken(promise, input.today)
        val age = Ledger.daysOutstanding(txns, input.today) ?: 0
        if (!broken && !(promise == null && age > 14)) return@mapNotNull null
        val lastReminder = input.reminders.filter { it.customerId == c.id }.maxByOrNull { it.epochDay }
        if (lastReminder != null && input.today - lastReminder.epochDay < 5) return@mapNotNull null
        val lastPay = Ledger.lastPayment(txns)
        val oldest = Ledger.oldestUnpaidDay(txns)
        val records = ArrayList<EvidenceRecord>()
        txns.filter { it.type == TxnType.CREDIT && oldest != null && it.epochDay >= oldest }.sortedBy { it.epochDay }
            .forEach { records.add(EvidenceRecord(it.epochDay, "${dayLabel(it.epochDay)} · Udhaar", Money.format(it.amount))) }
        promise?.let { records.add(EvidenceRecord(it.dueEpochDay, "${dayLabel(it.dueEpochDay)} · Wada", if (broken) "Poora nahi hua" else "Khula", critical = broken)) }
        lastReminder?.let { records.add(EvidenceRecord(it.epochDay, "${dayLabel(it.epochDay)} · WhatsApp reminder", "Bheja")) }
        records.add(EvidenceRecord(input.today, "Baqaya", Money.format(balance)))
        Recommendation(
            type = RecType.COLLECTION,
            key = "collect:${c.id}",
            priority = if (broken) 0 else 2,
            customerId = c.id,
            productName = c.name,
            amount = balance,
            reason = if (broken) "Wada toota" + (lastReminder?.let { ", aur ${input.today - it.epochDay} din se koi rabta nahi" } ?: "")
            else "$age din se udhaar baqi, koi wada nahi",
            cardLines = listOf(
                EvidenceLine("Baqaya", Money.format(balance)),
                EvidenceLine("Purana udhaar", "$age din" + (oldest?.let { " (${dayLabel(it)})" } ?: "")),
                if (promise != null) EvidenceLine("Wada", "${dayLabel(promise.dueEpochDay)} — " + if (broken) "guzar gaya" else "baqi", critical = broken)
                else EvidenceLine("Aakhri payment", lastPay?.let { "${dayLabel(it.epochDay)} · ${Money.format(it.amount)}" } ?: "Kabhi nahi"),
            ),
            groups = listOf(EvidenceGroup("Khata ke records", "khata", records)),
            trace = listOfNotNull(
                "agent: wasooli · day ${input.today}",
                "✓ balance $balance = khata sum",
                oldest?.let { "✓ oldest_unpaid ${LocalDate.ofEpochDay(it)}" },
                promise?.let { "✓ promise ${LocalDate.ofEpochDay(it.dueEpochDay)} " + if (broken) "broken" else "open" },
                lastReminder?.let { "✓ last_reminder ${input.today - it.epochDay}d ≥ 5d min" },
                "verified against ${records.size} records",
            ),
        )
    }
}

/** Lost demand: the same item asked for 3+ times in a week but not available. */
object LostDemandAgent {
    fun run(input: AdvisorInput): List<Recommendation> {
        val start = input.today - 6
        val lost = input.txns.filter { it.type == TxnType.LOST_DEMAND && it.epochDay in start..input.today && !it.productName.isNullOrBlank() }
        return lost.groupBy { it.productName!!.trim().lowercase() }.mapNotNull { (_, entries) ->
            val times = entries.sumOf { maxOf(1.0, it.quantity) }.toInt()
            if (times < 3) return@mapNotNull null
            val name = entries.first().productName!!.trim()
            val catalog = input.products.firstOrNull { it.name.equals(name, ignoreCase = true) }
            val people = entries.mapNotNull { it.customerId }.distinct().size.coerceAtLeast(entries.size.coerceAtMost(times))
            val estPrice = catalog?.price?.takeIf { it > 0 } ?: 330L
            Recommendation(
                type = RecType.LOST_DEMAND,
                key = "lost:${name.lowercase()}",
                priority = 3,
                productId = catalog?.id,
                productName = name,
                suggestedQty = 12.0,
                amount = times * estPrice,
                reason = "Is hafte $times dafa maanga gaya, dukaan mein nahi tha",
                cardLines = listOf(
                    EvidenceLine("Is hafte maanga", "$times dafa · $people customers"),
                    EvidenceLine("Stock mein", if (catalog == null || !catalog.stocked) "Nahi rakhte" else "Khatam"),
                    EvidenceLine("Ganwai sale (andaza)", Money.format(times * estPrice)),
                ),
                groups = listOf(EvidenceGroup("\"Nahi tha\" entries", "lost", entries.sortedBy { it.epochDay }.map {
                    EvidenceRecord(it.epochDay, dayLabel(it.epochDay), "${Money.qty(maxOf(1.0, it.quantity))} dafa")
                })),
                trace = listOf("agent: lost_demand · day ${input.today}", "✓ $times requests in 7d ≥ 3", "✓ catalog: ${catalog?.let { "id ${it.id}" } ?: "not stocked"}"),
            )
        }
    }
}

/** Runs every agent and returns verified recommendations, most urgent first. */
object AdvisorEngine {
    fun run(input: AdvisorInput): List<Recommendation> =
        (CollectionAgent.run(input) + RestockAgent.run(input) + LostDemandAgent.run(input))
            .sortedWith(compareBy<Recommendation> { it.priority }.thenByDescending { it.amount })

    /** The morning briefing: top three, at most one per kind first, then by priority. */
    fun briefing(all: List<Recommendation>): List<Recommendation> {
        val firstOfEach = RecType.entries.mapNotNull { t -> all.firstOrNull { it.type == t } }.sortedBy { all.indexOf(it) }
        return (firstOfEach + all).distinctBy { it.key }.take(3)
    }
}

@Suppress("unused")
private fun Promise.isOpen() = status == PromiseStatus.OPEN
