package com.dukansaathi.app.domain

import com.dukansaathi.app.domain.money.Money
import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyTest {
    @Test fun formatsSmall() = assertEquals("Rs 950", Money.format(950))
    @Test fun groupsThousands() = assertEquals("Rs 7,200", Money.format(7200))
    @Test fun usesLakhGrouping() = assertEquals("Rs 1,20,720", Money.format(120720))
    @Test fun negativeHasSign() = assertEquals("−Rs 500", Money.format(-500))
    @Test fun quantityDropsZeroDecimals() {
        assertEquals("3", Money.qty(3.0))
        assertEquals("2.5", Money.qty(2.5))
    }
}
