package com.vian.agent.core.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveStuckDetectorTest {

    @Test
    fun distinctScreensReportProgress() {
        val detector = SkydiveStuckDetector(maxConsecutiveStalls = 3)

        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("com.a", "sig-1"))
        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("com.a", "sig-2"))
        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("com.b", "sig-3"))
    }

    @Test
    fun unchangedScreenTriggersReflectionThenHardAbort() {
        val detector = SkydiveStuckDetector(maxConsecutiveStalls = 3)

        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("com.sgmw.navi", "s1"))

        val stall1 = detector.recordAndAssess("com.sgmw.navi", "s1")
        assertTrue(stall1 is SkydiveStuckDetector.Assessment.StuckNeedsReflection)
        assertTrue((stall1 as SkydiveStuckDetector.Assessment.StuckNeedsReflection).forceVision)
        assertEquals(1, stall1.stallCount)

        val stall2 = detector.recordAndAssess("com.sgmw.navi", "s1")
        assertTrue(stall2 is SkydiveStuckDetector.Assessment.StuckNeedsReflection)
        assertEquals(2, (stall2 as SkydiveStuckDetector.Assessment.StuckNeedsReflection).stallCount)

        val stall3 = detector.recordAndAssess("com.sgmw.navi", "s1")
        assertTrue(stall3 is SkydiveStuckDetector.Assessment.HardStuckAbort)
        assertEquals(3, (stall3 as SkydiveStuckDetector.Assessment.HardStuckAbort).stallCount)
    }

    @Test
    fun oscillationABATriggersReflectionAndEventuallyAborts() {
        val detector = SkydiveStuckDetector(maxConsecutiveStalls = 3)

        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("pkg", "A"))
        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("pkg", "B"))

        val osc1 = detector.recordAndAssess("pkg", "A")
        assertTrue(osc1 is SkydiveStuckDetector.Assessment.StuckNeedsReflection)
        assertTrue((osc1 as SkydiveStuckDetector.Assessment.StuckNeedsReflection).hint.contains("振荡"))

        val osc2 = detector.recordAndAssess("pkg", "B")
        assertTrue(osc2 is SkydiveStuckDetector.Assessment.StuckNeedsReflection)

        val osc3 = detector.recordAndAssess("pkg", "A")
        assertTrue(osc3 is SkydiveStuckDetector.Assessment.HardStuckAbort)
    }

    @Test
    fun progressResetsConsecutiveStallCounter() {
        val detector = SkydiveStuckDetector(maxConsecutiveStalls = 3)

        detector.recordAndAssess("pkg", "s1")
        assertTrue(detector.recordAndAssess("pkg", "s1") is SkydiveStuckDetector.Assessment.StuckNeedsReflection)
        assertTrue(detector.recordAndAssess("pkg", "s1") is SkydiveStuckDetector.Assessment.StuckNeedsReflection)

        // 切换到新状态，计数清零
        assertEquals(SkydiveStuckDetector.Assessment.Progress, detector.recordAndAssess("pkg", "s2"))

        // 下一次重复从第 1 次停滞重新计数，而不是立即硬中止
        val nextStall = detector.recordAndAssess("pkg", "s2")
        assertTrue(nextStall is SkydiveStuckDetector.Assessment.StuckNeedsReflection)
        assertEquals(1, (nextStall as SkydiveStuckDetector.Assessment.StuckNeedsReflection).stallCount)
    }
}
