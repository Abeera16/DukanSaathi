package com.dukansaathi.app.domain

import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.nlu.NumberWords
import com.dukansaathi.app.domain.nlu.TextNormalizer
import com.dukansaathi.app.domain.nlu.VoiceParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceParserTest {
    private val products = listOf(
        Product(1, "Ghee 1kg", aliases = listOf("ghee"), unit = "pkt", price = 650, quantity = 10.0),
        Product(2, "Basmati Rice", aliases = listOf("chawal", "rice"), unit = "kg", price = 320, quantity = 40.0),
    )
    private val customers = listOf(
        Customer(1, "Imran Butt", aliases = listOf("imran")),
        Customer(2, "Zahid Khan", aliases = listOf("zahid")),
    )

    @Test fun numberWordsFindsCompound() {
        val n = NumberWords.find(listOf("paanch", "hazaar"))
        assertEquals(1, n.size)
        assertEquals(5000.0, n[0].value, 0.001)
    }

    @Test fun normalizerLowercasesAndSplits() {
        assertTrue(TextNormalizer.tokens("  Imran  ko  500 ").containsAll(listOf("imran", "ko", "500")))
    }

    @Test fun creditToCustomer() {
        val p = VoiceParser.parse("imran ko 500 ka udhaar likh do", products, customers)
        assertEquals(TxnType.CREDIT, p.type)
        assertEquals(1L, p.customer?.id)
        assertEquals(500L, p.amount)
    }

    @Test fun paymentReceived() {
        val p = VoiceParser.parse("zahid ne 1000 rupay diye", products, customers)
        assertEquals(TxnType.PAYMENT, p.type)
        assertEquals(2L, p.customer?.id)
        assertEquals(1000L, p.amount)
    }

    @Test fun saleWithProduct() {
        val p = VoiceParser.parse("do ghee bech diye", products, customers)
        assertEquals(TxnType.SALE, p.type)
        assertNotNull(p.items.firstOrNull { it.productId == 1L })
    }

    @Test fun missingAmountAsksFollowUp() {
        val p = VoiceParser.parse("imran ko udhaar likh do", products, customers)
        assertNotNull(VoiceParser.missing(p))
    }
}
