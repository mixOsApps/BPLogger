package com.bplogger.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks in the AHA blood-pressure categories the app shows to users.
 * Getting these boundaries wrong misreports someone's health status, so they are pinned here.
 */
class BpClassifierTest {

    @Test
    fun `normal covers readings below the elevated range`() {
        assertEquals(BpCategory.NORMAL, BpClassifier.classify(119, 79))
        assertEquals(BpCategory.NORMAL, BpClassifier.classify(90, 60))
    }

    @Test
    fun `elevated needs a systolic of 120-129 with a normal diastolic`() {
        assertEquals(BpCategory.ELEVATED, BpClassifier.classify(120, 79))
        assertEquals(BpCategory.ELEVATED, BpClassifier.classify(129, 70))
    }

    @Test
    fun `stage 1 is driven by either systolic or diastolic`() {
        assertEquals(BpCategory.HIGH_STAGE_1, BpClassifier.classify(130, 70))
        assertEquals(BpCategory.HIGH_STAGE_1, BpClassifier.classify(139, 79))
        // A diastolic in 80..89 is stage 1 even when the systolic is normal.
        assertEquals(BpCategory.HIGH_STAGE_1, BpClassifier.classify(118, 85))
    }

    @Test
    fun `stage 2 starts at 140 over 90`() {
        assertEquals(BpCategory.HIGH_STAGE_2, BpClassifier.classify(140, 85))
        assertEquals(BpCategory.HIGH_STAGE_2, BpClassifier.classify(135, 90))
        assertEquals(BpCategory.HIGH_STAGE_2, BpClassifier.classify(180, 120))
    }

    @Test
    fun `crisis is strictly above 180 over 120`() {
        assertEquals(BpCategory.CRISIS, BpClassifier.classify(181, 80))
        assertEquals(BpCategory.CRISIS, BpClassifier.classify(150, 121))
        // 180/120 itself is stage 2, not a crisis.
        assertEquals(BpCategory.HIGH_STAGE_2, BpClassifier.classify(180, 120))
    }

    @Test
    fun `high alert fires for stage 2 and crisis only`() {
        assertFalse(BpClassifier.isHighAlert(119, 79))
        assertFalse(BpClassifier.isHighAlert(125, 75))
        assertFalse(BpClassifier.isHighAlert(135, 85))
        assertTrue(BpClassifier.isHighAlert(140, 90))
        assertTrue(BpClassifier.isHighAlert(190, 125))
    }
}
