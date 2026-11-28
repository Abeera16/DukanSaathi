package com.dukansaathi.app.domain.money

import kotlin.math.abs
import kotlin.math.roundToLong

/** PKR formatting used across the app: "Rs 7,200", lakh grouping "Rs 1,20,720". */
object Money {
    fun format(amount: Long): String {
        val sign = if (amount < 0) "−" else ""
        return "${sign}Rs ${group(abs(amount))}"
    }

    fun signed(amount: Long): String = if (amount >= 0) "+ ${format(amount)}" else "− ${format(-amount)}"

    /** South-Asian digit grouping: 1,20,720 / 12,34,567. */
    fun group(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val last3 = s.takeLast(3)
        var rest = s.dropLast(3)
        val parts = ArrayList<String>()
        while (rest.length > 2) {
            parts.add(0, rest.takeLast(2)); rest = rest.dropLast(2)
        }
        if (rest.isNotEmpty()) parts.add(0, rest)
        return parts.joinToString(",") + "," + last3
    }

    /** Short form for chart labels: 19850 -> "19.9k". */
    fun short(amount: Long): String =
        if (abs(amount) < 1000) amount.toString()
        else {
            val k = (amount / 100.0).roundToLong() / 10.0
            (if (k % 1.0 == 0.0) k.toLong().toString() else k.toString()) + "k"
        }

    fun qty(q: Double): String = if (q % 1.0 == 0.0) q.toLong().toString() else String.format(java.util.Locale.US, "%.1f", q)
}
