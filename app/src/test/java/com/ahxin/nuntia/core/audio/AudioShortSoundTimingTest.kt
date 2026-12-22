package com.ahxin.nuntia.core.audio

import com.ahxin.nuntia.core.database.BuiltInSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioShortSoundTimingTest {

    @Test
    fun `final repeat step waits full clip duration plus tail padding so wind chime and soft ding are never truncated at 450ms`() {
        val windChimeFinal = AudioVibrationEngine.computeShortSoundStepDelayMs(
            clipDurationMs = BuiltInSound.WIND_CHIME.clipDurationMs,
            isLastStep = true,
            configuredIntervalMs = 500L
        )
        assertEquals(900L, windChimeFinal)
        assertTrue(windChimeFinal > BuiltInSound.WIND_CHIME.clipDurationMs)

        val softDingFinal = AudioVibrationEngine.computeShortSoundStepDelayMs(
            clipDurationMs = BuiltInSound.SOFT_DING.clipDurationMs,
            isLastStep = true,
            configuredIntervalMs = 500L
        )
        assertEquals(800L, softDingFinal)
        assertTrue(softDingFinal > BuiltInSound.SOFT_DING.clipDurationMs)

        // Short 220ms/280ms clips still keep a safe >= 500ms final tail floor
        val woodenFishFinal = AudioVibrationEngine.computeShortSoundStepDelayMs(
            clipDurationMs = BuiltInSound.WOODEN_FISH.clipDurationMs,
            isLastStep = true,
            configuredIntervalMs = 350L
        )
        assertEquals(500L, woodenFishFinal)
    }

    @Test
    fun `multi-repeat inter-step wait never clips longer chimes when configured interval is shorter than clip`() {
        // Configured 350ms interval on 750ms wind chime expands to 750 + 80 = 830ms
        val expandedGap = AudioVibrationEngine.computeShortSoundStepDelayMs(
            clipDurationMs = BuiltInSound.WIND_CHIME.clipDurationMs,
            isLastStep = false,
            configuredIntervalMs = 350L
        )
        assertEquals(830L, expandedGap)

        // Configured 1500ms interval on 750ms wind chime preserves user's 1500ms interval
        val userLongGap = AudioVibrationEngine.computeShortSoundStepDelayMs(
            clipDurationMs = BuiltInSound.WIND_CHIME.clipDurationMs,
            isLastStep = false,
            configuredIntervalMs = 1_500L
        )
        assertEquals(1_500L, userLongGap)
    }
}
