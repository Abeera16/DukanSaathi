package com.dukansaathi.app.domain.nlu

/** A number found in the token stream, with the token span it came from. */
data class FoundNumber(val value: Double, val start: Int, val end: Int)

object NumberWords {
    private val units = mapOf(
        "ek" to 1.0, "do" to 2.0, "teen" to 3.0, "chaar" to 4.0, "paanch" to 5.0, "chhe" to 6.0, "saat" to 7.0,
        "aath" to 8.0, "nau" to 9.0, "das" to 10.0, "gyarah" to 11.0, "barah" to 12.0, "terah" to 13.0, "chaudah" to 14.0,
        "pandrah" to 15.0, "solah" to 16.0, "satrah" to 17.0, "atharah" to 18.0, "unees" to 19.0, "bees" to 20.0,
        "pachees" to 25.0, "tees" to 30.0, "chalees" to 40.0, "pachaas" to 50.0, "sattar" to 70.0,
        "assi" to 80.0, "nawway" to 90.0, "aadha" to 0.5, "dedh" to 1.5, "dhai" to 2.5,
    )
    private val multipliers = mapOf("sau" to 100.0, "hazaar" to 1000.0, "lakh" to 100000.0)

    /** Verbs after which "do" means "give", not 2 ("de do", "likh do"). */
    private val verbsBeforeDo = setOf("de", "likh", "kar", "karo", "rakh", "daal", "dal", "bata", "bhej", "dikha")

    fun isNumberToken(t: String): Boolean = t.toDoubleOrNull() != null || t in units || t in multipliers

    private fun isNumberAt(tokens: List<String>, i: Int): Boolean {
        val t = tokens[i]
        if (!isNumberToken(t)) return false
        if (t == "do" && i > 0 && tokens[i - 1] in verbsBeforeDo) return false
        return true
    }

    /** Finds numbers like "500", "do", "do sau", "paanch hazaar", "1.5", "dedh sau". */
    fun find(tokens: List<String>): List<FoundNumber> {
        val out = ArrayList<FoundNumber>()
        var i = 0
        while (i < tokens.size) {
            if (!isNumberAt(tokens, i)) { i++; continue }
            val start = i
            var total = 0.0
            var current = 0.0
            while (i < tokens.size && isNumberAt(tokens, i)) {
                val t = tokens[i]
                val direct = t.toDoubleOrNull() ?: units[t]
                val mult = multipliers[t]
                if (mult != null) {
                    current = (if (current == 0.0) 1.0 else current) * mult
                    if (mult >= 1000.0) { total += current; current = 0.0 }
                } else if (direct != null) {
                    // "do teen" style ranges or two separate digits: stop before a second plain number
                    if (current != 0.0 && (tokens[i - 1].toDoubleOrNull() != null || units.containsKey(tokens[i - 1]))) break
                    current += direct
                }
                i++
            }
            out.add(FoundNumber(total + current, start, i - 1))
        }
        return out
    }
}
