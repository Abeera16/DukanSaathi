package com.dukansaathi.app.domain.nlu

import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.LineItem
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.TxnType

/** The single question the assistant may ask back (shown on the Follow-up screen). */
sealed class FollowUp {
    data class ChooseCustomer(val spokenName: String, val candidates: List<Customer>) : FollowUp()
    data class AskCustomer(val spokenName: String?) : FollowUp()
    data object AskAmount : FollowUp()
    data object AskType : FollowUp()
    data object AskProduct : FollowUp()
}

/** What the assistant understood — always editable before it is saved. */
data class Proposal(
    val transcript: String,
    val type: TxnType?,
    val customer: Customer? = null,
    val newCustomerName: String? = null,
    val items: List<LineItem> = emptyList(),
    val explicitAmount: Long? = null,
    val method: PayMethod = PayMethod.CASH,
    /** Free-text product for STOCK_IN / LOST_DEMAND when not in the catalog. */
    val productName: String? = null,
    val productId: Long? = null,
    val quantity: Double = 0.0,
    val followUp: FollowUp? = null,
) {
    val amount: Long get() = explicitAmount ?: items.sumOf { it.total }
}

/**
 * Rule-based, on-device understanding of shop speech in Urdu, Roman Urdu and English.
 * Works offline; the backend can later replace or refine it without UI changes.
 */
object VoiceParser {

    private val lostWords = setOf("maanga", "maangi", "mangwaya", "requested", "asked")
    private val stockWords = setOf("maal", "aaya", "aaye", "aayi", "delivery", "received", "stock")
    private val paymentWords = setOf("jama", "ada", "wapas", "payment", "paise", "paid", "wasool", "wasooli")
    private val creditWords = setOf("udhaar", "khate", "khata", "likh", "credit", "qarz")
    private val saleWords = setOf("becha", "bechi", "beche", "bika", "biki", "sale", "nakad", "sold", "bik")
    private val amountMarkers = setOf("rupay")
    private val kaMarkers = setOf("ka", "ki", "ke")
    private val genericGoods = setOf("saman", "samaan", "sauda", "maal", "cheezein", "cheezain")
    private val unitWords = mapOf(
        "kilo" to "kg", "packet" to "packet", "bottle" to "bottle", "dabba" to "dabba", "dabbay" to "dabba",
        "darjan" to "dozen", "litre" to "litre", "bori" to "bori", "crate" to "crate", "pc" to "pc",
    )
    private val stop = setOf(
        "ko", "ne", "se", "aur", "par", "pe", "mein", "ka", "ki", "ke", "de", "diya", "diye", "di", "gaya", "gayi", "gaye",
        "tha", "thi", "thay", "nahi", "hai", "kar", "karo", "ek", "do", "wala", "wali", "customer", "koi", "ne", "bhi",
    )

