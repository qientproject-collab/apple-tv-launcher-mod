package ru.iptvsimple.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidLiftTest {

    @Test
    fun scalesWithLiftAndPressAndClampsOvershoot() {
        // Base at rest: no lift, no press → scale == 1.0f.
        assertEquals(1f, liquidScale(0f, 0f, 1.1f), 1e-4f)

        // Fully focused (lift == 1f), no press → scale == maxScale (1.1f).
        assertEquals(1.1f, liquidScale(1f, 0f, 1.1f), 1e-4f)

        // Focused + full press (lift == 1f, press == 1f) → scale == 1.1f − LiftSpec.PressDip (0.05f) = 1.05f.
        assertEquals(1.05f, liquidScale(1f, 1f, 1.1f), 1e-4f)

        // Overshoot: lift == 1.08f (spring peak) exceeds 1.1f → scale > maxScale.
        val overshoot = liquidScale(1.08f, 0f, 1.1f)
        assertTrue("overshoot should exceed maxScale, got $overshoot", overshoot > 1.1f)

        // Cap: lift == 5f → coerced to 1.15f → scale == 1f + 0.1f * 1.15f − 0 = 1.115f.
        assertEquals(1.115f, liquidScale(5f, 0f, 1.1f), 1e-4f)
    }
}
