package com.healthcoach.ircoach.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MindWaterTest {
    @Test fun parsesWater() {
        assertEquals(500, WaterParser.parse("drank 500 ml"))
        assertEquals(500, WaterParser.parse("2 glasses of water"))
        assertEquals(1500, WaterParser.parse("1.5 l water"))
        assertEquals(500, WaterParser.parse("had a bottle of water"))
    }

    @Test fun ignoresNonWater() {
        assertNull(WaterParser.parse("72.4"))
        assertNull(WaterParser.parse("I had a cup of rice for lunch"))
        assertNull(WaterParser.parse("what should I eat for dinner"))
    }

    @Test fun crisisDetectionNeverMissesCommonPhrases() {
        assertTrue(Mind.isCrisis("I want to die"))
        assertTrue(Mind.isCrisis("thinking about suicide"))
        assertTrue(Mind.isCrisis("I might hurt myself"))
        assertFalse(Mind.isCrisis("I'm dying for a biryani"))
        assertTrue(Mind.CRISIS_REPLY.contains("14416"))
    }

    @Test fun lowMoodGetsGentleActionNotShame() {
        val r = Mind.moodReply(1, 2.0, 0)
        assertTrue(r.contains("Try this"))
        assertFalse(r.contains("should have", ignoreCase = true))
    }
}
