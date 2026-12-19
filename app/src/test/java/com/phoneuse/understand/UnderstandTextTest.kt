package com.phoneuse.understand

import com.phoneuse.app.AuthMode
import com.phoneuse.i18n.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnderstandTextTest {
    @After fun restoreLanguage() { Lang.korean = true }

    @Test fun switchExplainsWhatIsSent() {
        Lang.korean = true
        assertEquals("Analyze notification content", UnderstandText.TITLE)
        assertEquals("Payment, Parcels, 답할 메시지를 정리하려고 Notifications 내용을 Settings된 AI Model로 보내요. 인증번호는 Send 전에 가려요.", UnderstandText.subtitle(AuthMode.CHATGPT))
        Lang.korean = false
        assertTrue(UnderstandText.subtitle(AuthMode.CLAUDE).startsWith("Sends notification text to your AI model"))
    }

    @Test fun providersWithoutALightModelSayTheMainModelIsUsed() {
        assertTrue(UnderstandText.subtitle(AuthMode.GEMINI).endsWith("Uses your main model."))
        assertTrue(UnderstandText.subtitle(AuthMode.COMPATIBLE).endsWith("Uses your main model."))
        assertFalse(UnderstandText.subtitle(AuthMode.CHATGPT).contains("Default model"))
    }

    @Test fun noticeIsShownOnceWhileNotificationAccessIsOn() {
        assertTrue(UnderstandText.showNotice(accessOn = true, shown = false))
        assertFalse(UnderstandText.showNotice(accessOn = true, shown = true))
        assertFalse(UnderstandText.showNotice(accessOn = false, shown = false))
    }
}
