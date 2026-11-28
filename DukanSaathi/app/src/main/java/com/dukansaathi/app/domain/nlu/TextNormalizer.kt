package com.dukansaathi.app.domain.nlu

/**
 * Brings Urdu-script, Roman-Urdu and English speech to one comparable token stream:
 * lower-case Roman tokens, ASCII digits, no punctuation.
 */
object TextNormalizer {

    private val urduToRoman: Map<String, String> = mapOf(
        // grammar
        "کو" to "ko", "نے" to "ne", "سے" to "se", "اور" to "aur", "پر" to "par", "پہ" to "pe", "میں" to "mein",
        "کا" to "ka", "کی" to "ki", "کے" to "ke", "دے" to "de", "دیا" to "diya", "دیے" to "diye", "دیئے" to "diye",
        "دی" to "di", "گیا" to "gaya", "گئی" to "gayi", "گئے" to "gaye", "والا" to "wala", "والی" to "wali", "گلی" to "gali",
        "تھا" to "tha", "تھی" to "thi", "تھے" to "thay", "نہیں" to "nahi", "ہے" to "hai", "کر" to "kar", "کرو" to "karo",
        // intents
        "ادھار" to "udhaar", "ادھر" to "udhaar", "کھاتے" to "khate", "کھاتہ" to "khata", "لکھ" to "likh",
        "پیسے" to "paise", "روپے" to "rupay", "روپیہ" to "rupay", "جمع" to "jama", "ادا" to "ada", "واپس" to "wapas",
        "بیچا" to "becha", "بیچی" to "bechi", "بیچے" to "beche", "بکا" to "bika", "بکی" to "biki", "نقد" to "nakad",
        "آیا" to "aaya", "آئے" to "aaye", "آئی" to "aayi", "مال" to "maal", "مانگا" to "maanga", "مانگی" to "maangi",
        "ختم" to "khatam", "سامان" to "saman",
        // units
        "کلو" to "kilo", "بوتل" to "bottle", "پیکٹ" to "packet", "ڈبہ" to "dabba", "ڈبے" to "dabbay", "درجن" to "darjan",
        "لیٹر" to "litre", "بوری" to "bori",
        // numbers
        "ایک" to "ek", "دو" to "do", "تین" to "teen", "چار" to "chaar", "پانچ" to "paanch", "چھ" to "chhe", "سات" to "saat",
        "آٹھ" to "aath", "نو" to "nau", "دس" to "das", "بارہ" to "barah", "بیس" to "bees", "پچاس" to "pachaas",
        "سو" to "sau", "ہزار" to "hazaar", "آدھا" to "aadha", "ڈیڑھ" to "dedh", "ڈھائی" to "dhai",
        // common products
        "چینی" to "cheeni", "ڈالڈا" to "dalda", "دودھ" to "doodh", "آٹا" to "atta", "چائے" to "chai", "تیل" to "tail",
        "چاول" to "chawal", "دال" to "daal", "نمک" to "namak", "صابن" to "sabun", "بسکٹ" to "biscuit", "انڈے" to "anday",
        "گھی" to "ghee", "مصالحہ" to "masala", "نیسلے" to "nestle", "اولپرز" to "olpers", "ٹپال" to "tapal",
        // common names
        "بلال" to "bilal", "عمران" to "imran", "نسرین" to "nasreen", "اسلم" to "aslam", "شازیہ" to "shazia",
        "طارق" to "tariq", "زبیدہ" to "zubaida", "کاشف" to "kashif", "احمد" to "ahmed", "بٹ" to "butt", "حسین" to "hussain",
        "بی" to "bi", "بی‌بی" to "bibi", "بیبی" to "bibi", "صاحب" to "sahib", "خالہ" to "khala",
    )

    private val digitMap = mapOf(
        '۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4', '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9',
        '٠' to '0', '١' to '1', '٢' to '2', '٣' to '3', '٤' to '4', '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9',
    )

    /** Roman spelling variants collapsed to one form. */
    private val variants: Map<String, String> = mapOf(
        "udhar" to "udhaar", "udhaar," to "udhaar", "udaar" to "udhaar", "udhari" to "udhaar",
        "aik" to "ek", "one" to "ek", "two" to "do", "three" to "teen", "char" to "chaar", "four" to "chaar",
        "panch" to "paanch", "five" to "paanch", "che" to "chhe", "chay" to "chhe", "six" to "chhe", "seven" to "saat",
        "ath" to "aath", "eight" to "aath", "nine" to "nau", "ten" to "das", "dus" to "das",
        "hazar" to "hazaar", "thousand" to "hazaar", "hundred" to "sau", "adha" to "aadha", "half" to "aadha",
        "rupees" to "rupay", "rupee" to "rupay", "rupaye" to "rupay", "rupay," to "rupay", "rs" to "rupay", "pkr" to "rupay",
        "kg" to "kilo", "kgs" to "kilo", "kilos" to "kilo", "packets" to "packet", "pack" to "packet", "bottles" to "bottle",
        "chini" to "cheeni", "sugar" to "cheeni", "aya" to "aaya", "ayi" to "aayi", "aye" to "aaye", "mangi" to "maangi",
        "manga" to "maanga", "nahin" to "nahi", "nai" to "nahi", "paisay" to "paise", "paisa" to "paise",
        "diye," to "diye", "diya," to "diya", "dia" to "diya", "diay" to "diye",
    )

    fun normalize(input: String): String {
        val sb = StringBuilder()
        for (ch in input) sb.append(digitMap[ch] ?: ch)
        var s = sb.toString().lowercase()
        // 1,200 -> 1200 ; keep decimals
        s = s.replace(Regex("(?<=\\d),(?=\\d{3})"), "")
        s = s.replace(Regex("[\\p{Punct}&&[^.]]|[۔،؟“”‘’]"), " ")
        s = s.replace(Regex("(?<!\\d)\\.|\\.(?!\\d)"), " ")
        return s.split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ") { tok ->
            val r = urduToRoman[tok] ?: tok
            variants[r] ?: r
        }
    }

    fun tokens(input: String): List<String> = normalize(input).split(' ').filter { it.isNotBlank() }
}