    fun parse(text: String, products: List<Product>, customers: List<Customer>): Proposal {
        val tokens = TextNormalizer.tokens(text)
        val joined = tokens.joinToString(" ")
        val numbers = NumberWords.find(tokens).toMutableList()
        val used = HashSet<Int>()

        // ---- products
        val items = ArrayList<LineItem>()
        var firstProduct: Product? = null
        var firstProductQty = 0.0
        val matches = matchProducts(tokens, products)
        val productStarts = matches.map { it.start }.toSet()
        for (m in matches) {
            val idx = m.start
            val spanEnd = m.start + m.length - 1
            if (idx in used) continue
            (idx..spanEnd).forEach(used::add)
            // quantity spoken before the product ("do kilo cheeni") …
            var n = numbers.lastOrNull { it.end < idx && idx - it.end <= 3 && (it.start..it.end).none(used::contains) }
            // … or right after it ("tapal do packet"), unless that number belongs to the next product
            if (n == null) {
                n = numbers.firstOrNull { cand ->
                    cand.start > spanEnd && cand.start - spanEnd <= 2 &&
                        (cand.start..cand.end).none(used::contains) &&
                        tokens.getOrNull(cand.end + 1) !in amountMarkers &&
                        tokens.getOrNull(cand.end + 1) !in kaMarkers &&
                        (1..2).none { k -> (cand.end + k) in productStarts }
                }
            }
            var qty = n?.value ?: 1.0
            n?.let { (it.start..it.end).forEach(used::add) }
            val unitTok = (tokens.getOrNull(idx - 1) ?: "").let { unitWords[it] }
                ?: n?.let { tokens.getOrNull(it.end + 1) }?.let { unitWords[it] }
            if (unitTok == "dozen") qty *= 12
            val product = m.product
            if (firstProduct == null) { firstProduct = product; firstProductQty = qty }
            items.add(LineItem(product.id, product.name, qty, product.unit, product.price))
        }

        // ---- explicit amount
        var explicitAmount: Long? = null
        for (n in numbers) {
            if ((n.start..n.end).any { it in used }) continue
            val next = tokens.getOrNull(n.end + 1)
            val next2 = tokens.getOrNull(n.end + 2)
            val prev = tokens.getOrNull(n.start - 1)
            val isAmount = next in amountMarkers || prev == "rupay" ||
                (next in kaMarkers && (next2 == null || next2 in genericGoods || next2 in creditWords || next2 in saleWords))
            if (isAmount) { explicitAmount = n.value.toLong(); (n.start..n.end).forEach(used::add); break }
        }

        // ---- customer
        val (customerHits, spokenName) = matchCustomers(tokens, customers)

        // ---- intent
        val hasLost = tokens.any { it in lostWords } || Regex("\\bnahi (tha|thi|thay|mila|mili)\\b").containsMatchIn(joined) || joined.contains("khatam tha")
        val hasStock = tokens.any { it in stockWords } && !hasLost
        val hasPayment = tokens.any { it in paymentWords } ||
            (items.isEmpty() && explicitAmount != null && Regex("\\b(diye|diya|de gaya|de gayi|de gaye)\\b").containsMatchIn(joined) && tokens.none { it in creditWords })
        val hasCredit = tokens.any { it in creditWords }
        val hasSale = tokens.any { it in saleWords }

        var type: TxnType? = when {
            hasLost -> TxnType.LOST_DEMAND
            hasStock && items.isNotEmpty() -> TxnType.STOCK_IN
            hasCredit -> TxnType.CREDIT
            hasPayment && items.isEmpty() -> TxnType.PAYMENT
            hasSale -> TxnType.SALE
            items.isNotEmpty() && (customerHits.isNotEmpty() || spokenName != null) -> TxnType.CREDIT
            items.isNotEmpty() || explicitAmount != null -> TxnType.SALE
            else -> null
        }

        val method = when {
            tokens.contains("jazzcash") || joined.contains("jazz cash") -> PayMethod.JAZZCASH
            tokens.contains("easypaisa") || joined.contains("easy paisa") -> PayMethod.EASYPAISA
            else -> PayMethod.CASH
        }

        // ---- stock / lost-demand need a product + quantity
        var productName: String? = null
        var quantity = 0.0
        if (type == TxnType.STOCK_IN || type == TxnType.LOST_DEMAND) {
            if (firstProduct != null) {
                productName = firstProduct.name; quantity = firstProductQty
            } else if (type == TxnType.LOST_DEMAND) {
                productName = guessProductPhrase(tokens)
                quantity = 1.0
            }
            if (type == TxnType.STOCK_IN) {
                // "Olpers aaye 24" — a trailing count after the product
                val trailing = numbers.lastOrNull { (it.start..it.end).none(used::contains) }
                if (trailing != null && firstProduct != null && firstProductQty == 1.0) quantity = trailing.value
            }
        }

        val customer = if (customerHits.size == 1) customerHits.first() else null
        var proposal = Proposal(
            transcript = text,
            type = type,
            customer = customer,
            newCustomerName = if (customerHits.isEmpty()) spokenName?.replaceFirstChar { it.uppercase() } else null,
            items = if (type == TxnType.STOCK_IN || type == TxnType.LOST_DEMAND) emptyList() else items,
            explicitAmount = explicitAmount,
            method = method,
            productName = productName,
            productId = if (type == TxnType.STOCK_IN || type == TxnType.LOST_DEMAND) firstProduct?.id else null,
            quantity = quantity,
        )
        proposal = proposal.copy(
            followUp = when {
                customerHits.size > 1 -> FollowUp.ChooseCustomer(spokenName ?: customerHits.first().name.substringBefore(' '), customerHits)
                else -> missing(proposal)
            }
        )
        if (type == null) proposal = proposal.copy(followUp = FollowUp.AskType)
        return proposal
    }

