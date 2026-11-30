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

    @Test fun listLinesBecomeSentencesAndRangesReadNaturally() {
        val t = Voice.spoken("Try:\n- Besan chilla\n- Moong dal\nAim for 2-3 litres & 70 kg")
        assertTrue(t, t.contains("Besan chilla. Moong dal. Aim for 2 to 3 litres and 70 kilos"))
    }

    @Test fun splitsIntoSentencesAndMergesShortOnes() {
        val parts = Voice.sentences("Great job! Your weight is down 0.4 kilos since yesterday. Keep going. See you at lunch.")
        assertTrue(parts.toString(), parts.size == 2 && parts[0].startsWith("Great job! Your weight"))
    }

    @Test fun recognisesFemaleGoogleVoiceNames() {
        assertTrue(Voice.looksFemale("en-in-x-ena-network"))
        assertFalse(Voice.looksFemale("en-in-x-end-network"))
    }

    @Test fun chunksKeepFirstShortForFastStart() {
        val text = (1..12).joinToString(" ") { "This is sentence number $it of the reply." }
        val c = Voice.chunks(text)
        assertTrue(c.toString(), c.size >= 2 && c[0].length <= 160 && c.all { it.length <= 350 } && c.joinToString(" ") == text)
    }
}
