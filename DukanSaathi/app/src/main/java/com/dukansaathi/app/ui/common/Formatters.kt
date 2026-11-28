package com.dukansaathi.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dukansaathi.app.R
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.TxnType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object Fmt {
    private val en = Locale.ENGLISH
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", en)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", en)
    private val time = DateTimeFormatter.ofPattern("h:mm a", en)

    fun day(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayMonth)
    fun dayYear(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayMonthYear)
    fun time(millis: Long): String = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), ZoneId.systemDefault()).format(time)
    fun clock(minutes: Int): String = java.time.LocalTime.of(minutes / 60, minutes % 60).format(time)

    /** Pakistani weekday names in Roman Urdu as in the mockups (Itw … Hafta). */
    private val romanDays = listOf("Pir", "Mangal", "Budh", "Jum'rat", "Jum'a", "Hafta", "Itwar")
    private val romanShort = listOf("Pir", "Mng", "Bud", "Jmr", "Jum", "Haf", "Itw")
    private val urduDays = listOf("پیر", "منگل", "بدھ", "جمعرات", "جمعہ", "ہفتہ", "اتوار")

    fun weekday(epochDay: Long, urdu: Boolean): String = (if (urdu) urduDays else romanDays)[LocalDate.ofEpochDay(epochDay).dayOfWeek.value - 1]
    fun weekdayShort(epochDay: Long, urdu: Boolean): String = (if (urdu) urduDays else romanShort)[LocalDate.ofEpochDay(epochDay).dayOfWeek.value - 1]
    fun weekdayByIso(iso: Int, urdu: Boolean): String = (if (urdu) urduDays else romanDays)[iso - 1]

    fun longDate(epochDay: Long, urdu: Boolean): String = "${weekday(epochDay, urdu)}, ${day(epochDay)}"

    fun phoneMasked(phone: String, hide: Boolean): String {
        val d = phone.filter { it.isDigit() }
        if (d.length < 11) return phone
        val p = "${d.substring(0, 4)}-${d.substring(4)}"
        return if (hide) "${p.substring(0, 6)}xx-xx${p.takeLast(2)}" else p
    }

    @Suppress("unused")
    fun monthName(m: Int): String = java.time.Month.of(m).getDisplayName(TextStyle.SHORT, en)
}

@Composable
fun txnTypeLabel(t: TxnType): String = stringResource(
    when (t) {
        TxnType.SALE -> R.string.type_sale
        TxnType.CREDIT -> R.string.type_credit
        TxnType.PAYMENT -> R.string.type_payment
        TxnType.STOCK_IN -> R.string.type_stock
        TxnType.STOCK_ADJUST -> R.string.type_stock_adjust
        TxnType.LOST_DEMAND -> R.string.type_lost
    }
)

@Composable
fun methodLabel(m: PayMethod?): String = when (m) {
    PayMethod.JAZZCASH -> "JazzCash"
    PayMethod.EASYPAISA -> "Easypaisa"
    else -> stringResource(R.string.method_cash)
}
