package dive

import org.junit.Assert.*
import org.junit.Test

class ContextBudgetTest {
    @Test fun allocationStaysWithinGpuWindowAndReclaimsUnusedSpace() {
        val baseline = ContextBudget.allocate(listOf("x".repeat(1500), "x".repeat(1800),
            "x".repeat(768), "x".repeat(1200), "x".repeat(3000), "x".repeat(1200)))
        assertArrayEquals(intArrayOf(500, 600, 256, 400, 1000, 400), baseline)
        val dynamic = ContextBudget.allocate(listOf("short", "x".repeat(2400),
            "request", "", "", ""))
        assertTrue(dynamic[1] > 600)
        assertTrue(dynamic.sum() + ContextBudget.RESPONSE + ContextBudget.RESERVE <= 4096)
    }

    @Test fun screenPrunesDuplicatesAndKeepsRelevantControls() {
        val screen = ContextBudget.screen(
            "Settings\n[n1] decorative\n[n2] Search tap\n[n2] Search tap\n[n3] Search edit",
            "Search settings", 35)
        assertTrue(screen.contains("Search"))
        assertEquals(1, Regex("\\[n2]").findAll(screen).count())
    }

    @Test fun toolsStayRelevantAndWithinBudget() {
        val names = listOf("finish", "get_screen_info", "wait", "send_message", "take_screenshot")
        val selected = ContextBudget.tools("send a message", names, 100)
        assertTrue(selected.contains("send_message"))
        assertFalse(selected.contains("take_screenshot"))
    }

    @Test fun slidingSummaryPreservesObjectiveAndRecentResult() {
        val summary = ContextBudget.compact("Find a video", listOf("old", "new result"), 100)
        assertTrue(summary.contains("Find a video"))
        assertTrue(summary.contains("new result"))
        assertTrue(ContextBudget.shouldRestart(3300, "next message"))
        assertFalse(ContextBudget.shouldRestart(100, "next message"))
    }

    @Test fun contextErrorsIncludeNativeExhaustion() {
        assertTrue(Recovery.context(Exception("RESOURCE_EXHAUSTED")))
        assertTrue(Recovery.context(Exception("Local context full")))
        assertTrue(ContextBudget.safeRetry(Exception("RESOURCE_EXHAUSTED"), false))
        assertFalse(ContextBudget.safeRetry(Exception("RESOURCE_EXHAUSTED"), true))
        assertFalse(ContextBudget.safeRetry(Exception("GPU driver error"), false))
    }
}