    /** Applies the shopkeeper's (spoken or tapped) answer to the open question. */
    fun answer(p: Proposal, answer: String, customers: List<Customer>): Proposal {
        val tokens = TextNormalizer.tokens(answer)
        val updated = when (val f = p.followUp) {
            is FollowUp.ChooseCustomer -> {
                val pick = pickCandidate(tokens, f.candidates)
                if (pick != null) p.copy(customer = pick, newCustomerName = null) else p
            }
            is FollowUp.AskCustomer -> {
                val (hits, _) = matchCustomers(tokens, customers)
                when {
                    hits.size == 1 -> p.copy(customer = hits.first(), newCustomerName = null)
                    hits.size > 1 -> return p.copy(followUp = FollowUp.ChooseCustomer(answer, hits))
                    answer.isNotBlank() -> p.copy(newCustomerName = answer.trim().replaceFirstChar { it.uppercase() })
                    else -> p
                }
            }
            FollowUp.AskAmount -> {
                val n = NumberWords.find(tokens).firstOrNull()
                if (n != null) p.copy(explicitAmount = n.value.toLong()) else p
            }
            FollowUp.AskType -> {
                val t = when {
                    tokens.any { it in creditWords } -> TxnType.CREDIT
                    tokens.any { it in paymentWords } -> TxnType.PAYMENT
                    tokens.any { it in saleWords } -> TxnType.SALE
                    tokens.any { it in stockWords } -> TxnType.STOCK_IN
                    tokens.any { it in lostWords } -> TxnType.LOST_DEMAND
                    else -> null
                }
                p.copy(type = t ?: p.type)
            }
            FollowUp.AskProduct -> p.copy(productName = answer.trim().ifBlank { null })
            null -> p
        }
        return updated.copy(followUp = if (updated.type == null) FollowUp.AskType else missing(updated))
    }

    /** What is still needed before the proposal can be confirmed. */
    fun missing(p: Proposal): FollowUp? = when (p.type) {
        TxnType.CREDIT, TxnType.PAYMENT -> when {
            p.customer == null && p.newCustomerName == null -> FollowUp.AskCustomer(null)
            p.amount <= 0 -> FollowUp.AskAmount
            else -> null
        }
        TxnType.SALE -> if (p.amount <= 0) FollowUp.AskAmount else null
        TxnType.STOCK_IN, TxnType.LOST_DEMAND -> if (p.productName.isNullOrBlank()) FollowUp.AskProduct else null
        TxnType.STOCK_ADJUST -> null
        null -> FollowUp.AskType
    }

    // ------------------------------------------------------------------ helpers

    private fun terms(product: Product): List<List<String>> =
        (listOf(product.name) + product.aliases)
            .map { TextNormalizer.tokens(it) }
            .filter { it.isNotEmpty() }
            .distinct()

    data class ProductMatch(val start: Int, val length: Int, val product: Product)

