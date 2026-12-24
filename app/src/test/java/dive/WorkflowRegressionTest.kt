package dive

import io.agents.pokeclaw.TaskSessionPhase
import io.agents.pokeclaw.TaskSessionStore
import io.agents.pokeclaw.channel.Channel
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.*
import org.junit.Test

class WorkflowRegressionTest {
    @Test fun launchRoutingAndExclusiveTaskOwnership() {
        val store = TaskSessionStore()
        repeat(100) { index ->
            val label = "Test App $index"
            val command = "please launch $label"
            assertTrue(Policy.route(command))
            assertEquals(label, Launch.name(command))
            assertTrue(store.tryAcquire("task-$index", Channel.LOCAL, command))
            assertFalse(store.tryAcquire("other", Channel.LOCAL))
            assertEquals("task-$index", store.release().messageId)
        }
        assertNull(Launch.name("Open Maps and send a message"))
    }

    @Test fun stopAcknowledgedOnceBeforeReleaseAndBlocksDispatch() {
        val store = TaskSessionStore()
        assertTrue(store.tryAcquire("test", Channel.LOCAL))
        val started = System.nanoTime()
        assertTrue(store.markStopping())
        assertEquals(TaskSessionPhase.STOPPING, store.state.value.phase)
        assertTrue(System.nanoTime() - started < 200_000_000L)
        assertFalse(store.markStopping())
        assertFalse(store.tryAcquire("second", Channel.LOCAL))
        Flow.start(AtomicBoolean(true))
        try {
            Flow.state().raw = "Open Maps"
            // A registry access would throw. Cancellation must win before dispatch.
            assertEquals("Task cancelled.", Guard.execute(null, "tap", emptyMap<String, Any>()).error)
            assertTrue(Policy.finish("Success").startsWith("Task cancelled"))
        } finally { Flow.clear() }
        assertTrue(store.release().stopRequested)
        assertFalse(store.isTaskRunning())
    }

    @Test fun youtubeRankingPlaybackEvidenceAndNoBlindRetry() {
        val command = "Search YouTube for nature and play the second result"
        assertEquals("nature", Video.query(command))
        assertEquals(2, Video.rank(command))
        val label = "Nature in spring 4:52 100 views"
        assertTrue(Video.candidate(label))
        assertFalse(Video.candidate("Sponsored $label"))
        assertTrue(Video.matches(label, "Nature in spring"))
        assertFalse(Video.matches(label, "A different video"))
        assertFalse(Video.matches(label, ""))
        val flow = Flow().apply { videoFallback = true }
        assertFalse(Policy.allowed(flow, "tap"))
        assertTrue(Policy.allowed(flow, "get_screen_info"))
    }

    @Test fun gpuStartupPolicySeparatesSessionErrorsFromDriverErrors() {
        for (reason in listOf("A session already exists", "Local model session already in use",
                "Only one session is supported at a time")) {
            assertTrue(Sessions.conflict(reason))
            assertFalse(Recovery.gpu(Exception("GPU backend", Exception(reason))))
        }
        assertTrue(Recovery.gpu(Exception("OpenCL failed to initialize")))
        assertTrue(Manager.delay(true, 1, 0) > Manager.delay(false, 1, 0))
        assertEquals(4096, Manager.capacity(0, 1L, 4095, false))
        assertEquals(8192, Manager.capacity(0, 1L, 4096, false))
        assertEquals(4096, Manager.capacity(0, 3_000_000_000L, 8192, false))
        assertEquals(8192, Manager.capacity(0, 3_000_000_000L, 4095, true))
        assertEquals(4096, Manager.gpuBudget(0))
        assertEquals(8192, Manager.gpuBudget(2))
    }

    @Test fun noDuplicateRecipientsOrRepeatedRosterRows() {
        for (app in listOf("WhatsApp", "Telegram")) {
            val batch = Batch.parse("auto send hello to Alex, ALEX, Sam, Alex on $app")
            assertTrue(batch.auto)
            assertEquals(listOf("alex", "sam"), batch.people.keys.toList())
        }
        val roster = Batch.Roster()
        val rows = listOf("ambiguous", "a", "ambiguous", "b")
        assertEquals(1, roster.choose(rows))
        assertTrue(roster.next())
        assertEquals(0, roster.choose(rows.reversed()))
        assertFalse(roster.next())
        assertEquals(-1, roster.choose(rows))
        assertTrue(SmsControls.compatible("RCS", "Send encrypted message"))
        assertTrue(SmsControls.compatible("SMS", "Send SMS"))
        assertFalse(SmsControls.compatible("SMS", "Send RCS message"))
    }
}
