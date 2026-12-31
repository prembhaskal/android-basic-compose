package com.prem.rewriter.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugLogCollectorTest {

    @Test
    fun `records events up to maxEvents cap`() {
        val collector = DebugLogCollector(maxEvents = 3)
        collector.record("Engine", "event 1")
        collector.record("Engine", "event 2")
        collector.record("Engine", "event 3")
        collector.record("Engine", "event 4")

        val events = collector.snapshotEvents()
        assertEquals(3, events.size)
        assertFalse(events.any { it.contains("event 1") })
        assertTrue(events.last().contains("event 4"))
    }

    @Test
    fun `filters logcat lines to keep native GPU and engine diagnostics while dropping noise`() {
        val rawLines = listOf(
            "12-31 19:08:10.172 I/OpenGLRenderer( 2403): Davey! duration=123ms",
            "12-31 19:08:10.390 I/native  ( 2403): session_basic.cc:395] RunPrefillAsync status: OK",
            "12-31 19:08:10.468 E/native  ( 2403): delegate_opencl.cc:402] UNKNOWN: Failed to clEnqueueNDRangeKernel - Invalid work group size: {1, 1, 512}",
            "12-31 19:08:10.468 E/tflite  ( 2403): Node number 1330 (LITERT_CL) failed to invoke.",
            "12-31 19:08:10.581 W/LiteRtRewriteEngine( 2403): GPU rewrite failed; falling back to CPU",
            "12-31 19:08:12.584 I/tflite  ( 2403): Replacing 8 out of 8 node(s) with delegate (TfLiteXNNPackDelegate) node",
            "12-31 19:07:39.705 I/AdrenoGLES-0( 2403): Build Date : 02/10/21",
        )

        val filtered = DebugLogCollector.filterLogcatLines(rawLines, maxLines = 50)

        assertEquals(5, filtered.size)
        assertTrue(filtered.any { it.contains("Invalid work group size: {1, 1, 512}") })
        assertTrue(filtered.any { it.contains("Node number 1330 (LITERT_CL)") })
        assertTrue(filtered.any { it.contains("GPU rewrite failed; falling back to CPU") })
        assertTrue(filtered.any { it.contains("AdrenoGLES-0") })
        assertFalse(filtered.any { it.contains("OpenGLRenderer") })
        assertFalse(filtered.any { it.contains("Replacing 8 out of 8 node(s)") })
    }

    @Test
    fun `formatReport includes device header, app events, and native logs`() {
        val collector = DebugLogCollector()
        collector.record("LiteRt", "GPU init failed: CL_INVALID_WORK_GROUP_SIZE")

        val report = collector.formatReport(
            deviceSummary = "Device: Nokia 5.4 (Android 12, API 31)",
            engineLabel = "LiteRT-LM (gemma3-1b-it-int4.litertlm · CPU)",
            nativeLogLines = listOf("E/native: delegate_opencl.cc:402] Invalid work group size"),
        )

        assertTrue(report.contains("Device: Nokia 5.4 (Android 12, API 31)"))
        assertTrue(report.contains("Engine: LiteRT-LM (gemma3-1b-it-int4.litertlm · CPU)"))
        assertTrue(report.contains("GPU init failed: CL_INVALID_WORK_GROUP_SIZE"))
        assertTrue(report.contains("delegate_opencl.cc:402] Invalid work group size"))
    }
}
