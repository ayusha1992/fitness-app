package com.healthcoach.ircoach.coach

import com.healthcoach.ircoach.ui.Voice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTextTest {
    @Test fun stripsMarkdownEmojiAndExpandsUnits() {
        val t = Voice.spoken("*Good morning, Asha!* ☀️\n\n300 kcal, 18 g protein")
        assertTrue(t, t.contains("300 calories") && t.contains("18 grams protein") && t.startsWith("Good morning, Asha!"))
        assertFalse(t, t.contains("*") || t.contains("☀"))
    }
}
