package com.dukansaathi.app.domain.validation

import com.dukansaathi.app.domain.model.TxnType

enum class Field { AMOUNT, CUSTOMER, PRODUCT, QUANTITY, PRICE, PHONE, NAME, DATE }

/** Validation errors are codes; the UI maps them to localized strings. */
enum class ErrorCode { REQUIRED, MUST_BE_POSITIVE, TOO_LARGE, INVALID_PHONE, DATE_IN_PAST, NOT_A_NUMBER }

data class FieldError(val field: Field, val code: ErrorCode)

data class EntryDraft(
    val type: TxnType,
    val amountText: String = "",
    val customerId: Long? = null,
    val newCustomerName: String? = null,
    val productName: String = "",
    val quantityText: String = "",
    val promiseEpochDay: Long? = null,
)

object EntryValidator {
    const val MAX_AMOUNT = 10_000_000L
    private val phoneRegex = Regex("^(\\+92|0092|92|0)?3\\d{9}$")

    fun parseAmount(text: String): Long? =
        text.replace(",", "").replace("Rs", "", ignoreCase = true).trim().toDoubleOrNull()?.let { Math.round(it) }

    fun parseQuantity(text: String): Double? = text.replace(",", ".").trim().toDoubleOrNull()

    fun validate(d: EntryDraft, today: Long): List<FieldError> {
        val errs = ArrayList<FieldError>()
        fun amount() {
            val a = parseAmount(d.amountText)
            when {
                d.amountText.isBlank() -> errs += FieldError(Field.AMOUNT, ErrorCode.REQUIRED)
                a == null -> errs += FieldError(Field.AMOUNT, ErrorCode.NOT_A_NUMBER)
                a <= 0 -> errs += FieldError(Field.AMOUNT, ErrorCode.MUST_BE_POSITIVE)
                a > MAX_AMOUNT -> errs += FieldError(Field.AMOUNT, ErrorCode.TOO_LARGE)
            }
        }
        fun customer() {
            if (d.customerId == null && d.newCustomerName.isNullOrBlank()) errs += FieldError(Field.CUSTOMER, ErrorCode.REQUIRED)
        }
        fun product() {
            if (d.productName.isBlank()) errs += FieldError(Field.PRODUCT, ErrorCode.REQUIRED)
        }
        fun quantity(allowZero: Boolean = false) {
            val q = parseQuantity(d.quantityText)
            when {
                d.quantityText.isBlank() -> errs += FieldError(Field.QUANTITY, ErrorCode.REQUIRED)
                q == null -> errs += FieldError(Field.QUANTITY, ErrorCode.NOT_A_NUMBER)
                q < 0 || (!allowZero && q == 0.0) -> errs += FieldError(Field.QUANTITY, ErrorCode.MUST_BE_POSITIVE)
                q > 100_000 -> errs += FieldError(Field.QUANTITY, ErrorCode.TOO_LARGE)
            }
        }
        when (d.type) {
            TxnType.SALE -> amount()
            TxnType.CREDIT -> { customer(); amount() }
            TxnType.PAYMENT -> { customer(); amount() }
            TxnType.STOCK_IN -> { product(); quantity() }
            TxnType.STOCK_ADJUST -> { product(); quantity(allowZero = true) }
            TxnType.LOST_DEMAND -> { product(); quantity() }
        }
        if (d.promiseEpochDay != null && d.promiseEpochDay < today) errs += FieldError(Field.DATE, ErrorCode.DATE_IN_PAST)
        return errs
    }

    fun isValidPhone(phone: String): Boolean = phone.isBlank() || phoneRegex.matches(phone.replace(" ", "").replace("-", ""))

    /** 0321-7123414 → 923217123414 (for wa.me links). Null when not a Pakistani mobile. */
    fun toInternational(phone: String): String? {
        val digits = phone.filter { it.isDigit() }
        return when {
            digits.startsWith("92") && digits.length == 12 -> digits
            digits.startsWith("0092") && digits.length == 14 -> digits.drop(2)
            digits.startsWith("03") && digits.length == 11 -> "92" + digits.drop(1)
            digits.startsWith("3") && digits.length == 10 -> "92$digits"
            else -> null
        }
    }

    fun validatePrice(text: String): ErrorCode? {
        val v = parseAmount(text) ?: return if (text.isBlank()) ErrorCode.REQUIRED else ErrorCode.NOT_A_NUMBER
        return when {
            v < 0 -> ErrorCode.MUST_BE_POSITIVE
            v > MAX_AMOUNT -> ErrorCode.TOO_LARGE
            else -> null
        }
    }
}
