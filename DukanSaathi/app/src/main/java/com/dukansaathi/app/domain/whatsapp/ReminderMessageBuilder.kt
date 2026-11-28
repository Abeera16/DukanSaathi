package com.dukansaathi.app.domain.whatsapp

import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.domain.money.Money
import java.net.URLEncoder

enum class Tone { POLITE, DIRECT, AMOUNT_ONLY }

/** Polite collection messages in Urdu or English. The shopkeeper can always edit before sending. */
object ReminderMessageBuilder {

    fun build(
        customerName: String,
        balance: Long,
        shopName: String,
        ownerName: String,
        language: AppLanguage,
        tone: Tone,
        includeAmount: Boolean,
    ): String {
        val first = customerName.trim().substringBefore(' ')
        val owner = ownerName.trim().substringBefore(' ').ifBlank { shopName }
        return when (language) {
            AppLanguage.ENGLISH -> {
                val amount = if (includeAmount) "Your balance at $shopName is ${Money.format(balance)}." else "You have a pending balance at $shopName."
                when (tone) {
                    Tone.POLITE -> "Assalam-o-Alaikum $first bhai, I hope you are well. $amount Please clear it this week if convenient. Thank you — $owner"
                    Tone.DIRECT -> "Assalam-o-Alaikum $first bhai. $amount Kindly pay by this week. — $owner"
                    Tone.AMOUNT_ONLY -> "$shopName: ${if (includeAmount) "baqaya ${Money.format(balance)}" else "baqaya hisaab"} — $owner"
                }
            }
            AppLanguage.URDU -> {
                val amount = if (includeAmount) "$shopName پر آپ کا ${Money.group(balance)} روپے کا حساب باقی ہے۔" else "$shopName پر آپ کا کچھ حساب باقی ہے۔"
                val firstUr = first
                when (tone) {
                    Tone.POLITE -> "السلام علیکم $firstUr بھائی، امید ہے آپ خیریت سے ہوں گے۔ $amount سہولت ہو تو اس ہفتے ادا کر دیجیے گا۔ شکریہ — $owner"
                    Tone.DIRECT -> "السلام علیکم $firstUr بھائی۔ $amount براہ کرم اس ہفتے ادا کر دیں۔ — $owner"
                    Tone.AMOUNT_ONLY -> "$shopName: باقی ${if (includeAmount) "${Money.group(balance)} روپے" else "حساب"} — $owner"
                }
            }
        }
    }

    /** https://wa.me/923217123414?text=... — opens the chat with the message prefilled. */
    fun waLink(internationalPhone: String?, message: String): String {
        val text = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
        return if (internationalPhone.isNullOrBlank()) "https://wa.me/?text=$text" else "https://wa.me/$internationalPhone?text=$text"
    }
}
