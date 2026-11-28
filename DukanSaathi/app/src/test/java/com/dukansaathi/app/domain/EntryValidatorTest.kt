package com.dukansaathi.app.domain

import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.validation.EntryDraft
import com.dukansaathi.app.domain.validation.EntryValidator
import com.dukansaathi.app.domain.validation.ErrorCode
import com.dukansaathi.app.domain.validation.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryValidatorTest {
    @Test fun parsesAmounts() {
        assertEquals(7200L, EntryValidator.parseAmount("7,200"))
        assertEquals(500L, EntryValidator.parseAmount("Rs 500"))
        assertNull(EntryValidator.parseAmount("abc"))
    }

    @Test fun creditNeedsCustomerAndAmount() {
        val errs = EntryValidator.validate(EntryDraft(TxnType.CREDIT), today = 100)
        assertTrue(errs.any { it.field == Field.AMOUNT && it.code == ErrorCode.REQUIRED })
        assertTrue(errs.any { it.field == Field.CUSTOMER })
    }

    @Test fun validCreditHasNoErrors() {
        val d = EntryDraft(TxnType.CREDIT, amountText = "1500", customerId = 3)
        assertTrue(EntryValidator.validate(d, 100).isEmpty())
    }

    @Test fun rejectsNegativeAndHugeAmounts() {
        val neg = EntryValidator.validate(EntryDraft(TxnType.SALE, amountText = "-5"), 100)
        assertTrue(neg.any { it.code == ErrorCode.MUST_BE_POSITIVE })
        val big = EntryValidator.validate(EntryDraft(TxnType.SALE, amountText = "999999999"), 100)
        assertTrue(big.any { it.code == ErrorCode.TOO_LARGE })
    }

    @Test fun promiseInPastIsRejected() {
        val d = EntryDraft(TxnType.CREDIT, amountText = "100", customerId = 1, promiseEpochDay = 90)
        assertTrue(EntryValidator.validate(d, 100).any { it.field == Field.DATE })
    }

    @Test fun phoneValidation() {
        assertTrue(EntryValidator.isValidPhone("0321-7123414"))
        assertTrue(EntryValidator.isValidPhone(""))
        assertFalse(EntryValidator.isValidPhone("12345"))
    }

    @Test fun internationalPhone() {
        assertEquals("923217123414", EntryValidator.toInternational("0321-7123414"))
        assertEquals("923217123414", EntryValidator.toInternational("+92 321 7123414"))
        assertNull(EntryValidator.toInternational("042-111"))
    }
}
