package com.dukansaathi.app.domain

import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.domain.whatsapp.ReminderMessageBuilder
import com.dukansaathi.app.domain.whatsapp.Tone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderMessageBuilderTest {
    @Test fun englishMessageContainsNameAndAmount() {
        val m = ReminderMessageBuilder.build("Imran Butt", 7200, "DukanSaathi", "Rashid Mehmood", AppLanguage.ENGLISH, Tone.POLITE, true)
        assertTrue(m.contains("Imran"))
        assertTrue(m.contains("Rs 7,200"))
    }

    @Test fun amountCanBeHidden() {
        val m = ReminderMessageBuilder.build("Imran Butt", 7200, "DukanSaathi", "Rashid", AppLanguage.ENGLISH, Tone.POLITE, false)
        assertFalse(m.contains("7,200"))
    }

    @Test fun urduMessageUsesUrduScript() {
        val m = ReminderMessageBuilder.build("Imran", 7200, "DukanSaathi", "Rashid", AppLanguage.URDU, Tone.DIRECT, true)
        assertTrue(m.contains("السلام علیکم"))
        assertTrue(m.contains("7,200"))
    }

    @Test fun waLinkEncodesText() {
        val l = ReminderMessageBuilder.waLink("923217123414", "hello world")
        assertTrue(l.startsWith("https://wa.me/923217123414?text="))
        assertTrue(l.endsWith("hello%20world"))
    }
}