    /** Product mentions in spoken order; longer phrases win over shorter overlapping ones. */
    internal fun matchProducts(tokens: List<String>, products: List<Product>): List<ProductMatch> {
        data class Hit(val start: Int, val len: Int, val product: Product)
        val hits = ArrayList<Hit>()
        for (p in products) {
            for (term in terms(p)) {
                for (i in tokens.indices) {
                    if (i + term.size > tokens.size) break
                    val ok = term.indices.all { k -> same(tokens[i + k], term[k]) }
                    if (ok) hits.add(Hit(i, term.size, p))
                }
            }
        }
        val taken = HashSet<Int>()
        val out = ArrayList<ProductMatch>()
        val seenProducts = HashSet<Long>()
        for (h in hits.sortedWith(compareByDescending<Hit> { it.len }.thenBy { it.start })) {
            val span = h.start until h.start + h.len
            if (span.any { it in taken } || h.product.id in seenProducts) continue
            span.forEach(taken::add); seenProducts.add(h.product.id)
            out.add(ProductMatch(h.start, h.len, h.product))
        }
        return out.sortedBy { it.start }
    }

    private fun same(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length >= 5 && b.length >= 5) return levenshtein(a, b) <= 1
        return false
    }

    internal fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    /** Customers whose first name (or alias) is spoken. Narrows by locality ("gali 4") or surname when possible. */
    internal fun matchCustomers(tokens: List<String>, customers: List<Customer>): Pair<List<Customer>, String?> {
        val hits = customers.filter { c ->
            val first = TextNormalizer.tokens(c.name).firstOrNull() ?: return@filter false
            val aliasFirsts = c.aliases.mapNotNull { TextNormalizer.tokens(it).firstOrNull() }
            tokens.any { t -> same(t, first) || aliasFirsts.any { same(t, it) } }
        }
        var spoken: String? = null
        if (hits.isNotEmpty()) {
            spoken = TextNormalizer.tokens(hits.first().name).first()
        } else {
            val idx = tokens.indexOfFirst { it == "ko" || it == "ne" || it == "se" }
            if (idx > 0 && tokens[idx - 1] !in stop && !NumberWords.isNumberToken(tokens[idx - 1])) spoken = tokens[idx - 1]
        }
        if (hits.size > 1) {
            val narrowed = hits.filter { c ->
                val loc = TextNormalizer.tokens(c.locality)
                val surname = TextNormalizer.tokens(c.name).drop(1)
                (loc.isNotEmpty() && containsPhrase(tokens, loc)) || surname.any { s -> tokens.any { same(it, s) } }
            }
            if (narrowed.size == 1) return narrowed to spoken
        }
        return hits to spoken
    }

    private fun pickCandidate(tokens: List<String>, candidates: List<Customer>): Customer? {
        val ordinal = when {
            tokens.any { it in setOf("pehla", "pehle", "first", "1") } -> 0
            tokens.any { it in setOf("doosra", "dusra", "second", "2") } -> 1
            else -> -1
        }
        val byText = candidates.filter { c ->
            val loc = TextNormalizer.tokens(c.locality).filter { it !in stop }
            val surname = TextNormalizer.tokens(c.name).drop(1)
            (loc.isNotEmpty() && loc.all { l -> tokens.any { same(it, l) } }) || surname.any { s -> tokens.any { same(it, s) } }
        }
        if (byText.size == 1) return byText.first()
        return candidates.getOrNull(ordinal)
    }

    private fun containsPhrase(tokens: List<String>, phrase: List<String>): Boolean {
        for (i in 0..tokens.size - phrase.size) if (phrase.indices.all { same(tokens[i + it], phrase[it]) }) return true
        return false
    }

    /** For lost demand of an item not in the catalog: the words before "maanga" / "nahi tha". */
    private fun guessProductPhrase(tokens: List<String>): String? {
        val end = tokens.indexOfFirst { it in lostWords || it == "nahi" || it == "khatam" }.let { if (it < 0) tokens.size else it }
        val words = tokens.subList(0, end).filter { it !in stop && !NumberWords.isNumberToken(it) && it !in kaMarkers }
        return words.takeLast(3).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.ifBlank { null }
    }
}
